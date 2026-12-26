package org.protrack.openapi

import com.fasterxml.jackson.annotation.JsonInclude
import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.BodySchema
import org.protrack.common.http.Described
import org.protrack.common.http.KeysOf
import org.protrack.common.http.PageLimit
import org.protrack.common.http.PlainId
import org.protrack.common.http.PlainNumber
import org.protrack.common.http.TokenAccess
import org.protrack.common.http.UnreadBody
import org.protrack.platform.Idempotency
import org.protrack.project.RefusalCause
import org.protrack.query.QueryLimits
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.mvc.method.RequestMappingInfo
import tools.jackson.databind.JsonNode
import java.lang.reflect.ParameterizedType
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.primaryConstructor

private const val PROBLEM = "Problem"
private const val INVALID = "request.invalid"
private const val IF_MATCH = "If-Match"
private const val RETRY_AFTER = "Retry-After"
private val METHODS = listOf("get", "post", "put", "patch", "delete")

/** Ohne Anmeldung erreichbar; `OpenApiTest` vergleicht das mit dem Server. */
private val PUBLIC = setOf("post /api/v1/session", "get /api/v1/password-links/{token}", "post /api/v1/password-links/{token}")

private val TEXT: Json = mapOf("type" to "string")

/**
 * Macht aus dem Dokument von springdoc die Beschreibung in `docs/api/openapi.json` (Spec S1-7 4.7). Von springdoc kommen Pfade, Parameter und
 * die Schemata der Kotlin-Klassen. Was es nicht sieht, steht im Code: Körper in [BodySchema], Fehler in [ApiErrors], alles Übrige in [ApiDoc],
 * die Freigabe für Tokens in [TokenAccess]. [errorStatus] nennt zu jedem Schlüssel den Status.
 */
internal class OpenApiDocument(
    private val raw: JsonNode,
    private val handlers: Map<RequestMappingInfo, HandlerMethod>,
    private val errorStatus: Map<String, Int>,
) {
    /** Endpunkt mit allem, wovon seine Beschreibung abhängt. */
    private class Endpoint(
        val method: String,
        val path: String,
        val handler: HandlerMethod,
        val source: JsonNode,
    ) {
        val name: String = handler.shortLogMessage
        val doc = checkNotNull(handler.getMethodAnnotation(ApiDoc::class.java)) { "$name has no @ApiDoc" }
        val action = handler.getMethodAnnotation(TokenAccess::class.java)?.action
        val isOpen = action != null
        val isPublic = "$method $path" in PUBLIC
        val body = handler.methodParameters.find { it.hasParameterAnnotation(RequestBody::class.java) }
        val parameters = source["parameters"]?.toList().orEmpty()
        val needsRevision = parameters.any { it.text("name") == IF_MATCH }

        fun declared(parameter: String) =
            checkNotNull(handler.method.parameters.find { it.name == parameter }) { "$name has no parameter $parameter" }
    }

    private val bodies = BodySchemas()
    private val operationIds = mutableSetOf<String>()

    /** Aufrufe mit `Idempotency-Key`. */
    private val repeatable = sortedSetOf<String>()

    /** Antworten, die viele Aufrufe gleich haben. */
    private val sharedAnswers = sortedMapOf<String, Json>()

    /** Klassen, die als Körper gelesen werden: Bei ihnen heißt Pflicht, dass der Aufrufer das Feld nennen muss. */
    private val requestClasses =
        handlers.values
            .flatMap { it.methodParameters.toList() }
            .filter { it.hasParameterAnnotation(RequestBody::class.java) }
            .map { it.parameterType.name }

    fun build(): Json {
        val paths = sortedMapOf<String, MutableMap<String, Json>>()
        for ((info, handler) in handlers) {
            val served = info.patternValues.filter { it.startsWith("/api/") }
            for (path in served) {
                for (method in info.methodsCondition.methods.map { it.name.lowercase() }) {
                    val endpoint = Endpoint(method, path, handler, raw["paths"][path][method])
                    paths.getOrPut(path, ::mutableMapOf)[method] = operation(endpoint)
                }
            }
        }
        paths.getValue("/api/v1/session")["delete"] = logout()
        return mapOf(
            "openapi" to raw["openapi"],
            "info" to mapOf("title" to "ProTrack", "version" to "1", "description" to about()),
            "servers" to listOf(mapOf("url" to "/")),
            "paths" to paths.mapValues { (_, operations) -> operations.toSortedMap(compareBy(METHODS::indexOf)) },
            "components" to components(),
        )
    }

    private fun operation(endpoint: Endpoint): Json =
        buildMap {
            val id = operationId(endpoint)
            if (endpoint.doc.repeatable) repeatable += id
            put("operationId", id)
            put("tags", listOf(module(endpoint.handler.beanType)))
            put("summary", endpoint.doc.summary)
            endpoint.doc.description
                .takeIf(String::isNotEmpty)
                ?.let { put("description", it) }
            put("x-token-access", tokenAccess(endpoint.action))
            put("security", security(endpoint.method, endpoint.isPublic, endpoint.isOpen))
            val parameters = parameters(endpoint)
            if (parameters.isNotEmpty()) put("parameters", parameters)
            endpoint.body?.let { put("requestBody", mapOf("required" to true, "content" to json(bodySchema(endpoint)))) }
            val status = endpoint.handler.getMethodAnnotation(ResponseStatus::class.java)?.value ?: HttpStatus.valueOf(endpoint.doc.status)
            put("responses", mapOf("${status.value()}" to success(status, endpoint)) + errors(endpoint))
        }

    private fun module(type: Class<*>) = type.packageName.removePrefix("org.protrack.").substringBefore('.')

    private fun operationId(endpoint: Endpoint): String {
        val type = endpoint.handler.beanType
        val method = endpoint.handler.method.name
        val isOverloaded = type.declaredMethods.count { it.name == method && it.isAnnotationPresent(ApiDoc::class.java) } > 1
        val prefix = type.simpleName.removeSuffix("Controller").replaceFirstChar(Char::lowercase)
        val suffix = if (isOverloaded && "{key}" in endpoint.path) "InProject" else ""
        val id = prefix + method.replaceFirstChar(Char::uppercase) + suffix
        check(operationIds.add(id)) { "two operations are named $id" }
        return id
    }

    private fun tokenAccess(action: String?): Json =
        buildMap {
            put("open", action != null)
            action?.let { put("action", it) }
        }

    private fun security(
        method: String,
        isPublic: Boolean,
        isOpen: Boolean,
    ): List<Json> {
        val session = listOfNotNull("session".takeUnless { isPublic }, "csrf".takeIf { method != "get" })
        val ways = listOf(session, if (isOpen) listOf("token") else emptyList())
        return ways.filter { it.isNotEmpty() }.map { way -> way.associateWith { emptyList<String>() } }
    }

    private fun parameters(endpoint: Endpoint): List<Json> =
        endpoint.parameters.map { parameter(endpoint, it) } + listOfNotNull(IDEMPOTENCY_KEY.takeIf { endpoint.doc.repeatable })

    private fun parameter(
        endpoint: Endpoint,
        source: JsonNode,
    ): Json {
        val name = source.text("name")
        val isRevision = name == IF_MATCH
        val declared = endpoint.declared(if (isRevision) "ifMatch" else name)
        return buildMap {
            put("name", name)
            put("in", source["in"])
            val text = if (isRevision) "`ETag` der letzten Antwort." else declared.getAnnotation(Described::class.java)?.text
            text?.let { put("description", it) }
            put("required", isRevision || source["required"].booleanValue())
            put("schema", parameterSchema(declared.type) ?: rename(source["schema"]))
        }
    }

    private fun parameterSchema(type: Class<*>): Json? =
        when (type) {
            PlainId::class.java -> mapOf("type" to "string", "format" to "uuid")
            PlainNumber::class.java -> mapOf("type" to "integer", "format" to "int64", "minimum" to 0)
            PageLimit::class.java -> PAGE_LIMIT
            else -> null
        }

    private fun bodySchema(endpoint: Endpoint): Json {
        val body = endpoint.body!!
        if (body.parameterType != UnreadBody::class.java) return schemaRef(shortName(body.parameterType.name.replace('$', '.')))
        val schema = (body.genericParameterType as ParameterizedType).actualTypeArguments.single() as Class<*>
        return bodies.ref(checkNotNull(schema.kotlin.objectInstance) { "${endpoint.name}: $schema is not an object" })
    }

    private fun json(schema: Any): Json = mapOf("application/json" to mapOf("schema" to schema))

    private fun success(
        status: HttpStatus,
        endpoint: Endpoint,
    ): Json =
        buildMap {
            put("description", status.reasonPhrase)
            val headers = listOfNotNull("ETag".takeIf { endpoint.doc.etag }, Idempotency.REPLAYED_HEADER.takeIf { endpoint.doc.repeatable })
            if (headers.isNotEmpty()) put("headers", headerRefs(headers))
            val isDocument = endpoint.handler.returnType.parameterType == ByteArray::class.java
            val content =
                endpoint.source["responses"]
                    .first()
                    .path("content")
                    .firstOrNull()
            val schema = if (isDocument) mapOf("type" to "object") else content?.let { rename(it["schema"]) }
            if (schema != null && status != HttpStatus.NO_CONTENT) put("content", json(schema))
        }

    private fun headerRefs(names: List<String>): Json = names.associateWith { mapOf("\$ref" to "#/components/headers/$it") }

    /** Fehler, die sich aus Pfad, Kopfzeilen, Körper und Freigabe ergeben. */
    private fun generalKeys(endpoint: Endpoint): Set<String> =
        buildSet {
            // Wer `Authorization` schickt, trifft auf das Tor, auch wo niemand angemeldet sein muss.
            add("token.invalid")
            add("token.forbidden")
            if (!endpoint.isPublic) add("auth.required")
            if (endpoint.method != "get" || endpoint.path.startsWith("/api/v1/admin/")) add("auth.forbidden")
            if ("/projects/{key}" in endpoint.path) add("project.notFound")
            if ("{number}" in endpoint.path) add("workItem.notFound")
            if (endpoint.needsRevision) add("request.ifMatchMissing")
            if (endpoint.doc.repeatable) addAll(IDEMPOTENCY_KEYS)
            if (endpoint.body != null) add("request.tooLarge")
            if (endpoint.isOpen) add("server.error")
        }

    private fun ownKeys(endpoint: Endpoint): Set<String> {
        val declared = checkNotNull(endpoint.handler.getMethodAnnotation(ApiErrors::class.java)) { "${endpoint.name} has no @ApiErrors" }
        return declared.keys.toSet()
    }

    private fun errors(endpoint: Endpoint): Json {
        val general = generalKeys(endpoint)
        val own = ownKeys(endpoint) - general
        val byStatus = sortedMapOf<Int, MutableSet<String>>()
        for (key in general + own) byStatus.getOrPut(errorStatus[key] ?: error("unknown error key $key"), ::sortedSetOf) += key

        // Diese beiden sind bloßer Text und passen immer.
        val hasConversions = endpoint.parameters.any { it.text("name") !in setOf("key", "token") }
        val hasBody = endpoint.body != null
        val invalid = listOfNotNull(400.takeIf { hasConversions || hasBody }, 406, 415.takeIf { hasBody })
        invalid.forEach { byStatus.getOrPut(it, ::sortedSetOf) += INVALID }
        return byStatus.entries.associate { (status, keys) ->
            "$status" to if (keys.any { it in own }) problem(status, keys) else shared(status, keys)
        }
    }

    private fun shared(
        status: Int,
        keys: Set<String>,
    ): Json {
        val name = "$status-" + keys.joinToString("-")
        sharedAnswers[name] = problem(status, keys)
        return mapOf("\$ref" to "#/components/responses/$name")
    }

    private fun problem(
        status: Int,
        keys: Set<String>,
    ): Json =
        buildMap {
            put("description", HttpStatus.valueOf(status).reasonPhrase)
            if ("request.idempotencyKeyInProgress" in keys) put("headers", headerRefs(listOf(RETRY_AFTER)))
            val key = mapOf("properties" to mapOf("key" to mapOf("enum" to keys.toList())))
            put("content", mapOf("application/problem+json" to mapOf("schema" to mapOf("allOf" to listOf(schemaRef(PROBLEM), key)))))
        }

    /** Die Abmeldung ist ein Filter von Spring Security, kein Endpunkt, den Spring MVC kennt. */
    private fun logout(): Json =
        mapOf(
            "operationId" to "sessionLogout",
            "tags" to listOf("identity"),
            "summary" to "Abmelden",
            "description" to "Antwortet auch ohne Sitzung mit 204.",
            "x-token-access" to tokenAccess(null),
            "security" to security("delete", isPublic = true, isOpen = false),
            "responses" to
                mapOf(
                    "204" to mapOf("description" to HttpStatus.NO_CONTENT.reasonPhrase),
                    "401" to shared(401, setOf("token.invalid")),
                    "403" to shared(403, sortedSetOf("auth.forbidden", "token.forbidden")),
                ),
        )

    private fun components(): Json {
        val schemas = sortedMapOf<String, Json>()
        schemas.putAll(bodies.schemas)
        for ((name, schema) in raw["components"]["schemas"].properties()) {
            val type = classOf(name) ?: continue
            val short = shortName(name)
            check(schemas.put(short, classSchema(type, schema)) == null) { "two schemas are named $short" }
        }
        check(schemas.put(PROBLEM, PROBLEM_SCHEMA) == null) { "$PROBLEM is taken" }
        return mapOf("schemas" to schemas, "responses" to sharedAnswers, "headers" to HEADERS, "securitySchemes" to SECURITY_SCHEMES)
    }

    /** Klasse zu einem Schema von springdoc; null bei denen, die hier anders beschrieben sind. */
    private fun classOf(schemaName: String): Class<*>? {
        if (!schemaName.startsWith("org.protrack.") || schemaName.startsWith("org.protrack.common.http.")) return null
        val packageName = schemaName.split('.').takeWhile { it.first().isLowerCase() }.joinToString(".")
        return Class.forName(packageName + "." + shortName(schemaName).replace('.', '$'))
    }

    private fun shortName(schemaName: String) = schemaName.split('.').dropWhile { it.first().isLowerCase() }.joinToString(".")

    /**
     * Jackson schreibt auch leere Felder; nur was `NON_NULL` trägt, kann fehlen. springdoc hält dagegen jedes Feld, das null sein darf, für
     * freiwillig, und das stimmt nur für Anfragen.
     */
    private fun classSchema(
        type: Class<*>,
        source: JsonNode,
    ): Json {
        val fields = type.kotlin.primaryConstructor!!.parameters
        val names = fields.map { it.name!! }
        val known = source["properties"].propertyNames()
        check(known.toSet() == names.toSet()) { "$type has $names, springdoc sees $known" }
        val needed = source["required"]?.toList().orEmpty().map { it.stringValue() }
        val required = if (type.name in requestClasses) names.filter { it in needed } else names.filterNot { isLeftOut(type, it) }
        return buildMap {
            put("type", "object")
            if (required.isNotEmpty()) put("required", required)
            val properties =
                fields.associate { field ->
                    val description = field.findAnnotation<Described>()?.let { mapOf("description" to it.text) }.orEmpty()
                    field.name!! to withKeys(rename(source["properties"][field.name]), field.findAnnotation<KeysOf>()) + description
                }
            put("properties", properties)
        }
    }

    private fun withKeys(
        schema: Json,
        origin: KeysOf?,
    ): Json {
        if (origin == null) return schema
        val constants = origin.values.java.enumConstants
        val keys = mapOf("enum" to constants.map { it.javaClass.getMethod("getKey").invoke(it) })
        val items = schema["items"] as Map<*, *>? ?: return schema + keys
        return schema + mapOf("items" to items + keys)
    }

    private fun isLeftOut(
        type: Class<*>,
        field: String,
    ) = type.getDeclaredField(field).getAnnotation(JsonInclude::class.java)?.value == JsonInclude.Include.NON_NULL

    /** Kopie mit kurzen Namen; ein Verweis auf `JsonNode` heißt beliebiges JSON. */
    private fun rename(schema: JsonNode): Json {
        val target = schema["\$ref"]?.stringValue()?.substringAfterLast('/')
        val copy = schema.properties().associate { (name, value) -> name to renamed(value) } - "\$ref"
        // springdoc macht aus einem `JsonNode?` „beliebig oder null“, und null träfe auf beides zu.
        val rest = if (emptyMap<String, Any>() in (copy["oneOf"] as? List<*>).orEmpty()) copy - "oneOf" else copy
        return if (target == null || target == JsonNode::class.java.name) rest else schemaRef(shortName(target)) + rest
    }

    private fun renamed(value: JsonNode): Any =
        when {
            value.isObject -> rename(value)
            value.isArray -> value.toList().map(::renamed)
            else -> value
        }

    private companion object {
        fun JsonNode.text(field: String): String = get(field).stringValue()

        val IDEMPOTENCY_KEYS =
            listOf("request.idempotencyKeyRequired", "request.idempotencyKeyInProgress", "request.idempotencyKeyReused")

        val PAGE_LIMIT: Json =
            mapOf("type" to "integer", "minimum" to 1, "maximum" to PageLimit.MAX, "default" to PageLimit.DEFAULT.toInt())

        val IDEMPOTENCY_KEY: Json =
            mapOf(
                "name" to Idempotency.HEADER,
                "in" to "header",
                "description" to
                    "Frei gewählt, je neuem Vorhaben ein eigener; gilt 24 Stunden. Für Tokens Pflicht, sonst 400 " +
                    "`request.idempotencyKeyRequired`; für Menschen freiwillig.",
                "required" to false,
                "schema" to mapOf("type" to "string", "minLength" to 1, "maxLength" to Idempotency.MAX_KEY),
            )

        val HEADERS: Json =
            mapOf(
                "ETag" to header("Revision in Anführungszeichen, für `If-Match`.", TEXT),
                Idempotency.REPLAYED_HEADER to header("Nur bei einer Wiederholung: `true`. Der Aufruf hat nichts noch einmal getan.", TEXT),
                RETRY_AFTER to header("Sekunden bis zum nächsten Versuch.", mapOf("type" to "integer")),
            )

        private fun header(
            description: String,
            schema: Json,
        ): Json = mapOf("description" to description, "schema" to schema)

        val SECURITY_SCHEMES: Json =
            mapOf(
                "session" to mapOf("type" to "apiKey", "in" to "cookie", "name" to "SESSION"),
                "csrf" to
                    mapOf(
                        "type" to "apiKey",
                        "in" to "header",
                        "name" to "X-XSRF-TOKEN",
                        "description" to "Wert des Cookies `XSRF-TOKEN`; nur bei Aufrufen mit Sitzung und beim Anmelden.",
                    ),
                "token" to
                    mapOf("type" to "http", "scheme" to "bearer", "description" to "Token im Auftrag; angelegt mit `POST /api/v1/tokens`."),
            )

        val PROBLEM_SCHEMA: Json =
            mapOf(
                "type" to "object",
                "description" to "Fehler; `key` ist der feste Schlüssel, alles Weitere hängt an ihm.",
                "required" to listOf("type", "title", "status", "key"),
                "properties" to
                    mapOf(
                        "type" to mapOf("const" to "about:blank"),
                        "title" to TEXT,
                        "status" to mapOf("type" to "integer"),
                        "instance" to TEXT,
                        "key" to TEXT,
                        "cause" to
                            mapOf(
                                "enum" to RefusalCause.entries.map { it.key },
                                "description" to "Nur bei `token.forbidden`: woran es liegt.",
                            ),
                        "action" to
                            TEXT + mapOf("description" to "Nur bei `token.forbidden`, wenn der Endpunkt Tokens offensteht."),
                        "path" to TEXT + mapOf("description" to "Nur bei `query.…`: Stelle in der Anfrage."),
                        "problem" to TEXT + mapOf("description" to "Nur bei `query.…`: Art des Fehlers."),
                        "violations" to violations("rule" to TEXT, "status" to TEXT_OR_NULL, "transition" to TEXT_OR_NULL),
                        "conditions" to violations("transition" to TEXT, "problem" to TEXT),
                    ),
            )

        private val TEXT_OR_NULL: Json get() = mapOf("type" to listOf("string", "null"))

        private fun violations(vararg fields: Pair<String, Json>): Json =
            mapOf(
                "type" to "array",
                "description" to "Nur bei `workflow.modelInvalid`: alle Verstöße.",
                "items" to mapOf("type" to "object", "required" to fields.map { it.first }, "properties" to mapOf(*fields)),
            )
    }

    private fun about(): String =
        """
        Schnittstelle von ProTrack. `x-token-access` nennt je Aufruf, ob er Tokens offensteht und welche Aktion er braucht.

        **Anmeldung.** Menschen mit Sitzung (Cookie `SESSION`), Agenten mit einem Token im Auftrag (`Authorization: Bearer …`). Was `security`
        nur mit Sitzung nennt, antwortet jedem Token 403 `token.forbidden`. Ein ungültiger, abgelaufener oder widerrufener Token ist überall
        401 `token.invalid`.

        **Verweigert.** 403 `token.forbidden` nennt in `cause`, woran es liegt: am Token selbst und seinem Zuschnitt (`token`), an
        Agentengrenze oder Sperre im Projekt (`project`) oder am Recht des Menschen (`user`), und in `action` die Aktion, die fehlt.

        **Wiederholen.** ${repeatable.joinToString { "`$it`" }} nehmen einen `${Idempotency.HEADER}`; für Tokens ist er dort Pflicht. Andere
        Aufrufe beachten ihn nicht. Eine Wiederholung tut nichts noch einmal und trägt `${Idempotency.REPLAYED_HEADER}: true`. Läuft der erste
        Aufruf noch, kommt 409 mit `Retry-After`.

        **Gleichzeitiges Ändern.** Antworten tragen die Revision als `ETag`; Änderungen verlangen sie in `If-Match`. Fehlt sie, kommt 428, ist
        sie veraltet, 412.

        **Listen in Seiten.** Vorgabe ${PageLimit.DEFAULT} Einträge (`limit`), höchstens ${PageLimit.MAX}.
        Die Suche höchstens ${QueryLimits.PAGE}, Vorgabe ${QueryLimits.DEFAULT_PAGE}. Lange Texte der Historie sind gekürzt; `truncated` sagt es.

        **Unbekannte Felder.** Körper, deren Schema `additionalProperties: false` nennt, lehnen unbekannte Felder mit 400 ab, meist als
        `request.invalid`; die Suche antwortet mit `query.invalid`, Prüfungen an Feldern mit `field.validationInvalid`. Doppelte Felder sind
        dort überall `request.invalid`. Alle anderen Körper übergehen unbekannte Felder, und von doppelten zählt das letzte.

        **Fehler des Servers.** 500 mit dem Schlüssel `server.error` bekommen nur Tokens. Bei Aufrufen mit Sitzung hat ein Fehler 500 keinen
        festen Schlüssel.

        **Grenzen.** Ein Körper über 2 MB ist 413 `request.tooLarge`. Antworten sind JSON, Fehler `application/problem+json`; wer beides nicht
        annimmt, bekommt 406.
        """.trimIndent()
}
