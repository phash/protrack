package org.protrack.workflow.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.identity.http.xsrf
import org.protrack.testsupport.TestData.Companion.DEFAULT_WORKFLOW
import org.protrack.workflow.WorkflowTemplates
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.DELETE
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Definitionen, Vorlagen und Bindungen über HTTP (Spec S1-3 6.6, 7.4); das Ticket prüft [TicketWorkflowApiIT]. */
class WorkflowApiIT : WorkflowApiTestBase() {
    @Autowired lateinit var transactions: PlatformTransactionManager

    /** Anfrage unter `/api/v1/admin` oder `/api/v1/projects/{key}`; `{n}` im Körper steht für eine laufende Nummer. */
    private data class Probe(
        val method: HttpMethod,
        val pattern: String,
        val body: String? = null,
        val ifMatch: String? = null,
        val success: Int = 200,
        val onlyInProject: Boolean = false,
    )

    private val paths =
        listOf(
            Probe(GET, "/workflows"),
            Probe(POST, "/workflows", draft("new-{n}"), success = 201),
            Probe(GET, "/workflows/{id}"),
            Probe(PUT, "/workflows/{id}", """{"name":"Neu","model":${simpleModel()}}""", REV1),
            Probe(DELETE, "/workflows/{id}", success = 204),
            Probe(GET, "/workflow-templates"),
            Probe(GET, "/workflow-bindings"),
            Probe(PUT, "/workflow-bindings/{typeId}", """{"definitionId":"{id}"}""", success = 204),
            Probe(DELETE, "/workflow-bindings/{typeId}", success = 204),
            Probe(GET, "/workflow-statuses"),
            Probe(GET, "/workflow-roles", onlyInProject = true),
        )
    private var count = 0

    private fun send(
        base: String,
        probe: Probe,
        cookie: Cookie,
        id: String,
        typeId: UUID,
    ): MvcResult {
        fun filled(text: String) = text.replace("{id}", id).replace("{typeId}", "$typeId").replace("{n}", "${count++}")
        return call(probe.method, base + filled(probe.pattern), cookie, probe.body?.let(::filled), ifMatch = probe.ifMatch)
    }

    private fun stored() = rowsOf("workflow_definition", "workflow_definition_version", "workflow_status", "workflow_binding")

    private fun JsonNode.entry(key: String): JsonNode = values().single { it["key"].stringValue() == key }

    private fun JsonNode.texts(field: String) = values().map { it[field].stringValue() }

    @Test
    fun `an administrator creates, reads, saves, binds and deletes a global workflow`() {
        val s = Setup()
        val root = loggedIn("root")

        val created = call(POST, "$ADMIN/workflows", root, draft("global", name = " Global ")).ok(201)
        val id = created.field("id")
        assertThat(created.json).isEqualTo(
            """{"id":"$id","key":"global","name":"Global","projectId":null,"isFixed":false,"version":1,"revision":1,"inUse":false,""" +
                """"model":${simpleModel()}}""",
        )
        assertThat(created.etag).isEqualTo(REV1)
        val read = get("$ADMIN/workflows/$id", root).ok()
        assertThat(read.json to read.etag).isEqualTo(created.json to REV1)
        // `inUse` ändert sich ohne neue Revision: Kein Zwischenspeicher darf mit dem `ETag` nachfragen.
        assertThat(read.response.getHeader("Cache-Control")).contains("no-store")

        // Was die Antwort als Modell nennt, lässt sich unverändert zurückschicken; dann entsteht keine Version.
        val same = call(PUT, "$ADMIN/workflows/$id", root, """{"name":"Global","model":${read.tree["model"]}}""", ifMatch = REV1).ok()
        assertThat(same.json to same.etag).isEqualTo(created.json to REV1)
        val body = """{"key":"global","name":"Global","model":${simpleModel("hasRole('lead')")}}"""
        val saved = call(PUT, "$ADMIN/workflows/$id", root, body, ifMatch = REV1).ok()
        assertThat(saved.etag to saved.tree["version"].intValue()).isEqualTo("\"2\"" to 2)
        assertThat(saved.tree["model"]["transitions"][0]["condition"].stringValue()).isEqualTo("hasRole('lead')")
        assertThat(get("$ADMIN/workflows", root).ok().tree.texts("key")).containsExactly("global", "simple")

        bindWorkflow(ADMIN, root, s.epic, id)
        val bindings = get("$ADMIN/workflow-bindings", root).ok().tree
        assertThat(bindings.values().first { it["typeId"].stringValue() == "${s.epic}" }).isEqualTo(
            mapper.readTree("""{"typeId":"${s.epic}","definitionId":"$id","source":"global","otherTickets":null}"""),
        )
        assertThat(bindings.texts("source")).containsExactlyInAnyOrder("global", "default", "default")
        assertThat(get("$ADMIN/workflows/$id", root).tree["inUse"].booleanValue()).isTrue()
        assertThat(call(DELETE, "$ADMIN/workflows/$id", root).answer).isEqualTo(409 to "workflow.inUse")
        call(DELETE, "$ADMIN/workflow-bindings/${s.epic}", root).ok(204)
        assertThat(call(DELETE, "$ADMIN/workflow-bindings/${s.epic}", root).answer).isEqualTo(404 to "workflow.notFound")
        call(DELETE, "$ADMIN/workflows/$id", root).ok(204)
        assertThat(get("$ADMIN/workflows/$id", root).answer).isEqualTo(404 to "workflow.notFound")
        assertThat(call(DELETE, "$ADMIN/workflows/${DEFAULT_WORKFLOW.definitionId}", root).answer).isEqualTo(409 to "workflow.fixed")
    }

    @Test
    fun `templates can be created as they are`() {
        val s = Setup()
        for ((base, cookie) in listOf(ADMIN to loggedIn("root"), PROJECT to s.mia)) {
            val templates = get("$base/workflow-templates", cookie).ok().tree
            assertThat(templates.texts("key")).containsExactly("simple", "software", "bug", "approval")
            assertThat(templates.texts("name")).isEqualTo(WorkflowTemplates.all.map { it.name })
        }
        get("$PROJECT/workflow-templates", s.lea).tree.values().forEach { template ->
            val key = template["key"].stringValue()
            val created = call(POST, "$PROJECT/workflows", s.lea, draft("own-$key", "${template["model"]}")).ok(201)
            assertThat(created.tree["model"]).isEqualTo(template["model"])
        }
    }

    @Test
    fun `statuses name every status of the usable workflows, also earlier ones`() {
        val s = Setup()
        val id = createWorkflow(PROJECT, s.lea, "own")
        val shorter = modelJson(listOf(statusJson("open"), statusJson("done", "done")), listOf(stepJson("finish", "open", "done")))
        call(PUT, "$PROJECT/workflows/$id", s.lea, """{"name":"Eigener","model":$shorter}""", ifMatch = REV1).ok()

        val statuses = get("$PROJECT/workflow-statuses", s.mia).ok().tree
        val own = statuses.values().filter { it["definitionId"].stringValue() == id }

        assertThat(own.associate { it["key"].stringValue() to it["current"].booleanValue() })
            .isEqualTo(mapOf("open" to true, "doing" to false, "done" to true))
        val doing = own.single { it["key"].stringValue() == "doing" }
        assertThat(doing).isEqualTo(
            mapper.readTree(
                """{"id":"${doing["id"].stringValue()}","definitionId":"$id","key":"doing","name":"Name doing","category":"in_progress",
                "isEnd":false,"current":false}""",
            ),
        )
        assertThat(statuses.size()).isEqualTo(6)
    }

    private fun JsonNode.keysAndCurrent(definitionId: String) =
        values()
            .filter { it["definitionId"].stringValue() == definitionId }
            .map { it["key"].stringValue() to it["current"].booleanValue() }

    /** Schon genannte Schlüssel früherer Status braucht der Editor: Wer einen neu vergibt, benennt den alten Status um. */
    @Test
    fun `statuses stand in the order of the newest version, earlier ones follow by key`() {
        val s = Setup()
        val root = loggedIn("root")
        val first = listOf("open", "zeta", "beta", "alpha").map { statusJson(it) } + statusJson("done", "done")
        val steps = listOf("open", "zeta", "beta", "alpha", "done").zipWithNext { a, b -> stepJson("to_$b", a, b) }
        val second = listOf(statusJson("done", "done"), statusJson("mid"), statusJson("open"))
        val newer = modelJson(second, listOf(stepJson("a", "open", "mid"), stepJson("b", "mid", "done")))
        val expected = listOf("done" to true, "mid" to true, "open" to true, "alpha" to false, "beta" to false, "zeta" to false)

        val ids =
            listOf(Triple(ADMIN, root, "global"), Triple(PROJECT, s.lea, "own")).map { (base, cookie, key) ->
                val id = createWorkflow(base, cookie, key, modelJson(first, steps))
                call(PUT, "$base/workflows/$id", cookie, """{"name":"x","model":$newer}""", ifMatch = REV1).ok()
                id
            }

        val inProject = get("$PROJECT/workflow-statuses", s.mia).ok().tree
        ids.forEach { assertThat(inProject.keysAndCurrent(it)).isEqualTo(expected) }
        // Global dieselbe Form und Reihenfolge, aber nichts aus Projekten.
        val global = get("$ADMIN/workflow-statuses", root).ok().tree
        assertThat(global.values().toList()).isEqualTo(inProject.values().filter { it["definitionId"].stringValue() != ids[1] })
        assertThat(global.keysAndCurrent(ids[0])).isEqualTo(expected)
        assertThat(global.keysAndCurrent("${DEFAULT_WORKFLOW.definitionId}").map { it.first })
            .containsExactly("open", "in_progress", "done")
    }

    /** Wer die Nutzung nicht sehen darf, dessen Anfrage zählt auch keine Tickets: Sie wartet nicht einmal auf die gesperrte Tabelle. */
    @Test
    fun `usage is not even read for a viewer`() {
        val s = Setup()
        val own = createWorkflow(PROJECT, s.lea, "own")
        val reads = listOf("/workflows", "/workflows/$own", "/workflow-bindings")
        Executors.newSingleThreadExecutor().use { pool ->
            TransactionTemplate(transactions).executeWithoutResult {
                jdbc.sql("SET LOCAL idle_in_transaction_session_timeout = '60s'").update()
                jdbc.sql("LOCK TABLE work_item_workflow IN ACCESS EXCLUSIVE MODE").update()
                for (path in reads) {
                    val answer = pool.submit(Callable { get(PROJECT + path, s.mia).answer })
                    assertThat(answer).`as`(path).succeedsWithin(Duration.ofSeconds(10)).isEqualTo(200 to null)
                }
            }
        }
    }

    /** Bedingungen gelten gegen alle globalen Rollen; `GET …/roles` nennt nur die mit Rechten im Schema des Projekts. */
    @Test
    fun `workflow roles are those a condition may name`() {
        val s = Setup()
        for ((key, name) in listOf("z-first" to "Ärztin", "a-last" to "zuletzt")) {
            jdbc.sql("UPDATE role SET name = ? WHERE id = ?").params(name, data.role(key)).update()
        }

        val roles = get("$PROJECT/workflow-roles", s.mia).ok()

        assertThat(roles.json).isEqualTo(
            """[{"key":"z-first","name":"Ärztin"},{"key":"lead","name":"lead"},{"key":"member","name":"member"},""" +
                """{"key":"viewer","name":"viewer"},{"key":"a-last","name":"zuletzt"}]""",
        )
        roles.tree.texts("key").forEach { createWorkflow(PROJECT, s.lea, "with-$it", simpleModel("hasRole('$it')")) }
        assertThat(get("$PROJECT/roles", s.mia).ok().tree.texts("key")).containsExactly("lead", "member", "viewer")
    }

    /** Wer deployen, aber nicht verwalten darf, braucht für den Reiter „Workflows“ jeden dieser Pfade. */
    @Test
    fun `every read of the workflow tab works with view and deploy_workflow alone`() {
        val s = Setup()
        jdbc.sql("DELETE FROM permission_scheme_grant WHERE action NOT IN ('view', 'deploy_workflow')").update()
        val own = createWorkflow(PROJECT, s.lea, "own")
        val project = get(PROJECT, s.lea).ok().tree
        assertThat(listOf("canAdminister", "canDeployWorkflows").map { project[it].booleanValue() }).containsExactly(false, true)
        val reads = paths.filter { it.method == GET }.map { it.pattern.replace("{id}", own) } + "/work-item-types" + "/fields" + "/roles"
        for (path in reads) assertThat(get(PROJECT + path, s.lea).answer).`as`(path).isEqualTo(200 to null)
    }

    /** Spec 6.6. Kommt ein Pfad dazu, muss er in die Tabelle. */
    @Test
    fun `rights per path and role`() {
        val s = Setup()
        val root = loggedIn("root")

        val ticket = "/api/v1/projects/{key}/work-items/{number}/workflow"
        // Die Rechte an den Ticketpfaden prüfen WorkItemApiIT und TicketWorkflowApiIT.
        val ofTickets = setOf(GET to ticket, POST to "$ticket/transitions", POST to "$ticket/reopen")
        val inProject = paths.map { it.method to "/api/v1/projects/{key}${it.pattern}" }
        val inAdmin = paths.filterNot { it.onlyInProject }.map { it.method to ADMIN + it.pattern }
        assertThat(workflowPaths()).isEqualTo((inProject + inAdmin + ofTickets).toSet())
        val cookies = mapOf("lea" to s.lea, "mia" to s.mia, "root" to root) + listOf("vic", "otto").associateWith(::loggedIn)

        fun answers(
            base: String,
            probe: Probe,
        ) = cookies.mapValues { (_, cookie) ->
            val owner = if (base == PROJECT) s.lea else root
            val free = createWorkflow(base, owner, "free-${count++}")
            bindWorkflow(base, owner, s.epic, createWorkflow(base, owner, "bound-${count++}"))
            send(base, probe, cookie, free, s.epic).answer
        }
        for (probe in paths) {
            val done = probe.success to null
            val reader = if (probe.method == GET) done else FORBIDDEN
            val missing = 404 to "project.notFound"
            assertThat(answers(PROJECT, probe))
                .`as`("Projekt $probe")
                .isEqualTo(mapOf("lea" to done, "mia" to reader, "vic" to reader, "otto" to missing, "root" to missing))
            if (probe.onlyInProject) continue
            assertThat(answers(ADMIN, probe))
                .`as`("global $probe")
                .isEqualTo(cookies.keys.associateWith { if (it == "root") done else FORBIDDEN })
        }

        // „Verwalten“ reicht nicht, und das Admin-Kennzeichen fügt dem Recht „ansehen“ nichts hinzu.
        jdbc.sql("DELETE FROM permission_scheme_grant WHERE action = 'deploy_workflow'").update()
        jdbc.sql("UPDATE app_user SET is_admin = true WHERE login = 'mia'").update()
        val global = "${DEFAULT_WORKFLOW.definitionId}"
        for (probe in paths.filter { it.method != GET }) {
            listOf(s.lea, s.mia).forEach { assertThat(send(PROJECT, probe, it, global, s.epic).answer).`as`("$probe").isEqualTo(FORBIDDEN) }
        }
    }

    @Test
    fun `an invisible project answers like an unknown key, whatever the request`() {
        val s = Setup()
        val own = createWorkflow(PROJECT, s.lea, "own")
        bindWorkflow(PROJECT, s.lea, s.epic, own)
        val unknown = "/api/v1/projects/XX"
        val before = rowsOf("workflow_definition", "workflow_binding")

        for (cookie in listOf("otto", "root").map(::loggedIn)) {
            for (probe in paths) {
                val variants =
                    listOf(
                        probe,
                        probe.copy(ifMatch = null),
                        probe.copy(ifMatch = "x"),
                        probe.copy(ifMatch = "\"7\""),
                        probe.copy(body = "{"),
                        probe.copy(body = "{}"),
                    )
                for (variant in variants.distinct()) {
                    val invisible = send(PROJECT, variant, cookie, own, s.epic)
                    val missing = send(unknown, variant, cookie, own, s.epic)
                    assertThat(invisible.visible(PROJECT)).`as`("$variant").isEqualTo(missing.visible(unknown))
                }
                assertThat(send(PROJECT, probe, cookie, own, s.epic).answer).`as`("$probe").isEqualTo(404 to "project.notFound")
            }
        }
        assertThat(rowsOf("workflow_definition", "workflow_binding")).isEqualTo(before)
    }

    @Test
    fun `a workflow or type of another project answers like a missing one`() {
        val s = Setup()
        val other = data.projectWithLevels("QQ")
        val foreign = data.workflowDefinition("foreign", other.id)
        val version = "INSERT INTO workflow_definition_version (id, definition_id, version, bpmn_xml, needs_engine)"
        jdbc.sql("$version VALUES (gen_random_uuid(), ?, 1, '', false)").param(foreign).update()
        val missing = UUID.randomUUID()

        for (probe in paths.filter { "{id}" in it.pattern + it.body }) {
            val hidden = send(PROJECT, probe, s.lea, "$foreign", s.epic)
            assertThat(hidden.answer).`as`("$probe").isEqualTo(404 to "workflow.notFound")
            assertThat(hidden.visible("$foreign")).isEqualTo(send(PROJECT, probe, s.lea, "$missing", s.epic).visible("$missing"))
        }
        assertThat(get("$PROJECT/workflows", s.lea).tree.texts("key")).containsExactly("simple")
        assertThat(get("$ADMIN/workflows/$foreign", loggedIn("root")).answer).isEqualTo(404 to "workflow.notFound")
        val bind = """{"definitionId":"$foreign"}"""
        assertThat(call(PUT, "$ADMIN/workflow-bindings/${s.epic}", loggedIn("root"), bind).answer).isEqualTo(409 to "workflow.scopeInvalid")

        val foreignType = data.type("foreign", projectId = other.id)
        val toDefault = """{"definitionId":"${DEFAULT_WORKFLOW.definitionId}"}"""
        for (typeId in listOf(foreignType, missing)) {
            assertThat(call(PUT, "$PROJECT/workflow-bindings/$typeId", s.lea, toDefault).answer).isEqualTo(404 to "type.notFound")
            assertThat(call(DELETE, "$PROJECT/workflow-bindings/$typeId", s.lea).answer).isEqualTo(404 to "type.notFound")
        }
    }

    /** Ein globaler Workflow ist im Projekt lesbar und bindbar, aber nicht änderbar. */
    @Test
    fun `global workflows are read-only in a project`() {
        val s = Setup()
        val global = createWorkflow(ADMIN, loggedIn("root"), "global")

        assertThat(get("$PROJECT/workflows/$global", s.lea).ok().tree["inUse"].isNull).isTrue()
        for (probe in paths.filter { it.pattern == "/workflows/{id}" && it.method != GET }) {
            assertThat(send(PROJECT, probe, s.lea, global, s.epic).answer).`as`("$probe").isEqualTo(404 to "workflow.notFound")
        }
        bindWorkflow(PROJECT, s.lea, s.epic, global)
        assertThat(get("$PROJECT/workflow-bindings", s.lea).tree.values().first { it["typeId"].stringValue() == "${s.epic}" }).isEqualTo(
            mapper.readTree("""{"typeId":"${s.epic}","definitionId":"$global","source":"project","otherTickets":0}"""),
        )
        assertThat(call(POST, "$PROJECT/workflows", s.lea, draft("global")).answer).isEqualTo(409 to "workflow.keyTaken")
    }

    @Test
    fun `a viewer cannot tell whether an invisible ticket uses a workflow`() {
        val s = Setup()
        val own = createWorkflow(PROJECT, s.lea, "own")
        val next = createWorkflow(PROJECT, s.lea, "next")
        val hidden = s.hiddenTicket()
        val vic = loggedIn("vic")

        fun seen() =
            listOf(s.mia, vic)
                .flatMap { cookie -> paths.map { send(PROJECT, it, cookie, own, s.epic) } + get("$ITEMS/$hidden/workflow", cookie) }
                .map { it.visible(PROJECT) }
        val before = seen()

        // Der Umweg über own, damit ein Ticket own nutzt und die Bindung danach wieder dieselbe ist.
        bindWorkflow(PROJECT, s.lea, s.epic, own)
        val second = s.hiddenTicket()
        call(DELETE, "$PROJECT/workflow-bindings/${s.epic}", s.lea).ok(204)

        assertThat(seen()).isEqualTo(before)

        fun usage(
            path: String,
            id: String,
        ) = get(path, s.lea).tree.let { list -> list.values().first { it.toString().contains(id) } }
        assertThat(usage("$PROJECT/workflows", own)["inUse"].booleanValue()).isTrue()
        assertThat(usage("$PROJECT/workflows", next)["inUse"].booleanValue()).isFalse()
        assertThat(usage("$PROJECT/workflows", "\"simple\"")["inUse"].isNull).isTrue()
        assertThat(get("$PROJECT/workflows/$own", s.lea).tree["inUse"].booleanValue()).isTrue()
        assertThat(usage("$PROJECT/workflow-bindings", "\"${s.epic}\"")["otherTickets"].longValue()).isEqualTo(1)
        assertThat(get("$PROJECT/workflow-bindings", s.mia).tree.values().map { it["otherTickets"].isNull }).containsOnly(true)
        assertThat(get("$ITEMS/$second/workflow", s.lea).tree["definitionId"].stringValue()).isEqualTo(own)
    }

    @Test
    fun `saving needs the current revision in If-Match`() {
        val s = Setup()
        for ((base, cookie) in listOf(PROJECT to s.lea, ADMIN to loggedIn("root"))) {
            val id = createWorkflow(base, cookie, if (base == ADMIN) "global" else "own")
            val probe = paths.single { it.method == PUT && it.ifMatch != null }

            fun answer(ifMatch: String?) = send(base, probe.copy(ifMatch = ifMatch), cookie, id, s.epic).answer
            assertThat(answer(null)).isEqualTo(428 to "request.ifMatchMissing")
            listOf("", "1", "*", "W/\"1\"", "\"x\"", "\"01\"").forEach { assertThat(answer(it)).`as`(it).isEqualTo(INVALID) }
            assertThat(answer("\"2\"")).isEqualTo(412 to "workflow.revisionConflict")
            assertThat(get("$base/workflows/$id", cookie).etag).isEqualTo(REV1)
        }
    }

    // Prüfregeln

    private fun refused(model: String): JsonNode {
        val answer = call(POST, "$PROJECT/workflows", loggedIn("lea"), draft("broken", model))
        assertThat(answer.answer).`as`(answer.json).isEqualTo(400 to "workflow.modelInvalid")
        assertThat(answer.response.contentType).isEqualTo("application/problem+json")
        return answer.tree
    }

    private fun violation(
        rule: String,
        status: String? = null,
        transition: String? = null,
    ) = Triple(rule, status, transition)

    private fun JsonNode.violations() =
        this["violations"].values().map { v ->
            fun text(name: String) = v[name].takeUnless { it.isNull }?.stringValue()
            assertThat(v.propertyNames()).containsExactlyInAnyOrder("rule", "status", "transition")
            violation(text("rule")!!, text("status"), text("transition"))
        }

    @Test
    fun `a refused model names every rule and condition with the entry it concerns`() {
        Setup()
        val model =
            modelJson(
                listOf(statusJson("open"), statusJson("lost", "in_progress"), statusJson("done", "done")),
                listOf(
                    stepJson("finish", "open", "done", "field.none == null"),
                    stepJson("loop", "open", "open"),
                    stepJson("nowhere", "open", "gone", "hasRole('nobody')"),
                ),
            )
        val problem = refused(model)

        assertThat(problem["violations"]).isEqualTo(
            mapper.readTree(
                """
                [{"rule":"transition_to_same_status","status":null,"transition":"loop"},
                 {"rule":"transition_status_unknown","status":null,"transition":"nowhere"},
                 {"rule":"status_unreachable","status":"lost","transition":null},
                 {"rule":"end_unreachable","status":"lost","transition":null}]
                """.trimIndent(),
            ),
        )
        assertThat(problem["conditions"]).isEqualTo(
            mapper.readTree("""[{"transition":"finish","problem":"field_unknown"},{"transition":"nowhere","problem":"role_unknown"}]"""),
        )
        assertThat(rowsOf("workflow_definition").single()).hasSize(1)
    }

    @Test
    fun `every rule names a status, a transition or neither`() {
        Setup()
        val open = statusJson("open")
        val done = statusJson("done", "done")
        val finish = stepJson("finish", "open", "done")
        val control = "a\\u0001b"
        val cases =
            mapOf(
                modelJson(listOf(open), emptyList()) to listOf(violation("too_few_statuses"), violation("no_end_status")),
                modelJson(listOf(open, open, done), listOf(finish)) to listOf(violation("status_key_duplicate", "open")),
                modelJson(listOf(open, done), listOf(finish, finish)) to
                    listOf(violation("transition_key_duplicate", transition = "finish")),
                modelJson(listOf(statusJson("open", name = " "), done), listOf(finish)) to listOf(violation("status_name_invalid", "open")),
                modelJson(listOf(statusJson("open", name = control), done), listOf(finish)) to
                    listOf(violation("status_name_characters", "open")),
                modelJson(listOf(open, done), listOf(stepJson("finish", "open", "done", name = ""))) to
                    listOf(violation("transition_name_invalid", transition = "finish")),
                modelJson(listOf(open, done), listOf(stepJson("finish", "open", "done", name = control))) to
                    listOf(violation("transition_name_characters", transition = "finish")),
                modelJson(listOf(open, done), listOf(finish), initial = "gone") to listOf(violation("initial_status_unknown", "gone")),
                modelJson(listOf(open, done), listOf(finish), initial = "done") to
                    listOf(violation("initial_status_is_end", "done"), violation("status_unreachable", "open")),
                modelJson(listOf(open, statusJson("done", "open", isEnd = true)), listOf(finish)) to
                    listOf(violation("end_status_not_done", "done")),
                modelJson(listOf(statusJson("open", "done", isEnd = false), done), listOf(finish)) to
                    listOf(violation("open_status_done", "open")),
                modelJson(listOf(open, done), listOf(finish, stepJson("back", "done", "open"))) to
                    listOf(violation("transition_from_end_status", transition = "back")),
            )
        for ((model, expected) in cases) {
            val problem = refused(model)
            assertThat(problem.violations()).`as`(model).containsExactlyInAnyOrderElementsOf(expected)
            assertThat(problem["conditions"].size()).isZero()
        }
    }

    @Test
    fun `sizes at the limit are accepted, beyond it refused with 400`() {
        val s = Setup()

        fun chain(
            statuses: Int,
            transitions: Int = statuses - 1,
            name: String = "x",
            condition: String? = null,
        ): String {
            val keys = List(statuses - 1) { if (it == 0) "open" else "s$it" } + "done"
            val steps =
                List(transitions) { i ->
                    val from = i % (statuses - 1)
                    stepJson("t$i", keys[from], keys[from + 1], condition, name)
                }
            return modelJson(keys.map { statusJson(it, if (it == "done") "done" else "open", name = name) }, steps)
        }

        fun condition(length: Int) = "field.priority == 1".let { it + " ".repeat(length - it.length) }
        val largest = chain(50, 200, "ä".repeat(100), condition(500))
        val id = createWorkflow(PROJECT, s.lea, "largest", largest)
        assertThat(get("$PROJECT/workflows/$id", s.lea).tree["model"]).isEqualTo(mapper.readTree(largest))

        assertThat(refused(chain(51)).violations()).containsExactly(violation("too_many_statuses"))
        assertThat(refused(chain(50, 201)).violations()).containsExactly(violation("too_many_transitions"))
        assertThat(refused(chain(2, name = "x".repeat(101))).violations().map { it.first })
            .containsExactly("status_name_invalid", "status_name_invalid", "transition_name_invalid")
        val tooLong = refused(chain(2, condition = condition(501)))
        assertThat(tooLong["conditions"]).isEqualTo(mapper.readTree("""[{"transition":"t0","problem":"not_allowed"}]"""))
        // Weit darüber, auch mehr, als eine Zeile der Datenbank fasste.
        refused(chain(3_000))
        refused(chain(2, 10_000))
        refused(chain(2, name = "x".repeat(1_000_000)))
        refused(chain(2, condition = condition(1_000_000)))
        val longName = call(POST, "$PROJECT/workflows", s.lea, draft("long", name = "x".repeat(101)))
        assertThat(longName.answer).isEqualTo(400 to "workflow.nameInvalid")
    }

    @Test
    fun `an end status keeps being one`() {
        val s = Setup()
        val id = createWorkflow(PROJECT, s.lea, "own")
        val swapped =
            modelJson(
                listOf(statusJson("open"), statusJson("doing", "done"), statusJson("done", "in_progress", isEnd = false)),
                listOf(stepJson("start", "open", "done"), stepJson("finish", "done", "doing")),
            )
        val answer = call(PUT, "$PROJECT/workflows/$id", s.lea, """{"name":"x","model":$swapped}""", ifMatch = REV1)
        assertThat(answer.answer).isEqualTo(409 to "workflow.endStatusChanged")
        // Verstöße nennt nur `workflow.modelInvalid`.
        assertThat(answer.tree.has("violations") || answer.tree.has("conditions")).isFalse()
    }

    /** Nur Messdaten haben leeres BPMN. */
    @Test
    fun `a workflow without a readable version is listed without a model and cannot be bound`() {
        val s = Setup()
        data.workflowStatus("broken")
        val broken = get("$PROJECT/workflows", s.lea).ok().tree.entry("broken")

        assertThat(broken["model"].isNull).isTrue()
        val answer =
            call(PUT, "$PROJECT/workflow-bindings/${s.epic}", s.lea, """{"definitionId":"${broken["id"].stringValue()}"}""")
        assertThat(answer.answer).isEqualTo(400 to "workflow.modelInvalid")
        assertThat(listOf("violations", "conditions").map { answer.tree[it].size() }).containsExactly(0, 0)
    }

    // Eingaben

    @Test
    fun `malformed input is 400, never 500`() {
        val s = Setup()
        val own = createWorkflow(PROJECT, s.lea, "own")
        val nul = "a\\u0000b"
        val done = statusJson("done", "done")

        fun model(
            status: String = statusJson("open"),
            step: String = stepJson("finish", "open", "done"),
            initial: String = "open",
        ) = modelJson(listOf(status, done), listOf(step), initial)
        val models =
            listOf(
                "null",
                "[]",
                "{}",
                """{"initial":"open","statuses":[]}""",
                """{"initial":"open","transitions":[]}""",
                """{"statuses":[],"transitions":[]}""",
                """{"initial":"open","statuses":null,"transitions":[]}""",
                """{"initial":"open","statuses":[null],"transitions":[]}""",
                """{"initial":"open","statuses":["open"],"transitions":[]}""",
                """{"initial":"open","initial":"open","statuses":[],"transitions":[]}""",
                """{"initial":"open","statuses":[],"transitions":[],"version":1}""",
                model(initial = "Open"),
                model(initial = ""),
                model(initial = nul),
                model(status = statusJson("Open")),
                model(status = statusJson("a".repeat(41))),
                model(status = statusJson("open", "OPEN")),
                model(status = statusJson("open", "closed")),
                model(status = statusJson("open", name = nul)),
                model(status = statusJson("open", name = "a\\ud800")),
                model(status = statusJson("open").replace("false", "\"false\"")),
                model(status = statusJson("open").replace("false", "null")),
                model(status = statusJson("open").replace("}", ""","id":"${UUID.randomUUID()}"}""")),
                model(status = """{"key":"open","name":"x","isEnd":false}"""),
                model(status = """{"key":"open","name":"x","category":"open"}"""),
                model(step = stepJson("1", "open", "done")),
                model(step = stepJson("finish", "o-pen", "done")),
                model(step = stepJson("finish", "open", "")),
                model(step = stepJson("finish", "open", "done", nul)),
                model(step = stepJson("finish", "open", "done").replace(""","condition":null""", "")),
                model(step = stepJson("finish", "open", "done").replace("null", "true")),
                model(step = stepJson("finish", "open", "done").replace("null", """null,"timerAfter":"PT1H"""")),
            )
        val bodies = listOf("", "{", "[]", "null", "{}", "1")
        val creates =
            bodies + models.map { """{"key":"new","name":"x","model":$it}""" } +
                """{"name":"x","model":${model()}}""" +
                """{"key":null,"name":"x","model":${model()}}""" +
                """{"key":"new","model":${model()}}""" +
                """{"key":"new","name":"$nul","model":${model()}}""" +
                """{"key":"new","name":"x"}""" +
                """{"key":"new","name":"x","name":"y","model":${model()}}""" +
                """{"key":"new","name":"x","model":${model()},"projectId":"${s.project.id}"}"""
        val saves =
            bodies + models.map { """{"name":"x","model":$it}""" } +
                """{"name":"x"}""" +
                """{"name":"x","model":${model()},"revision":1}""" +
                """{"name":"x","model":${model()},"isFixed":true}"""
        val bindings =
            bodies + """{"definitionId":null}""" + """{"definitionId":"x"}""" + """{"definitionId":"1-1-1-1-1"}""" +
                """{"definitionId":"$own","x":1}""" + """{"definitionId":"$own","definitionId":"$own"}"""
        val before = stored()
        val requests =
            creates.map { call(POST, "$PROJECT/workflows", s.lea, it) } +
                saves.map { call(PUT, "$PROJECT/workflows/$own", s.lea, it, ifMatch = REV1) } +
                bindings.map { call(PUT, "$PROJECT/workflow-bindings/${s.epic}", s.lea, it) } +
                listOf("x", "1-1-1-1-1").flatMap {
                    listOf(
                        get("$PROJECT/workflows/$it", s.lea),
                        call(DELETE, "$PROJECT/workflows/$it", s.lea),
                        call(DELETE, "$PROJECT/workflow-bindings/$it", s.lea),
                    )
                }

        requests.forEach {
            assertThat(it.answer).`as`("${it.request.method} ${it.request.requestURI} ${it.request.contentAsString}").isEqualTo(INVALID)
        }
        for (key in listOf("No", "", "a", "a_b")) {
            assertThat(call(POST, "$PROJECT/workflows", s.lea, draft(key)).answer).`as`(key).isEqualTo(400 to "workflow.keyInvalid")
        }
        val renamed = call(PUT, "$PROJECT/workflows/$own", s.lea, draft("other"), ifMatch = REV1)
        assertThat(renamed.answer).isEqualTo(400 to "workflow.keyInvalid")
        for (name in listOf(" ", "a\\u0001")) {
            assertThat(call(POST, "$PROJECT/workflows", s.lea, draft("new", name = name)).answer).isEqualTo(400 to "workflow.nameInvalid")
        }
        assertThat(stored()).isEqualTo(before)
    }

    @Test
    fun `without a CSRF token or with an unacceptable Accept nothing is written`() {
        val s = Setup()
        for ((base, cookie) in listOf(PROJECT to s.lea, ADMIN to loggedIn("root"))) {
            val name = if (base == ADMIN) "global" else "own"
            val free = createWorkflow(base, cookie, "$name-free")
            bindWorkflow(base, cookie, s.epic, createWorkflow(base, cookie, "$name-bound"))
            val before = stored()
            for (probe in paths.filter { it.method != GET }) {
                val path = base + probe.pattern.replace("{id}", free).replace("{typeId}", "${s.epic}")
                val body = probe.body?.replace("{id}", free)?.replace("{n}", "x")
                assertThat(call(probe.method, path, cookie, body, csrf = false, ifMatch = probe.ifMatch).status).isEqualTo(403)
                val builder = request(probe.method, path).cookie(cookie).with(mvc.xsrf()).accept(MediaType.TEXT_HTML)
                probe.ifMatch?.let { builder.header("If-Match", it) }
                body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
                assertThat(mvc.perform(builder).andReturn().answer).`as`("$probe").isEqualTo(406 to "request.invalid")
            }
            assertThat(stored()).isEqualTo(before)
        }
    }
}
