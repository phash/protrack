package org.protrack.workflow.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.TestData.Companion.DEFAULT_WORKFLOW
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.PATCH
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import org.springframework.test.web.servlet.MvcResult
import tools.jackson.databind.JsonNode
import java.util.UUID

/**
 * Status, Übergang und Wiedereröffnen über HTTP (Spec S1-3 6.3 bis 6.6, 7.4). Dass ein unsichtbares Ticket und ein unsichtbares Projekt
 * auf jedem Pfad wie ein fehlendes antworten, prüft `WorkItemApiIT` mit einer Tabelle, die auch diese Pfade verlangt.
 */
class TicketWorkflowApiIT : WorkflowApiTestBase() {
    private fun fire(
        number: Long,
        transition: String,
        revision: Long,
        cookie: Cookie,
    ) = call(POST, "$ITEMS/$number/workflow/transitions", cookie, """{"transition":"$transition"}""", ifMatch = "\"$revision\"")

    private fun reopen(
        number: Long,
        revision: Long,
        cookie: Cookie,
        body: String = "{}",
    ) = call(POST, "$ITEMS/$number/workflow/reopen", cookie, body, ifMatch = "\"$revision\"")

    private val MvcResult.at: String get() = tree["status"]["key"].stringValue()

    private fun JsonNode.keys() = values().map { it["key"].stringValue() }

    /** open → doing → done, dazu der Kreis doing → open und review nur für `lead`. */
    private fun guarded() =
        modelJson(
            listOf(
                statusJson("open"),
                statusJson("review", "in_progress"),
                statusJson("doing", "in_progress"),
                statusJson("done", "done"),
            ),
            listOf(
                stepJson("start", "open", "doing"),
                stepJson("back", "doing", "open"),
                stepJson("ask", "doing", "review", "hasRole('lead')"),
                stepJson("accept", "review", "done"),
                stepJson("finish", "doing", "done"),
            ),
        )

    @Test
    fun `a ticket moves through its workflow and is reopened`() {
        val s = Setup()
        val number = s.ticket()
        val (open, progress, done) = DEFAULT_WORKFLOW.statuses.map { it.id }
        val path = "$ITEMS/$number/workflow"

        fun status(
            id: UUID,
            key: String,
            name: String,
            category: String = key,
        ) = """{"id":"$id","key":"$key","name":"$name","category":"$category","isEnd":${key == "done"}}"""

        fun state(
            status: String,
            revision: Int,
            transitions: String,
            targets: String? = null,
        ) = """{"status":$status,"definitionId":"${DEFAULT_WORKFLOW.definitionId}","version":1,"revision":$revision,""" +
            """"transitions":[$transitions],"canReopen":${targets != null},"reopenTargets":[${targets.orEmpty()}]}"""
        val isOpen = status(open, "open", "Offen")
        val inProgress = status(progress, "in_progress", "In Arbeit")
        val isDone = status(done, "done", "Erledigt")

        val first = get(path, s.mia).ok()
        val start = """{"key":"start_work","name":"Arbeit beginnen","to":$inProgress,"available":"""
        assertThat(first.json).isEqualTo(state(isOpen, 1, "${start}true}"))
        assertThat(first.etag).isEqualTo(REV1)
        assertThat(first.response.getHeader("Cache-Control")).contains("no-store")
        assertThat(get(path, loggedIn("vic")).ok().json).isEqualTo(state(isOpen, 1, "${start}false}"))

        // Ticket und Ablauf haben je eine eigene Revision.
        call(PATCH, "$ITEMS/$number", s.mia, """{"title":"Neu"}""", ifMatch = REV1).ok()
        val started = fire(number, "start_work", 1, s.mia).ok()
        assertThat(started.at to started.etag).isEqualTo("in_progress" to "\"2\"")
        assertThat(started.json).isEqualTo(get(path, s.mia).json)
        assertThat(get("$ITEMS/$number", s.mia).etag).isEqualTo("\"2\"")

        val finished = fire(number, "finish", 2, s.mia).ok()
        assertThat(finished.json).isEqualTo(state(isDone, 3, "", "$isOpen,$inProgress"))
        assertThat(get(path, loggedIn("vic")).json).isEqualTo(state(isDone, 3, ""))
        val reopened = reopen(number, 3, s.mia).ok()
        assertThat(reopened.at to reopened.etag).isEqualTo("in_progress" to "\"4\"")
        fire(number, "finish", 4, s.mia).ok()
        assertThat(reopen(number, 5, s.mia, """{"targetStatus":"open"}""").ok().at).isEqualTo("open")
        fire(number, "start_work", 6, s.mia).ok()
        fire(number, "finish", 7, s.mia).ok()
        assertThat(reopen(number, 8, s.mia, """{"targetStatus":null}""").ok().at).isEqualTo("in_progress")

        val moves = get("$ITEMS/$number/activity", s.mia).tree.values().filter { it["field"].stringValue() == "status" }
        assertThat(moves).hasSize(8)
        assertThat(moves.last()["newValue"]).isEqualTo(mapper.readTree("""{"id":"$progress","name":"In Arbeit"}"""))
    }

    @Test
    fun `every refusal names its reason`() {
        val s = Setup()
        val id = createWorkflow(PROJECT, s.lea, "own", guarded())
        bindWorkflow(PROJECT, s.lea, s.epic, id)
        val number = s.ticket()

        assertThat(fire(number, "nope", 1, s.mia).answer).isEqualTo(409 to "workflow.transitionUnknown")
        assertThat(fire(number, "finish", 1, s.mia).answer).isEqualTo(409 to "workflow.transitionNotFromStatus")
        assertThat(reopen(number, 1, s.mia).answer).isEqualTo(409 to "workflow.notClosed")
        fire(number, "start", 1, s.mia).ok()
        assertThat(fire(number, "ask", 2, s.mia).answer).isEqualTo(409 to "workflow.conditionNotMet")
        assertThat(fire(number, "finish", 1, s.mia).answer).isEqualTo(412 to "workflow.stateConflict")
        fire(number, "finish", 2, s.mia).ok()

        assertThat(get("$ITEMS/$number/workflow", s.mia).tree["reopenTargets"].keys()).containsExactly("open", "doing")
        assertThat(get("$ITEMS/$number/workflow", s.lea).tree["reopenTargets"].keys()).containsExactly("open", "review", "doing")
        for (target in listOf("review", "done", "gone")) {
            assertThat(reopen(number, 3, s.mia, """{"targetStatus":"$target"}""").answer)
                .`as`(target)
                .isEqualTo(409 to "workflow.targetStatusInvalid")
        }
        // Im neuen Workflow gibt es doing nicht mehr.
        val shorter = modelJson(listOf(statusJson("open"), statusJson("done", "done")), listOf(stepJson("finish", "open", "done")))
        bindWorkflow(PROJECT, s.lea, s.epic, createWorkflow(PROJECT, s.lea, "shorter", shorter))
        assertThat(reopen(number, 3, s.mia).answer).isEqualTo(409 to "workflow.targetStatusRequired")
        assertThat(get("$ITEMS/$number/workflow", s.lea).etag).isEqualTo("\"3\"")
    }

    @Test
    fun `rights per path and role`() {
        val s = Setup()
        val cookies = mapOf("lea" to s.lea, "mia" to s.mia) + listOf("vic", "otto", "root").associateWith(::loggedIn)
        val missing = 404 to "project.notFound"
        val done = 200 to null
        val expected =
            mapOf(
                (GET to "") to mapOf("lea" to done, "mia" to done, "vic" to done, "otto" to missing, "root" to missing),
                (POST to "/transitions") to
                    mapOf("lea" to done, "mia" to done, "vic" to FORBIDDEN, "otto" to missing, "root" to missing),
                (POST to "/reopen") to mapOf("lea" to done, "mia" to done, "vic" to FORBIDDEN, "otto" to missing, "root" to missing),
            )
        assertThat(expected.keys).isEqualTo(mappedPaths("/api/v1/projects/{key}/work-items/{number}/workflow"))

        for ((path, answers) in expected) {
            val answered =
                cookies.mapValues { (_, cookie) ->
                    val number = s.ticket()
                    when (path.second) {
                        "" -> {
                            get("$ITEMS/$number/workflow", cookie)
                        }

                        "/transitions" -> {
                            fire(number, "start_work", 1, cookie)
                        }

                        else -> {
                            fire(number, "start_work", 1, s.lea).ok()
                            fire(number, "finish", 2, s.lea).ok()
                            reopen(number, 3, cookie)
                        }
                    }.answer
                }
            assertThat(answered).`as`("$path").isEqualTo(answers)
        }
    }

    /** Eine Antwort darf auch über ein abgeschlossenes unsichtbares Ticket nichts verraten. */
    @Test
    fun `an invisible closed ticket answers like a missing one`() {
        val s = Setup()
        val hidden = s.hiddenTicket()
        fire(hidden, "start_work", 1, s.lea).ok()
        fire(hidden, "finish", 2, s.lea).ok()

        for (cookie in listOf(s.mia, loggedIn("vic"))) {
            for (request in listOf<(Long) -> MvcResult>(
                { get("$ITEMS/$it/workflow", cookie) },
                { fire(it, "finish", 3, cookie) },
                { reopen(it, 3, cookie) },
                { reopen(it, 3, cookie, """{"targetStatus":"done"}""") },
                { reopen(it, 1, cookie) },
            )) {
                val answer = request(hidden)
                assertThat(answer.answer).isEqualTo(404 to "workItem.notFound")
                assertThat(answer.visible("$ITEMS/$hidden")).isEqualTo(request(999).visible("$ITEMS/999"))
            }
        }
    }

    /** Konzept 5.2: Status, Version, Stufe, Projekt und Typ ändern sich nur auf ihren eigenen Wegen. */
    @Test
    fun `no body writes a protected field`() {
        val s = Setup()
        val number = s.ticket()
        val own = createWorkflow(PROJECT, s.lea, "own")
        val other = data.projectWithLevels("QQ")
        val values =
            mapOf(
                "status" to "\"done\"",
                "statusId" to "\"${DEFAULT_WORKFLOW.statuses.last().id}\"",
                "processInstanceId" to "\"${UUID.randomUUID()}\"",
                "definitionVersionId" to "\"${DEFAULT_WORKFLOW.definitionVersionId}\"",
                "securityLevelId" to "\"${s.project.securityLevelIds[1]}\"",
                "projectId" to "\"${other.id}\"",
                "typeId" to "\"${s.story}\"",
                "lastOpenStatusId" to "\"${DEFAULT_WORKFLOW.statuses.first().id}\"",
                "revision" to "7",
            )
        val snake = values.mapKeys { (name, _) -> name.replace(Regex("[A-Z]")) { "_" + it.value.lowercase() } }
        val model = simpleModel()
        val requests =
            listOf<Triple<HttpMethod, String, String>>(
                Triple(PATCH, "$ITEMS/$number", """"title":"neu""""),
                Triple(POST, "$ITEMS/$number/workflow/transitions", """"transition":"start_work""""),
                Triple(POST, "$ITEMS/$number/workflow/reopen", """"targetStatus":"open""""),
                Triple(POST, "$PROJECT/workflows", """"key":"new","name":"x","model":$model"""),
                Triple(PUT, "$PROJECT/workflows/$own", """"name":"x","model":$model"""),
                Triple(PUT, "$PROJECT/workflow-bindings/${s.epic}", """"definitionId":"$own""""),
            )
        val tables = arrayOf("work_item", "work_item_workflow", "workflow_definition", "workflow_status", "workflow_binding", "activity")
        val before = rowsOf(*tables)

        for ((method, path, body) in requests) {
            for ((name, value) in values + snake) {
                val answer = call(method, path, s.lea, """{$body,"$name":$value}""", ifMatch = REV1)
                assertThat(answer.answer).`as`("$method $path $name").isEqualTo(INVALID)
            }
        }
        // Auch nicht als freies Feld.
        val asField = """{"fields":{"${DEFAULT_WORKFLOW.statuses.last().id}":"done"}}"""
        assertThat(call(PATCH, "$ITEMS/$number", s.lea, asField, ifMatch = REV1).answer).isEqualTo(400 to "field.unknown")
        assertThat(rowsOf(*tables)).isEqualTo(before)
    }

    @Test
    fun `malformed input is 400, never 500`() {
        val s = Setup()
        val number = s.ticket()
        val nul = "a\\u0000b"
        val common = listOf("", "{", "[]", "null", "1")
        val transitions =
            common + "{}" + """{"transition":null}""" + """{"transition":1}""" + """{"transition":""}""" + """{"transition":"Start"}""" +
                """{"transition":"$nul"}""" + """{"transition":"${"a".repeat(41)}"}""" + """{"transition":"a","x":1}""" +
                """{"transition":"start_work","transition":"start_work"}"""
        val targets =
            common + """{"targetStatus":1}""" + """{"targetStatus":""}""" + """{"targetStatus":"Open"}""" + """{"targetStatus":"$nul"}""" +
                """{"x":1}""" + """{"targetStatus":"open","targetStatus":"open"}"""

        val answers =
            transitions.map { it to call(POST, "$ITEMS/$number/workflow/transitions", s.lea, it, ifMatch = REV1) } +
                targets.map { it to reopen(number, 1, s.lea, it) }

        answers.forEach { (body, answer) -> assertThat(answer.answer).`as`(body).isEqualTo(INVALID) }
        assertThat(get("$ITEMS/$number/workflow", s.lea).etag).isEqualTo(REV1)
    }
}
