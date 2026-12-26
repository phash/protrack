package org.protrack.testsupport

import org.springframework.http.server.PathContainer
import org.springframework.web.util.pattern.PathPattern
import org.springframework.web.util.pattern.PathPatternParser
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText
import kotlin.io.path.walk

/** Wurzel des Repositorys. */
val rootDir: Path = Path.of(System.getProperty("protrack.rootDir"))

/** Die eingecheckte Beschreibung der Schnittstelle. */
object OpenApiFile {
    val path: Path = rootDir.resolve("docs/api/openapi.json")

    val document: JsonNode by lazy { JsonMapper().readTree(path.readText()) }

    data class Operation(
        val method: String,
        val path: String,
        val node: JsonNode,
    ) {
        val id: String get() = node["operationId"].stringValue()
        val parameters: List<JsonNode> get() = node["parameters"]?.toList().orEmpty()
        val pattern: PathPattern = PathPatternParser.defaultInstance.parse(path)

        /** Beschriebene Antwort mit [status], auch eine gemeinsame unter `components`. */
        fun answer(status: Int): JsonNode? {
            val answer = node["responses"][status.toString()] ?: return null
            val shared = answer["\$ref"]?.stringValue()?.substringAfterLast('/') ?: return answer
            return document["components"]["responses"][shared]
        }

        /** Schlüssel, die die Beschreibung zu [status] nennt; null, wenn sie den Status nicht kennt. */
        fun errorKeys(status: Int): List<String>? =
            answer(status)?.at("/content/application~1problem+json/schema/allOf/1/properties/key/enum")?.toList()?.map { it.stringValue() }
    }

    val operations: List<Operation> by lazy {
        document["paths"].properties().flatMap { (path, methods) ->
            methods.properties().map { (method, node) -> Operation(method.uppercase(), path, node) }
        }
    }

    /** Wie Spring MVC: Unter mehreren passenden Mustern gilt das genauere. */
    fun operationFor(
        method: String,
        path: String,
    ): Operation? {
        val container = PathContainer.parsePath(path)
        val matching = operations.filter { it.pattern.matches(container) }
        val best = matching.minWithOrNull { a, b -> PathPattern.SPECIFICITY_COMPARATOR.compare(a.pattern, b.pattern) } ?: return null
        return matching.find { it.path == best.path && it.method == method }
    }
}

/**
 * Jeder Fehlerschlüssel des Servers mit seinem Status, aus dem Quelltext gelesen. `request.invalid` fehlt: Ihn gibt es außer mit 400 auch mit
 * 405, 406 und 415.
 */
val errorStatus: Map<String, Int> by lazy {
    val thrown = Regex("""\b\w+Exception\(\s*"([a-zA-Z]+\.[a-zA-Z]+)",\s*(\d{3})""")
    val refused = Regex("""\brefused\(\s*"(workflow\.[a-zA-Z]+)"""")
    val byKey = mutableMapOf<String, MutableSet<Int>>()
    rootDir.resolve("app/src/main/kotlin").walk().filter { it.extension == "kt" }.forEach { file ->
        val text = file.readText()
        thrown.findAll(text).forEach { byKey.getOrPut(it.groupValues[1], ::mutableSetOf) += it.groupValues[2].toInt() }
        refused.findAll(text).forEach { byKey.getOrPut(it.groupValues[1], ::mutableSetOf) += 409 }
    }
    byKey.remove("request.invalid")
    val fixed =
        mapOf(
            "auth.required" to 401,
            "auth.invalid" to 401,
            "auth.forbidden" to 403,
            "token.invalid" to 401,
            "token.forbidden" to 403,
            "request.tooLarge" to 413,
            "server.error" to 500,
        )
    fixed.forEach { (key, status) -> byKey.getOrPut(key, ::mutableSetOf) += status }
    byKey.mapValues { (key, statuses) -> checkNotNull(statuses.singleOrNull()) { "$key has several statuses: $statuses" } }
}
