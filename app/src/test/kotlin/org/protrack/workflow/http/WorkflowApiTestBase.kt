package org.protrack.workflow.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.protrack.workitem.http.WorkItemApiTestBase
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import org.springframework.test.web.servlet.MvcResult

internal const val ADMIN = "/api/v1/admin"
internal const val PROJECT = "/api/v1/projects/PT"
internal const val REV1 = "\"1\""
internal val FORBIDDEN = 403 to "auth.forbidden"
internal val INVALID = 400 to "request.invalid"

/** Körper und Antworten für die HTTP-Tests der Workflows. */
abstract class WorkflowApiTestBase : WorkItemApiTestBase() {
    /** Status und Fehlerschlüssel; bei Erfolg null, denn auch eine Definition hat ein `key`. */
    protected val MvcResult.answer: Pair<Int, String?> get() = status to key.takeIf { status >= 400 }

    protected fun MvcResult.ok(status: Int = 200): MvcResult = also { assertThat(it.status).`as`(it.json).isEqualTo(status) }

    /** Alles, was ein Aufrufer unterscheiden kann; der angefragte Pfad [base] zählt nicht als Unterschied. */
    protected fun MvcResult.visible(base: String) =
        Triple(status, json.replace(base, "{base}"), response.headerNames.associateWith(response::getHeaders))

    protected fun statusJson(
        key: String,
        category: String = "open",
        isEnd: Boolean = category == "done",
        name: String = "Name $key",
    ) = """{"key":"$key","name":"$name","category":"$category","isEnd":$isEnd}"""

    protected fun stepJson(
        key: String,
        from: String,
        to: String,
        condition: String? = null,
        name: String = "Name $key",
    ) = """{"key":"$key","name":"$name","from":"$from","to":"$to","condition":${condition?.let { "\"$it\"" }}}"""

    protected fun modelJson(
        statuses: List<String>,
        steps: List<String>,
        initial: String = "open",
    ) = """{"initial":"$initial","statuses":[${statuses.joinToString(",")}],"transitions":[${steps.joinToString(",")}]}"""

    /** open → doing → done; [condition] gilt für den ersten Übergang. */
    protected fun simpleModel(condition: String? = null) =
        modelJson(
            listOf(statusJson("open"), statusJson("doing", "in_progress"), statusJson("done", "done")),
            listOf(stepJson("start", "open", "doing", condition), stepJson("finish", "doing", "done")),
        )

    protected fun draft(
        key: String,
        model: String = simpleModel(),
        name: String = "Eigener",
    ) = """{"key":"$key","name":"$name","model":$model}"""

    protected fun createWorkflow(
        base: String,
        cookie: Cookie,
        key: String,
        model: String = simpleModel(),
    ): String = call(POST, "$base/workflows", cookie, draft(key, model)).ok(201).field("id")

    protected fun bindWorkflow(
        base: String,
        cookie: Cookie,
        typeId: Any,
        definitionId: String,
    ) = call(PUT, "$base/workflow-bindings/$typeId", cookie, """{"definitionId":"$definitionId"}""").ok(204)

    /**
     * Alle Methoden und Pfade der Controller dieses Pakets. Gewählt nach Paket statt nach Pfad, damit auch ein neuer Pfad an anderer
     * Stelle oder mit anderem Namen der Variablen auffällt; ein Pfad ohne Methode nimmt jede an und erscheint mit null.
     */
    protected fun workflowPaths(): Set<Pair<HttpMethod?, String>> =
        mappings.handlerMethods
            .filterValues { it.beanType.packageName == AdminWorkflowController::class.java.packageName }
            .keys
            .flatMap { info ->
                val methods = info.methodsCondition.methods.ifEmpty { setOf(null) }
                info.patternValues.flatMap { pattern -> methods.map { it?.asHttpMethod() to pattern } }
            }.toSet()

    protected fun rowsOf(vararg tables: String) = tables.map { jdbc.sql("SELECT * FROM $it ORDER BY 1, 2").query().listOfRows() }
}
