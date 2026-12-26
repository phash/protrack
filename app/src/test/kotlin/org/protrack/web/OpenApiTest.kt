package org.protrack.web

import jakarta.servlet.http.HttpServletRequest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.BodySchema
import org.protrack.common.http.TokenAccess
import org.protrack.common.http.UnreadBody
import org.protrack.identity.http.LoginRequest
import org.protrack.identity.http.loginJson
import org.protrack.identity.http.sessionCookie
import org.protrack.identity.http.xsrf
import org.protrack.project.AccessTokensTestBase
import org.protrack.project.AgentLimitMode
import org.protrack.project.PermissionAction
import org.protrack.project.http.ProjectController
import org.protrack.testsupport.OpenApiFile
import org.protrack.testsupport.errorStatus
import org.protrack.testsupport.rootDir
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.core.MethodParameter
import org.springframework.http.HttpEntity
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.method.HandlerMethod
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import tools.jackson.databind.JsonNode
import java.io.InputStream
import java.io.Reader
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.WildcardType
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.io.path.readText

/**
 * Jeder Endpunkt ist vollständig beschrieben, und die Beschreibung sagt über ihn dasselbe wie der Server (Spec S1-7 4.7). Dass die Datei aus
 * dem Code entstand, prüft `OpenApiFileTest`; ob echte Antworten zu ihr passen, prüfen `ApiContract` und `OpenApiResponsesIT`.
 */
@AutoConfigureMockMvc
class OpenApiTest : AccessTokensTestBase() {
    @Autowired lateinit var mappings: List<RequestMappingHandlerMapping>

    @Autowired lateinit var mvc: MockMvc

    private val handlers get() =
        mappings.flatMap { it.handlerMethods.entries }.filter { (info, _) -> info.patternValues.any { it.startsWith("/api/") } }

    @Test
    fun `every endpoint is completely described`() {
        assertThat(handlers.flatMap { gaps(it.value) }).isEmpty()
    }

    @Test
    fun `an endpoint that lacks a part of its description is found`() {
        fun gapsOf(name: String) = gaps(HandlerMethod(Bad(), Bad::class.java.declaredMethods.single { it.name == name }))

        assertThat(gapsOf("good")).isEmpty()
        assertThat(gapsOf("nothing")).containsExactly("Bad.nothing: no @ApiDoc", "Bad.nothing: no @ApiErrors")
        assertThat(gapsOf("blank")).containsExactly("Bad.blank: no summary")
        assertThat(gapsOf("unknownKey")).containsExactly("Bad.unknownKey: unknown error key work.nope")
        assertThat(gapsOf("unknownAction")).containsExactly("Bad.unknownAction: unknown action fly")
        assertThat(gapsOf("rawBody")).containsExactly("Bad.rawBody: body without a schema")
        assertThat(gapsOf("textBody")).containsExactly("Bad.textBody: body without a schema")
        assertThat(gapsOf("mapBody")).containsExactly("Bad.mapBody: body without a schema")
        assertThat(gapsOf("anySchema")).containsExactly("Bad.anySchema: body without a schema")
        assertThat(gapsOf("wildcard")).containsExactly("Bad.wildcard: answer without a schema")
        assertThat(gapsOf("tree")).containsExactly("Bad.tree: answer without a schema")
        assertThat(gapsOf("openField")).containsExactly("Bad.openField: body without a schema", "Bad.openField: answer without a schema")
        for (name in listOf("entity", "upload", "uploads", "rawRequest", "stream", "reader", "form")) {
            assertThat(gapsOf(name)).containsExactly("Bad.$name: parameter input is not described")
        }
    }

    @Test
    fun `the file names exactly the endpoints of the server, with their access for tokens`() {
        val served =
            endpoints(mappings).filter { it.path.startsWith("/api/") }.map { "${it.method} ${it.path} ${it.action ?: "closed"}" }
        val described =
            OpenApiFile.operations.map {
                val access = it.node["x-token-access"]
                assertThat(access["open"].booleanValue()).describedAs(it.id).isEqualTo(access.has("action"))
                "${it.method} ${it.path} ${access["action"]?.stringValue() ?: "closed"}"
            }
        // Die Abmeldung ist ein Filter.
        assertThat(described).containsExactlyInAnyOrderElementsOf(served + "DELETE /api/v1/session closed")
    }

    /** Nennt niemand einen Schlüssel, fehlt er an seinem Endpunkt; nennt ihn der Code nicht, ist er dort falsch geschrieben. */
    @Test
    fun `server, description and web client know the same error keys`() {
        val web = Regex("^ {2}'([a-zA-Z.]+)',", RegexOption.MULTILINE).findAll(rootDir.resolve("web/src/api/errorKeys.ts").readText())
        val inWeb = web.map { it.groupValues[1] }.toSet()
        val described = OpenApiFile.operations.flatMap { op -> STATUSES.flatMap { op.errorKeys(it).orEmpty() } }.toSet()

        assertThat(errorStatus.keys + Problems.REQUEST_INVALID).isEqualTo(inWeb)
        assertThat(described).isEqualTo(inWeb)
    }

    @Test
    fun `exactly the operations without security answer a stranger`() {
        for (op in OpenApiFile.operations) {
            val withNames = op.path.replace("{key}", "PT").replace("{number}", "1")
            val path = withNames.replace(Regex("\\{\\w+}"), "${UUID(0, 1)}")
            val answer = mvc.perform(request(HttpMethod.valueOf(op.method), path).with(mvc.xsrf())).andReturn().response
            val needsLogin = op.node["security"].any { it.has("session") }
            assertThat(answer.contentAsString.contains("auth.required")).describedAs("${op.id} ${answer.status}").isEqualTo(needsLogin)
        }
    }

    @Test
    fun `people and tokens get the file, strangers do not`() {
        val secret = tokens.create(caller(anna), everything).secret
        val withToken = call { header("Authorization", "Bearer $secret") }
        assertThat(withToken.status).isEqualTo(200)
        assertThat(withToken.contentType).isEqualTo(MediaType.APPLICATION_JSON_VALUE)
        assertThat(withToken.contentAsByteArray).isEqualTo(OpenApiFile.path.readText().toByteArray())

        val session = mvc.perform(login("anna")).andReturn().sessionCookie()!!
        assertThat(call { cookie(session) }.contentAsByteArray).isEqualTo(withToken.contentAsByteArray)

        assertThat(call { this }.status).isEqualTo(401)
    }

    private fun login(name: String) =
        request(HttpMethod.POST, "/api/v1/session")
            .with(mvc.xsrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content(loginJson(name, PASSWORD))

    private fun call(prepare: MockHttpServletRequestBuilder.() -> MockHttpServletRequestBuilder) =
        mvc.perform(request(HttpMethod.GET, PATH).prepare()).andReturn().response

    /** Grenzen, die sonst erst ein Fehler verriete. */
    @Test
    fun `the file names the limits of tokens, agents and lists`() {
        fun field(
            schema: String,
            name: String,
        ) = OpenApiFile.document["components"]["schemas"][schema]["properties"][name]

        fun keys(node: JsonNode) = node["enum"].toList().filterNot { it.isNull }.map { it.stringValue() }

        val days = field("NewToken", "validDays")
        assertThat(days["minimum"].intValue() to days["maximum"].intValue()).isEqualTo(1 to 90)
        val projects = field("NewToken", "projectIds")
        assertThat(projects["minItems"].intValue() to projects["maxItems"].intValue()).isEqualTo(1 to 100)

        val modes = AgentLimitMode.entries.map { it.key }
        val actions = PermissionAction.entries.map { it.key }
        assertThat(keys(field("AgentLimitChange", "mode"))).isEqualTo(modes)
        assertThat(keys(field("AgentLimitChange", "actions")["items"])).isEqualTo(actions)
        assertThat(field("AgentLimitChange", "actions")["description"].stringValue()).contains("alle Aktionen", "fehlt")
        assertThat(keys(field("PermissionSchemeChange", "agentLimitDefault"))).isEqualTo(modes)
        assertThat(keys(field("GrantsRequest", "actions")["items"])).isEqualTo(actions)

        val overview = OpenApiFile.document["info"]["description"].stringValue().replace("\n", " ")
        val repeatable = OpenApiFile.operations.filter { op -> op.parameters.any { it["name"].stringValue() == "Idempotency-Key" } }
        assertThat(repeatable).hasSize(4)
        assertThat(overview).contains(repeatable.map { "`${it.id}`" }).contains("höchstens 100", "Suche höchstens 200", "`server.error`")
        assertThat(overview).contains("`request.invalid`", "`query.invalid`", "`field.validationInvalid`")
        val used = field("AccessTokenResponse", "lastUsedAt")["description"].stringValue()
        assertThat(used).contains("eine Minute", "`me`", "`openapi.json`", "`GET /projects`")
    }

    /** Das Repository ist öffentlich, und die Datei soll auf jedem Rechner gleich entstehen. */
    @Test
    fun `the file names no server, person or date`() {
        val text = OpenApiFile.path.readText()
        assertThat(OpenApiFile.document["servers"].toList().map { it["url"].stringValue() }).containsExactly("/")
        assertThat(text).doesNotContain("localhost", "://", "@", "ptk_").doesNotContainPattern("\\d{4}-\\d{2}-\\d{2}")
    }

    @Suppress("unused", "UNUSED_PARAMETER")
    private class Bad {
        @ApiDoc("Gut")
        @ApiErrors("project.notFound")
        @PostMapping
        fun good(
            @RequestBody body: UnreadBody<TestBody>,
        ): ResponseEntity<List<ProjectController>>? = null

        @GetMapping
        fun nothing() = Unit

        @ApiDoc(" ")
        @ApiErrors
        @GetMapping
        fun blank() = Unit

        @ApiDoc("x")
        @ApiErrors("work.nope")
        @GetMapping
        fun unknownKey() = Unit

        @ApiDoc("x")
        @ApiErrors
        @TokenAccess("fly")
        @GetMapping
        fun unknownAction() = Unit

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun rawBody(
            @RequestBody body: JsonNode,
        ) = Unit

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun textBody(
            @RequestBody body: String,
        ) = Unit

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun mapBody(
            @RequestBody body: Map<String, Any>,
        ) = Unit

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun anySchema(
            @RequestBody body: UnreadBody<*>,
        ) = Unit

        @ApiDoc("x")
        @ApiErrors
        @GetMapping
        fun wildcard(): ResponseEntity<*>? = null

        @ApiDoc("x")
        @ApiErrors
        @GetMapping
        fun tree(): List<JsonNode> = emptyList()

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun openField(
            @RequestBody body: OpenField,
        ): OpenField = body

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun entity(input: HttpEntity<LoginRequest>) = Unit

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun upload(
            @RequestParam input: MultipartFile,
        ) = Unit

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun uploads(
            @RequestParam input: List<MultipartFile>,
        ) = Unit

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun rawRequest(input: HttpServletRequest) = Unit

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun stream(input: InputStream) = Unit

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun reader(input: Reader) = Unit

        @ApiDoc("x")
        @ApiErrors
        @PostMapping
        fun form(input: Form) = Unit
    }

    /** `any` und `tree` sagen dem Aufrufer nichts. */
    @Suppress("unused")
    data class OpenField(
        val any: List<Any>,
        val tree: JsonNode?,
    )

    @Suppress("unused")
    data class Form(
        val name: String,
    )

    object TestBody : BodySchema("Test")

    private companion object {
        const val PATH = "/api/v1/openapi.json"
        val STATUSES = 400..599
        val BOXED = listOf(Int::class, Long::class, Boolean::class, Double::class).map { it.javaObjectType }

        /** Was der Beschreibung von [handler] fehlt. */
        fun gaps(handler: HandlerMethod): List<String> {
            val doc = handler.getMethodAnnotation(ApiDoc::class.java)
            val errors = handler.getMethodAnnotation(ApiErrors::class.java)
            val action = handler.getMethodAnnotation(TokenAccess::class.java)?.action
            val body = handler.methodParameters.find { it.hasParameterAnnotation(RequestBody::class.java) }?.genericParameterType
            val parameters = handler.methodParameters.filter { "${handler.beanType.simpleName}.${handler.method.name}" !in SESSION_CALLS }
            return buildList {
                if (doc == null) add("no @ApiDoc")
                if (doc?.summary?.isBlank() == true) add("no summary")
                if (errors == null) add("no @ApiErrors")
                errors?.keys?.filterNot { it in errorStatus }?.forEach { add("unknown error key $it") }
                if (action != null && PermissionAction.fromKey(action) == null) add("unknown action $action")
                if (body != null && !hasBodySchema(body)) add("body without a schema")
                parameters.filterNot(::isDescribed).forEach { add("parameter ${it.parameter.name} is not described") }
                if (handler.beanType != OpenApiController::class.java && !hasSchema(handler.returnType.genericParameterType)) {
                    add("answer without a schema")
                }
            }.map { "${handler.beanType.simpleName}.${handler.method.name}: $it" }
        }

        /** Anmeldung und Passwortwechsel reichen Anfrage und Antwort nur an die Sitzungsverwaltung weiter. */
        private val SESSION_CALLS = setOf("SessionController.login", "SessionController.changePassword")

        /** Felder mit Werten, deren Form erst das Feld des Tickets bestimmt; ihre Beschreibung steht am Feld. */
        private val OPEN_FIELDS =
            setOf(
                "WorkItemResponse.fields",
                "WorkItemSummaryResponse.fields",
                "ActivityResponse.oldValue",
                "ActivityResponse.newValue",
                "FieldResponse.validation",
                "FieldBindingResponse.defaultValue",
                "Example.value",
            )

        /** Alles, was nicht aus Pfad, Abfrage, Kopfzeile oder beschriebenem Körper kommt, sähe die Beschreibung nicht. */
        private fun isDescribed(parameter: MethodParameter): Boolean =
            when {
                parameter.hasParameterAnnotation(RequestBody::class.java) -> true
                parameter.hasParameterAnnotation(RequestParam::class.java) -> "Multipart" !in parameter.genericParameterType.typeName
                else -> listOf(PathVariable::class.java, RequestHeader::class.java).any { parameter.hasParameterAnnotation(it) }
            }

        private fun hasBodySchema(type: Type): Boolean =
            if (type is ParameterizedType && type.rawType == UnreadBody::class.java) {
                val schema = type.actualTypeArguments.single()
                schema is Class<*> && schema.kotlin.objectInstance is BodySchema
            } else {
                type is Class<*> && type.kotlin.isData && hasSchema(type)
            }

        private fun hasSchema(type: Type): Boolean =
            when (type) {
                is ParameterizedType -> type.actualTypeArguments.all(::hasSchema)
                is WildcardType -> type.upperBounds.none { it == Any::class.java } && type.upperBounds.all(::hasSchema)
                is Class<*> -> if (type.name.startsWith("org.protrack.")) hasClosedFields(type) else type in PLAIN || type.isPrimitive
                else -> false
            }

        private val PLAIN = setOf(String::class.java, UUID::class.java, Instant::class.java, LocalDate::class.java) + BOXED

        private fun hasClosedFields(type: Class<*>): Boolean =
            type.isEnum ||
                type.declaredFields
                    .filterNot { Modifier.isStatic(it.modifiers) || "${type.simpleName}.${it.name}" in OPEN_FIELDS }
                    .all { hasSchema(it.genericType) }
    }
}
