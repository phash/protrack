package org.protrack.web

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.project.AgentLimitMode
import org.protrack.project.PermissionAction
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.testsupport.whileOpen
import org.protrack.workflow.http.PROJECT
import org.protrack.workflow.http.REV1
import org.protrack.workflow.http.WorkflowApiTestBase
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.DELETE
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.PATCH
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.transaction.PlatformTransactionManager
import tools.jackson.databind.JsonNode
import java.util.UUID

/** Was ein Token an den fachlichen Endpunkten erfährt und bewirkt (Spec S1-7 4.3, 4.4); wer was darf, prüft [TokenAttackIT]. */
class TokenApiIT : WorkflowApiTestBase() {
    @Autowired lateinit var transactions: PlatformTransactionManager

    private lateinit var s: Setup
    private lateinit var miaToken: Pair<UUID, String>

    @BeforeEach
    fun world() {
        s = Setup()
        data.agentLimit(s.project.id)
        miaToken = data.usableToken(s.miaId)
        run("UPDATE app_user SET display_name = 'Mia Muster' WHERE id = '${s.miaId}'")
        run("UPDATE access_token SET name = 'Triage' WHERE id = '${miaToken.first}'")
    }

    private fun run(sql: String) = jdbc.sql(sql).update()

    private fun send(
        method: HttpMethod,
        path: String,
        token: Pair<UUID, String> = miaToken,
        body: String? = null,
        ifMatch: String? = null,
    ): MvcResult {
        val builder = request(method, path).header("Authorization", "Bearer ${token.second}")
        if (method == POST) builder.header("Idempotency-Key", "${UUID.randomUUID()}")
        ifMatch?.let { builder.header("If-Match", it) }
        body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
        return mvc.perform(builder).andReturn()
    }

    private val MvcResult.refusal: List<Any?>
        get() = tree.let { listOf(status, key, it["cause"]?.stringValue(), it["action"]?.stringValue()) }

    private fun refused(
        cause: String,
        action: String,
    ) = listOf(403, "token.forbidden", cause, action)

    private fun JsonNode.names() = propertyNames().toList()

    // me

    @Test
    fun `me names the token, its person and the effective actions`() {
        val token = data.usableToken(s.miaId, setOf(s.project.id), setOf(VIEW, EDIT))
        val me = send(GET, "/api/v1/me", token).ok().tree

        assertThat(me["user"]).isEqualTo(mapper.readTree("""{"id":"${s.miaId}","login":"mia","displayName":"Mia Muster"}"""))
        assertThat(me["actorKind"].stringValue()).isEqualTo("agent")
        assertThat(me["token"].names()).containsExactly("id", "name", "expiresAt", "allProjects", "actions")
        assertThat(me["token"]["id"].stringValue()).isEqualTo("${token.first}")
        assertThat(me["token"]["name"].stringValue()).isEqualTo("token")
        assertThat(me["token"]["allProjects"].booleanValue()).isFalse()
        assertThat(me["token"]["actions"]).isEqualTo(mapper.readTree("""["view","edit"]"""))
        assertThat(me["projects"])
            .isEqualTo(mapper.readTree("""[{"id":"${s.project.id}","key":"PT","name":"PT","actions":["view","edit"]}]"""))
    }

    @Test
    fun `me shows a person all projects with the own rights, not those of the admin flag`() {
        val lea = get("/api/v1/me", s.lea).ok().tree
        assertThat(lea.names()).containsExactly("user", "actorKind", "token", "projects")
        assertThat(lea["actorKind"].stringValue() to lea["token"].isNull).isEqualTo("human" to true)
        assertThat(lea["projects"].single()["actions"])
            .isEqualTo(mapper.readTree("""["view","create","edit","transition","deploy_workflow","administer"]"""))

        assertThat(get("/api/v1/me", loggedIn("root")).ok().tree["projects"].isEmpty).isTrue()
        val nobody = mvc.perform(request(GET, "/api/v1/me")).andReturn()
        assertThat(nobody.answer).isEqualTo(401 to "auth.required")
    }

    /** Auch bei Grenze „aus“ und Sperre; ein Projekt außerhalb des Zuschnitts und eines, das die Person nicht sieht, fehlen. */
    @Test
    fun `me shows what is switched off and hides what is out of scope or sight`() {
        val scheme = jdbc.sql("SELECT permission_scheme_id FROM project WHERE key = 'PT'").query(UUID::class.java).single()
        val role = jdbc.sql("SELECT id FROM role WHERE key = 'member'").query(UUID::class.java).single()
        val group = jdbc.sql("SELECT id FROM user_group WHERE key = 'mia-g'").query(UUID::class.java).single()
        val (off, blocked, other, unseen) =
            listOf("OFF", "BLOCKED", "OTHER", "UNSEEN").map { key ->
                data.project(key, scheme, s.security.id).id.also { if (key != "UNSEEN") data.member(it, role, group) }
            }
        data.agentLimit(off, AgentLimitMode.OFF)
        listOf(blocked, other, unseen).forEach { data.agentLimit(it) }
        val token = data.usableToken(s.miaId, setOf(s.project.id, off, blocked, unseen))
        run("INSERT INTO project_token_block (project_id, token_id) VALUES ('$blocked', '${token.first}')")

        val answer = send(GET, "/api/v1/me", token).ok()

        assertThat(answer.tree["projects"].values().associate { it["key"].stringValue() to it["actions"].size() })
            .isEqualTo(mapOf("BLOCKED" to 0, "OFF" to 0, "PT" to 4))
        assertThat(answer.json).doesNotContain("$other").doesNotContain("$unseen")
        assertThat(
            send(GET, "/api/v1/projects", token)
                .ok()
                .tree
                .values()
                .map { it["key"].stringValue() },
        ).containsExactly("PT")
        assertThat(send(GET, "/api/v1/projects/OTHER", token).refusal).isEqualTo(refused("token", "view"))
        assertThat(send(GET, "/api/v1/projects/OFF", token).refusal).isEqualTo(refused("project", "view"))
    }

    /** Anweisungen, die [block] über Spring absetzt. */
    private fun statements(block: () -> Unit): List<String> {
        val logger = LoggerFactory.getLogger(JdbcTemplate::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().also { it.start() }
        val before = logger.level
        logger.level = Level.DEBUG
        logger.addAppender(appender)
        try {
            block()
        } finally {
            logger.detachAppender(appender)
            logger.level = before
        }
        return appender.list.map { it.formattedMessage }.filter { "Executing prepared SQL" in it }
    }

    @Test
    fun `me needs the same number of statements for one project and for many`() {
        val one = statements { send(GET, "/api/v1/me").ok() }.size to statements { get("/api/v1/me", s.lea).ok() }.size
        val grants = jdbc.sql("SELECT permission_scheme_id FROM project WHERE key = 'PT'").query(UUID::class.java).single()
        repeat(5) { i ->
            val id = data.project("X$i", grants, s.security.id).id
            data.agentLimit(id)
            run(
                """
                INSERT INTO project_member (project_id, role_id, group_id)
                SELECT '$id', role_id, group_id FROM project_member WHERE project_id = '${s.project.id}'
                """.trimIndent(),
            )
        }
        val answers = mutableListOf<MvcResult>()
        val many = statements { answers += send(GET, "/api/v1/me") }.size to statements { answers += get("/api/v1/me", s.lea) }.size

        assertThat(answers.map { it.tree["projects"].size() }).containsExactly(6, 6)
        assertThat(one.first).isPositive()
        assertThat(many).isEqualTo(one)
    }

    // Antworten

    /** Eine Ursache wird nur gesucht, wenn ein Token scheitert, und dann mit eigenen Abfragen. */
    @Test
    fun `only a refused token costs the question why`() {
        fun asksWhy(block: () -> Unit) = statements(block).any { "is_admitted" in it }
        val number = s.ticket()
        val reader = data.usableToken(s.miaId, null, setOf(VIEW))
        val title = """{"title":"neu"}"""

        assertThat(asksWhy { send(PATCH, "$ITEMS/$number", body = title, ifMatch = REV1).ok() }).isFalse()
        assertThat(asksWhy { assertThat(send(PATCH, "$ITEMS/$number", reader, title, REV1).status).isEqualTo(403) }).isTrue()
        val vic = loggedIn("vic")
        val byPerson =
            asksWhy {
                val answer = call(PATCH, "$ITEMS/$number", vic, title, ifMatch = REV1)
                assertThat(answer.key).isEqualTo("auth.forbidden")
            }
        assertThat(byPerson).isFalse()
    }

    @Test
    fun `a project tells a token nothing about its administration`() {
        run("UPDATE app_user SET is_admin = true WHERE id = '${s.leaId}'")
        val token = data.usableToken(s.leaId)
        for (project in listOf(send(GET, PROJECT, token).ok().tree, send(GET, "/api/v1/projects", token).ok().tree.single())) {
            for (field in listOf("permissionSchemeId", "securitySchemeId")) {
                assertThat(project[field].isNull).describedAs(field).isTrue()
            }
            for (field in listOf("canAdminister", "canDeployWorkflows")) {
                assertThat(project[field].booleanValue()).describedAs(field).isFalse()
            }
        }
        assertThat(get(PROJECT, s.lea).ok().tree["permissionSchemeId"].isString).isTrue()
        s.ticket(s.epic)
        val types = send(GET, "$PROJECT/work-item-types", token).ok().tree
        assertThat(types.values().map { it["inUse"].isNull }).containsOnly(true)
    }

    /** Die Grenzen der Werte braucht er zum Schreiben; ob ein Feld benutzt ist, verriete Tickets, die er nicht sieht. */
    @Test
    fun `a token reads fields with their limits but never whether they are used`() {
        run("UPDATE app_user SET is_admin = true WHERE id = '${s.leaId}'")
        val own = data.field("own", "select", s.project.id)
        val option = data.option(own, "Rot", 0)
        val limited = data.field("limited", "text", s.project.id, """{"maxLength":7}""")
        listOf(own, limited).forEach { data.binding(s.epic, it, s.project.id) }
        val number = s.ticket(s.epic)
        run("UPDATE work_item SET custom = jsonb_build_object('$own', '$option') WHERE number = $number")

        /** Je Feld und Option, ob sie benutzt sind; null, wo die Antwort es verschweigt. */
        fun usage(fields: JsonNode) =
            fields
                .values()
                .flatMap { field -> listOf(field["inUse"]) + field["options"].values().map { it["inUse"] } }
                .map { if (it.isNull) null else it.booleanValue() }
        val person = get("$PROJECT/fields", s.lea).ok().tree
        assertThat(usage(person)).contains(true)
        val token = data.usableToken(s.leaId)
        val seen = send(GET, "$PROJECT/fields", token).ok().tree
        assertThat(seen.values().map { it["id"].stringValue() }).containsExactlyInAnyOrder("$own", "$limited")
        assertThat(usage(seen)).hasSize(3).containsOnlyNulls()
        assertThat(seen.values().single { it["id"].stringValue() == "$limited" }["validation"]["maxLength"].intValue()).isEqualTo(7)
        assertThat(send(GET, "$PROJECT/fields/$own", token).status).isEqualTo(403)
    }

    private class Attempt(
        val method: HttpMethod,
        val path: String,
        val body: String? = null,
        val ifMatch: String? = REV1,
    )

    /** Jeder offene Aufruf an einem Ticket, dazu falsche und fehlende Revision, falsche Körper. */
    private fun attempts(comment: String): List<Attempt> {
        val writes =
            listOf(
                Attempt(PATCH, "", """{"title":"neu"}"""),
                Attempt(PUT, "/parent", """{"parentNumber":null}"""),
                Attempt(POST, "/comments", """{"body":"Text"}"""),
                Attempt(PATCH, "/comments/$comment", """{"body":"neu"}"""),
                Attempt(DELETE, "/comments/$comment"),
                Attempt(POST, "/workflow/transitions", """{"transition":"start_work"}"""),
                Attempt(POST, "/workflow/reopen", "{}"),
            )
        val variants =
            writes.flatMap { w ->
                val revisions = listOf(REV1, "\"77\"", "x", null).map { Attempt(w.method, w.path, w.body, it) }
                val bodies = listOf("{", """{"nope":1}""", """{"title":""}""", """{"body":""}""").map { Attempt(w.method, w.path, it) }
                revisions + if (w.body == null) emptyList() else bodies
            }
        return listOf("", "/children", "/activity", "/comments", "/workflow").map { Attempt(GET, it) } + variants
    }

    private fun Attempt.at(
        base: String,
        token: Pair<UUID, String>,
    ) = send(method, base + path, token, body, ifMatch).visible(base)

    @Test
    fun `a hidden ticket answers like a missing one, whatever else is wrong with the request`() {
        val hidden = s.hiddenTicket()
        val comment = call(POST, "$ITEMS/$hidden/comments", s.lea, """{"body":"geheim"}""").ok(201).field("id")
        val tokens = mapOf("all" to miaToken, "view only" to data.usableToken(s.miaId, null, setOf(VIEW)))
        for ((name, token) in tokens) {
            for (attempt in attempts(comment)) {
                assertThat(attempt.at("$ITEMS/$hidden", token))
                    .describedAs("$name: ${attempt.method} ${attempt.path} ${attempt.body} ${attempt.ifMatch}")
                    .isEqualTo(attempt.at("$ITEMS/999", token))
            }
        }
        val parents = listOf(hidden, 999).map { send(POST, ITEMS, body = """{"typeId":"${s.story}","title":"x","parentNumber":$it}""") }
        assertThat(parents.map { it.answer }.toSet()).containsExactly(404 to "workItem.notFound")
    }

    @Test
    fun `an invisible project answers like an unknown one and one out of scope the same for every ticket`() {
        val number = s.ticket()
        val comment = call(POST, "$ITEMS/$number/comments", s.lea, """{"body":"x"}""").ok(201).field("id")
        val otto = jdbc.sql("SELECT id FROM app_user WHERE login = 'otto'").query(UUID::class.java).single()
        val outsider = data.usableToken(otto)
        val nowhere = data.usableToken(s.miaId, emptySet())
        for (attempt in attempts(comment)) {
            val name = "${attempt.method} ${attempt.path} ${attempt.body} ${attempt.ifMatch}"
            assertThat(attempt.at("$ITEMS/$number", outsider))
                .describedAs(name)
                .isEqualTo(attempt.at("/api/v1/projects/NOPE/work-items/$number", outsider))
            assertThat(attempt.at("$ITEMS/$number", nowhere)).describedAs(name).isEqualTo(attempt.at("$ITEMS/999", nowhere))
        }
        assertThat(send(GET, "$ITEMS/$number", nowhere).refusal).isEqualTo(refused("token", "view"))
    }

    // Kommentare und Namen

    @Test
    fun `an agent changes only comments of its own token and stays the author when its person edits`() {
        val number = s.ticket()
        val path = "$ITEMS/$number/comments"
        val sibling = data.usableToken(s.miaId)
        val own = send(POST, path, body = """{"body":"vom Agenten"}""").ok(201).field("id")
        val human = call(POST, path, s.mia, """{"body":"von Mia"}""").ok(201).field("id")

        val byPerson = call(PATCH, "$path/$own", s.mia, """{"body":"von Mia bearbeitet"}""", ifMatch = REV1).ok().tree
        assertThat(byPerson["actorKind"].stringValue() to byPerson["tokenId"].stringValue()).isEqualTo("agent" to "${miaToken.first}")
        send(PATCH, "$path/$own", body = """{"body":"wieder"}""", ifMatch = "\"2\"").ok()

        for (id in listOf(own to sibling, human to miaToken)) {
            // Auch mit falscher Revision dieselbe Antwort.
            for (revision in listOf(REV1, "\"3\"")) {
                val edited = send(PATCH, "$path/${id.first}", id.second, """{"body":"x"}""", revision)
                assertThat(edited.refusal).isEqualTo(refused("token", "edit"))
                assertThat(send(DELETE, "$path/${id.first}", id.second, ifMatch = revision).refusal).isEqualTo(refused("token", "edit"))
            }
        }
        // „Verwalten“ der Person hilft ihrem Agenten nicht.
        val leaToken = data.usableToken(s.leaId)
        assertThat(send(DELETE, "$path/$human", leaToken, ifMatch = REV1).refusal).isEqualTo(refused("token", "administer"))
        send(DELETE, "$path/$own", ifMatch = "\"3\"").ok(204)
        call(DELETE, "$path/$human", s.lea, ifMatch = REV1).ok(204)
    }

    @Test
    fun `history and comments name token and person of an agent, and nothing new for people`() {
        val number = s.ticket()
        val path = "$ITEMS/$number"
        val names = mapper.readTree("""{"tokenName":"Triage","principalName":"Mia Muster"}""")
        assertThat(send(POST, "$path/comments", body = """{"body":"a"}""").ok(201).tree["agent"]).isEqualTo(names)
        call(POST, "$path/comments", s.mia, """{"body":"b"}""").ok(201)

        for (reader in listOf<(String) -> MvcResult>({ get(it, s.lea) }, { send(GET, it) })) {
            for (list in listOf("$path/comments", "$path/activity")) {
                val entries =
                    reader(list)
                        .ok()
                        .tree
                        .values()
                        .groupBy { it["actorKind"].stringValue() }
                assertThat(entries.getValue("agent").map { it["agent"] }).describedAs(list).containsExactly(names)
                assertThat(entries.getValue("agent").single()["tokenId"].stringValue()).isEqualTo("${miaToken.first}")
                assertThat(entries.getValue("human")).describedAs(list).isNotEmpty().noneMatch { it.has("agent") }
            }
        }
    }

    @Test
    fun `a token without the right sees transitions but none as available`() {
        val number = s.ticket()
        val reader = data.usableToken(s.miaId, null, setOf(VIEW))

        fun available(token: Pair<UUID, String>) =
            send(GET, "$ITEMS/$number/workflow", token)
                .ok()
                .tree["transitions"]
                .values()
                .map { it["available"].booleanValue() }
        assertThat(available(miaToken)).containsOnly(true)
        assertThat(available(reader)).isNotEmpty().containsOnly(false)
    }

    // Änderungen während des Aufrufs

    /** Zwischen der ersten und der letzten Prüfung wartet jeder schreibende Aufruf auf eine Sperre; währenddessen entfällt ein Recht. */
    @Test
    fun `what a token loses while its call waits counts for the call`() {
        val number = s.ticket()
        val target = s.ticket()
        val story = s.ticket(s.story, number)
        val closed = s.ticket()
        for ((step, revision) in listOf("start_work" to 1, "finish" to 2)) {
            val body = """{"transition":"$step"}"""
            call(POST, "$ITEMS/$closed/workflow/transitions", s.lea, body, ifMatch = "\"$revision\"").ok()
        }
        val comment = send(POST, "$ITEMS/$number/comments", body = """{"body":"x"}""").ok(201).field("id")
        val writes =
            mapOf(
                "create" to Attempt(POST, "", """{"typeId":"${s.epic}","title":"neu"}""", null),
                "update" to Attempt(PATCH, "/$number", """{"title":"neu"}"""),
                "move" to Attempt(PUT, "/$story/parent", """{"parentNumber":$target}"""),
                "comment" to Attempt(POST, "/$number/comments", """{"body":"neu"}""", null),
                "edit comment" to Attempt(PATCH, "/$number/comments/$comment", """{"body":"neu"}"""),
                "delete comment" to Attempt(DELETE, "/$number/comments/$comment"),
                "transition" to Attempt(POST, "/$number/workflow/transitions", """{"transition":"start_work"}"""),
                "reopen" to Attempt(POST, "/$closed/workflow/reopen", "{}", "\"3\""),
            )
        val token = "'${miaToken.first}'"
        val invalid = listOf(401, "token.invalid", null, null)
        val losses =
            listOf(
                Triple(
                    "UPDATE access_token SET revoked_at = now() WHERE id = $token",
                    "UPDATE access_token SET revoked_at = NULL",
                    invalid,
                ),
                Triple(
                    "UPDATE access_token SET created_at = now() - interval '2 hours', expires_at = now() - interval '1 second' WHERE id = $token",
                    "UPDATE access_token SET created_at = now(), expires_at = now() + interval '2 hours'",
                    invalid,
                ),
                Triple(
                    "INSERT INTO project_token_block (project_id, token_id) VALUES ('${s.project.id}', $token)",
                    "DELETE FROM project_token_block",
                    refused("project", "view"),
                ),
                Triple(
                    "UPDATE group_member SET user_id = '${s.vicId}' WHERE user_id = '${s.miaId}'",
                    """
                    UPDATE group_member SET user_id = '${s.miaId}'
                     WHERE user_id = '${s.vicId}' AND group_id = (SELECT id FROM user_group WHERE key = 'mia-g')
                    """.trimIndent(),
                    listOf(404, "project.notFound", null, null),
                ),
            )

        fun rows() = rowsOf("work_item", "work_item_comment", "activity", "work_item_workflow")
        val before = rows()
        for ((name, write) in writes) {
            for ((lose, restore, expected) in losses) {
                val answer =
                    whileOpen(
                        transactions,
                        jdbc,
                        {
                            jdbc.sql("SELECT project_id FROM work_item_number_seq FOR UPDATE").query().listOfRows()
                            jdbc.sql("SELECT id FROM work_item ORDER BY id FOR UPDATE").query().listOfRows()
                            run(lose)
                        },
                    ) { send(write.method, ITEMS + write.path, body = write.body, ifMatch = write.ifMatch) }
                assertThat(answer.refusal).describedAs("$name: $lose").isEqualTo(expected)
                assertThat(rows()).describedAs("$name: $lose").isEqualTo(before)
                run(restore)
            }
        }
        // Ohne Verlust gelingt jeder.
        for ((name, write) in writes) {
            val revision = if (name == "delete comment") "\"2\"" else write.ifMatch
            val answer = send(write.method, ITEMS + write.path, body = write.body, ifMatch = revision)
            assertThat(answer.status).describedAs(name).isBetween(200, 204)
        }
    }

    // Zwei Projekte in einem Aufruf

    /** Der Token darf in beiden Projekten alles; trotzdem wirkt nichts aus dem einen im anderen, und die Antwort verrät es nicht. */
    @Test
    fun `what belongs to another project or ticket answers like something unknown`() {
        val scheme = jdbc.sql("SELECT permission_scheme_id FROM project WHERE key = 'PT'").query(UUID::class.java).single()
        val role = jdbc.sql("SELECT id FROM role WHERE key = 'member'").query(UUID::class.java).single()
        val group = jdbc.sql("SELECT id FROM user_group WHERE key = 'mia-g'").query(UUID::class.java).single()
        val other = data.project("OTHER", scheme, s.security.id).id
        data.member(other, role, group)
        data.agentLimit(other)
        val foreignType = data.type("own", projectId = other)
        val foreignItems = "/api/v1/projects/OTHER/work-items"

        fun created(
            path: String,
            body: String,
        ) = send(POST, path, body = body).ok(201).tree

        val number = s.ticket()
        val story = s.ticket(s.story, number)
        val foreign = List(4) { created(foreignItems, """{"typeId":"${s.epic}","title":"fremd"}""")["number"].longValue() }.last()
        created(foreignItems, """{"typeId":"$foreignType","title":"eigener Typ"}""")

        fun comment(path: String) = created("$path/comments", """{"body":"x"}""")["id"].stringValue()
        val comments = listOf(comment("$ITEMS/$story"), comment("$foreignItems/$foreign"))

        fun entry(path: String) = send(GET, "$path/activity").ok().tree[0]["id"].stringValue()
        val entries = listOf(entry("$ITEMS/$story"), entry("$foreignItems/$foreign"))

        fun rows() = rowsOf("work_item", "work_item_comment", "activity", "work_item_workflow")
        val before = rows()

        /** [call] bekommt erst Fremdes, dann Unbekanntes; gleich heißt: gleicher Status und Körper. */
        fun same(
            status: Int,
            key: String?,
            foreignIds: List<Any>,
            unknown: Any,
            call: (Any) -> MvcResult,
        ) {
            val missing = call(unknown)
            assertThat(missing.status to missing.key).isEqualTo(status to key)
            for (id in foreignIds) assertThat(call(id).visible(ITEMS)).isEqualTo(missing.visible(ITEMS))
        }
        val nobody = UUID.randomUUID()
        val unknownType = send(POST, ITEMS, body = """{"typeId":"$nobody","title":"x"}""")
        assertThat(unknownType.status).isBetween(400, 422)
        same(unknownType.status, unknownType.key, listOf(foreignType), nobody) {
            send(POST, ITEMS, body = """{"typeId":"$it","title":"x"}""")
        }
        val noFields = send(GET, "$PROJECT/work-item-types/$nobody/fields")
        assertThat(noFields.status).isEqualTo(404)
        same(404, noFields.key, listOf(foreignType), nobody) { send(GET, "$PROJECT/work-item-types/$it/fields") }
        same(404, "workItem.notFound", listOf(foreign), 999) {
            send(POST, ITEMS, body = """{"typeId":"${s.story}","title":"x","parentNumber":$it}""")
        }
        same(404, "workItem.notFound", listOf(foreign), 999) {
            send(PUT, "$ITEMS/$story/parent", body = """{"parentNumber":$it}""", ifMatch = REV1)
        }
        same(404, "comment.notFound", comments, nobody) {
            send(PATCH, "$ITEMS/$number/comments/$it", body = """{"body":"neu"}""", ifMatch = REV1)
        }
        same(404, "comment.notFound", comments, nobody) { send(DELETE, "$ITEMS/$number/comments/$it", ifMatch = REV1) }
        same(200, null, entries, nobody) { send(GET, "$ITEMS/$number/activity?before=$it") }
        assertThat(send(GET, "$ITEMS/$number/activity?before=${entries.last()}").ok().tree.isEmpty).isTrue()
        assertThat(rows()).isEqualTo(before)
    }

    /** Dieselbe Antwort wie bei der Anmeldung, auch wenn der Token erst mitten im Aufruf endet. */
    @Test
    fun `a token that ends during the call gets the answer of an invalid one`() {
        val number = s.ticket()
        val late =
            whileOpen(
                transactions,
                jdbc,
                {
                    jdbc.sql("SELECT id FROM work_item FOR UPDATE").query().listOfRows()
                    run("UPDATE access_token SET revoked_at = now()")
                },
            ) { send(PATCH, "$ITEMS/$number", body = """{"title":"neu"}""", ifMatch = REV1) }
        val early = send(GET, "$ITEMS/$number")

        assertThat(late.status).isEqualTo(401)
        assertThat(late.visible("$ITEMS/$number")).isEqualTo(early.visible("$ITEMS/$number"))
    }

    @Test
    fun `moving works within a level and is refused where the level would change`() {
        val token = data.usableToken(s.leaId)
        val from = s.ticket()
        val to = s.ticket()
        val internal = s.hiddenTicket()
        val child = s.ticket(s.story, from)

        val moved = send(PUT, "$ITEMS/$child/parent", token, """{"parentNumber":$to}""", REV1).ok().tree
        assertThat(moved["parentNumber"].longValue()).isEqualTo(to)
        val refused = send(PUT, "$ITEMS/$child/parent", token, """{"parentNumber":$internal}""", "\"2\"")
        assertThat(refused.refusal).isEqualTo(refused("token", "administer"))
        // Setzen der Stufe ist als Endpunkt geschlossen: keine Aktion in der Antwort.
        val level = send(PUT, "$ITEMS/$from/security-level", token, """{"levelId":"${s.security.levelIds[1]}"}""", REV1)
        assertThat(level.refusal).isEqualTo(listOf(403, "token.forbidden", "token", null))
        assertThat(PermissionAction.ADMINISTER.agentBlocked).isTrue()
    }
}
