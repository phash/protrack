package org.protrack.testsupport

import com.networknt.schema.InputFormat
import com.networknt.schema.Schema
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import org.protrack.platform.Idempotency
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.util.concurrent.ConcurrentHashMap

/**
 * Hält jede Antwort, die ein Test mit `MockMvc` bekommt, gegen `docs/api/openapi.json`: Status, Körper, Fehlerschlüssel und Kopfzeilen, dazu
 * jeden Körper, den der Server angenommen hat. So prüfen alle vorhandenen Tests der Schnittstelle nebenbei die Beschreibung (Spec S1-7 4.7).
 * Pfade, die sie nicht nennt, gehören Testcontrollern.
 */
object ApiContract {
    /** Aufrufe, deren Erfolg schon geprüft wurde. */
    val answered: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Ein einziges Schema, dessen Felder die Prüfungen sind, etwa `commentAdd-201`: Je Prüfung ein eigenes hielte jedes Mal alle Bausteine im
     * Speicher. Streng heißt: Ein Feld, das die Beschreibung nicht nennt, ist hier ein Fehler, für Aufrufer nicht.
     */
    private val strict: Schema by lazy {
        val mapper = JsonMapper()
        val document = mapper.createObjectNode()
        val parts = OpenApiFile.document["components"]["schemas"].deepCopy()
        parts.toList().filter { it.has("properties") }.forEach { (it as ObjectNode).put("additionalProperties", false) }
        document.set("components", mapper.createObjectNode().set("schemas", parts))
        val checks = document.putObject("properties")
        for (operation in OpenApiFile.operations) {
            requestSchema(operation)?.let { checks.set("${operation.id}-request", it) }
            for (status in operation.node["responses"].propertyNames()) {
                val content = operation.answer(status.toInt())!!["content"] ?: continue
                checks.set("${operation.id}-$status", content.single()["schema"])
            }
        }
        SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(document)
    }

    fun check(
        request: MockHttpServletRequest,
        response: MockHttpServletResponse,
    ) {
        val operation = OpenApiFile.operationFor(request.method!!, request.requestURI!!) ?: return
        val status = response.status
        val name = "${operation.id} $status ${response.contentAsString.take(300)}"
        val described = operation.answer(status) ?: throw AssertionError("status is not described: $name")
        val media = response.contentType?.let { MediaType.parseMediaType(it) }?.let { "${it.type}/${it.subtype}" }
        val content = described["content"]
        if (response.contentAsByteArray.isEmpty() || content == null) {
            if (content != null || response.contentAsByteArray.isNotEmpty()) throw AssertionError("body does not fit: $name")
        } else {
            if (!content.has(media)) throw AssertionError("$media is not described: $name")
            val errors = errors("${operation.id}-$status", response.contentAsByteArray.decodeToString())
            if (errors.isNotEmpty()) throw AssertionError("answer does not fit its schema: $name\n" + errors.joinToString("\n"))
        }
        for (header in listOf("ETag", "Retry-After")) {
            val isDescribed = described.path("headers").has(header)
            if (isDescribed != (response.getHeader(header) != null) && !(header == "Retry-After" && isDescribed)) {
                throw AssertionError("header $header is ${if (isDescribed) "missing" else "not described"}: $name")
            }
        }
        // Sie steht nur an einer Wiederholung, fehlt also zu Recht.
        val replayed = Idempotency.REPLAYED_HEADER
        if (response.containsHeader(replayed) && !described.path("headers").has(replayed)) {
            throw AssertionError("header $replayed is not described: $name")
        }
        if (status < 300) {
            checkRequest(operation, request)
            answered += operation.id
        }
    }

    /** Was der Server annahm, muss auch die Beschreibung erlauben. */
    private fun checkRequest(
        operation: OpenApiFile.Operation,
        request: MockHttpServletRequest,
    ) {
        if (requestSchema(operation) == null) return
        val errors = errors("${operation.id}-request", request.contentAsByteArray!!.decodeToString())
        if (errors.isNotEmpty()) throw AssertionError("accepted request does not fit its schema: ${operation.id} $errors")
        val required = operation.parameters.filter { it["required"].booleanValue() }
        for (parameter in required) {
            val name = parameter["name"].stringValue()
            val isGiven =
                when (parameter["in"].stringValue()) {
                    "query" -> request.getParameter(name) != null
                    "header" -> request.getHeader(name) != null
                    else -> true
                }
            if (!isGiven) throw AssertionError("accepted without $name, which is described as required: ${operation.id}")
        }
    }

    private fun errors(
        check: String,
        body: String,
    ): List<String> =
        strict
            .validate("""{"$check":$body}""", InputFormat.JSON) { c -> c.executionConfig { it.formatAssertionsEnabled(true) } }
            .map { "$it" }

    private fun requestSchema(operation: OpenApiFile.Operation): JsonNode? =
        operation.node.at("/requestBody/content/application~1json/schema").takeUnless { it.isMissingNode }
}

@TestConfiguration(proxyBeanMethods = false)
class ApiContractConfig {
    @Bean
    fun apiContract() =
        MockMvcBuilderCustomizer { builder ->
            (builder as DefaultMockMvcBuilder).alwaysDo<DefaultMockMvcBuilder> {
                ApiContract.check(it.request, it.response)
            }
        }
}
