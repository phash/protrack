package org.protrack.query.http

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.project.PermissionAction
import org.protrack.query.internal.SearchSlots
import org.protrack.workitem.http.WorkItemApiTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.POST
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.sql.DriverManager
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID

/**
 * Suche mit einem Token über HTTP (Spec S1-7 4.3, 4.4, 4.9); wer was findet, prüft `WorkItemSearchTokenIT`, wer was darf, `TokenAttackIT`.
 */
class WorkItemSearchTokenApiIT : WorkItemApiTestBase() {
    @Autowired lateinit var slots: SearchSlots

    private lateinit var s: Setup
    private lateinit var token: Pair<UUID, String>

    @BeforeEach
    fun world() {
        s = Setup()
        data.agentLimit(s.project.id)
        token = data.usableToken(s.miaId)
        jdbc.sql("UPDATE access_token SET name = 'Triage'").update()
        jdbc.sql("UPDATE app_user SET display_name = 'Mia Muster' WHERE id = '${s.miaId}'").update()
    }

    private fun send(
        method: HttpMethod,
        path: String,
        body: String? = null,
        secret: String = token.second,
    ): MvcResult {
        val builder = request(method, path).header("Authorization", "Bearer $secret")
        body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
        return mvc.perform(builder).andReturn()
    }

    private fun MvcResult.ok() = also { assertThat(it.status).`as`(it.json.take(500)).isEqualTo(200) }

    private val MvcResult.refusal: List<Any?>
        get() = listOf(status) + listOf("key", "path", "problem", "cause", "action").map { tree[it]?.stringValue() }

    private val calls = listOf(POST to "/query", GET to "/query-fields", GET to "/query-people", GET to "/query-people?kind=agent")

    private fun search(
        call: Pair<HttpMethod, String>,
        base: String,
        secret: String = token.second,
    ) = send(call.first, base + call.second, "{}".takeIf { call.first == POST }, secret)

    @Test
    fun `a token gets the answers of its person, without a CSRF token`() {
        val mine = s.ticket(title = "Drucker")
        s.hiddenTicket()
        jdbc.sql("UPDATE work_item SET owner_id = '${s.miaId}' WHERE number = $mine").update()
        val body = """{"where":{"field":"owner","op":"eq","value":"me"},"count":true}"""
        for (base in listOf(ITEMS, ALL)) {
            val found = send(POST, "$base/query", body).ok()
            assertThat(found.json).isEqualTo(call(POST, "$base/query", s.mia, body).json)
            assertThat(found.tree["count"]["value"].intValue()).isEqualTo(1)
            for (path in listOf("query-fields", "query-people")) {
                assertThat(send(GET, "$base/$path").ok().json).isEqualTo(get("$base/$path", s.mia).json)
            }
        }
    }

    @Test
    fun `the choice of tokens names token and person, for people and tokens alike`() {
        val number = s.ticket()
        val id = jdbc.sql("SELECT id FROM work_item WHERE number = $number").query(UUID::class.java).single()
        data.activity(id, s.miaId, token.first)
        val triage = """[{"id":"${token.first}","displayName":"Triage","principalName":"Mia Muster"}]"""
        for (base in listOf(ITEMS, ALL)) {
            for (read in listOf<(String) -> MvcResult>({ send(GET, it) }, { get(it, s.lea) })) {
                assertThat(read("$base/query-people?kind=agent").ok().json).isEqualTo(triage)
                assertThat(read("$base/query-people?kind=agent&text=RIA").json).isEqualTo(triage)
                assertThat(read("$base/query-people?kind=agent&text=lea").json).isEqualTo("[]")
                assertThat(
                    read("$base/query-people?kind=human").json,
                ).isEqualTo(read("$base/query-people").json).doesNotContain("principalName")
                for (kind in listOf("system", "Agent", "x")) {
                    assertThat(read("$base/query-people?kind=$kind").refusal)
                        .isEqualTo(listOf(400, "query.invalid", "kind", "invalidValue", null, null))
                }
            }
            val where = """{"where":{"field":"changed","op":"matches","value":{"token":"${token.first}"}}}"""
            assertThat(
                send(POST, "$base/query", where)
                    .ok()
                    .tree["rows"]
                    .values()
                    .map { it["number"].longValue() },
            ).containsExactly(number)
        }
    }

    /** Zwei Plätze für alle Tokens des Kontos; die drei der Oberfläche bleiben frei (Spec S1-7 4.4). */
    @Test
    fun `without a free place a token is answered 429, its person is not`() {
        val sibling = data.usableToken(s.miaId).second
        val other = data.usableToken(s.leaId).second
        slots.use(s.miaId, byToken = true) {
            search(calls[0], ALL, sibling).ok()
            slots.use(s.miaId, byToken = true) {
                for (secret in listOf(token.second, sibling)) {
                    val refused = search(calls[0], ALL, secret)
                    assertThat(refused.refusal).isEqualTo(listOf(429, "query.tooMany", null, null, null, null))
                }
                for (call in calls) {
                    assertThat(search(call, ITEMS).status).isEqualTo(429)
                    search(call, ALL, other).ok()
                }
                assertThat(call(POST, "$ALL/query", s.mia, "{}").status).isEqualTo(200)
            }
        }
        slots.use(s.miaId) { slots.use(s.miaId) { slots.use(s.miaId) { calls.forEach { search(it, ALL).ok() } } } }
        assertThat(slots.knownAccounts).isZero()
    }

    private fun uses() =
        jdbc
            .sql(
                "SELECT p.key FROM project_token_use u JOIN project p ON p.id = u.project_id WHERE u.token_id = '${token.first}' ORDER BY 1",
            ).query(String::class.java)
            .list()

    private fun projects(vararg keys: String) {
        val (scheme, security) =
            listOf("permission_scheme_id", "security_scheme_id").map {
                jdbc.sql("SELECT $it FROM project WHERE key = 'PT'").query(UUID::class.java).single()
            }
        val role = jdbc.sql("SELECT id FROM role WHERE key = 'member'").query(UUID::class.java).single()
        val group = jdbc.sql("SELECT id FROM user_group WHERE key = 'mia-g'").query(UUID::class.java).single()
        for (key in keys) {
            val project = data.project(key, scheme, security)
            data.member(project.id, role, group)
            data.agentLimit(project.id)
            repeat(3) {
                data.workItem(project.id, s.epic, project.securityLevelIds[0], title = "$key $it").also { id ->
                    jdbc
                        .sql(
                            "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                                "SELECT '$id', '${project.id}', status_id, definition_version_id FROM work_item_workflow LIMIT 1",
                        ).update()
                }
            }
        }
    }

    private fun forgetUses() = jdbc.sql("DELETE FROM project_token_use").update()

    /** Ein Projekt mit eigenen Tickets für jeden Grund, aus dem ein Token es nicht liest; er selbst liest PT, AA und BB. */
    private fun readableAndClosedProjects() {
        s.ticket()
        projects("AA", "BB", "BLOCKED", "HIDDEN", "OFF", "SCOPE")
        val ids =
            jdbc
                .sql("SELECT key, id FROM project")
                .query { rs, _ -> rs.getString("key") to rs.getObject("id", UUID::class.java) }
                .list()
                .toMap()
        token = data.usableToken(s.miaId, (ids - "SCOPE").values.toSet())
        jdbc.sql("INSERT INTO project_token_block (project_id, token_id) VALUES ('${ids["BLOCKED"]}', '${token.first}')").update()
        jdbc.sql("DELETE FROM project_member WHERE project_id = '${ids["HIDDEN"]}'").update()
        jdbc.sql("UPDATE project_agent_limit SET mode = 'off' WHERE project_id = '${ids["OFF"]}'").update()
    }

    /** Cursor hinter jedem Ticket: der einer echten Seite mit einem Projektschlüssel, der nach allen anderen kommt. */
    private fun behindTheEnd(cursor: String): String {
        val parts = String(Base64.getUrlDecoder().decode(cursor)).split('\u0000').toMutableList()
        parts[1] = "=ZZZZ"
        return Base64.getUrlEncoder().withoutPadding().encodeToString(parts.joinToString("\u0000").toByteArray())
    }

    /** Spec 4.9: Es zählt, was der Token lesen durfte. Schon eine Zahl oder „nichts gefunden“ verrät Inhalte. */
    @Test
    fun `every way across projects counts as use in each project the token could read, and only there`() {
        readableAndClosedProjects()
        val bb = jdbc.sql("SELECT id FROM project WHERE key = 'BB'").query(UUID::class.java).single()

        /** Zeilen und Zahl. */
        fun found(body: String) = send(POST, "$ALL/query", body).ok().tree.let { it["rows"].size() to it["count"]["value"].intValue() }
        val first = send(POST, "$ALL/query", """{"limit":1,"count":true}""").ok().tree
        assertThat(first["rows"].single()["projectKey"].stringValue()).isEqualTo("AA")
        val end = behindTheEnd(first["next"].stringValue())
        val ways =
            mapOf<String, () -> Unit>(
                "one row and the count" to { assertThat(found("""{"limit":1,"count":true}""")).isEqualTo(1 to 7) },
                "behind the end" to { assertThat(found("""{"limit":1,"count":true,"after":"$end"}""")).isEqualTo(0 to 7) },
                "nothing found" to {
                    assertThat(found("""{"where":{"field":"title","op":"eq","value":"nichts"},"count":true}""")).isEqualTo(0 to 0)
                },
                "one project named" to {
                    assertThat(found("""{"where":{"field":"project","op":"eq","value":"$bb"},"count":true}""")).isEqualTo(3 to 3)
                },
                "no text left" to {
                    val answer = send(POST, "$ALL/query", """{"where":{"field":"text","op":"matches","value":"!!!"}}""")
                    assertThat(answer.refusal.take(2)).isEqualTo(listOf(400, "query.textEmpty"))
                },
                "fields" to { send(GET, "$ALL/query-fields").ok() },
                "people" to { send(GET, "$ALL/query-people").ok() },
                "tokens" to { send(GET, "$ALL/query-people?kind=agent").ok() },
            )
        val recorded =
            ways.mapValues { (_, call) ->
                forgetUses()
                call()
                uses()
            }
        assertThat(recorded).isEqualTo(ways.mapValues { listOf("AA", "BB", "PT") })

        // Vor dem Lesen der Projekte abgelehnt, und Menschen hinterlassen nichts.
        forgetUses()
        assertThat(send(POST, "$ALL/query", """{"where":{"and":[]}}""").status).isEqualTo(400)
        assertThat(call(POST, "$ALL/query", s.mia, "{}").status).isEqualTo(200)
        assertThat(jdbc.sql("SELECT count(*) FROM project_token_use").query(Int::class.java).single()).isZero()

        // Im Projekt zählt schon der Einlass, auch bei einem Fehler.
        assertThat(send(POST, "$ITEMS/query", """{"where":{"and":[]}}""").status).isEqualTo(400)
        assertThat(uses()).containsExactly("PT")
    }

    /** Aus der Dauer lernt ein Token auch etwas. Gesperrte Tickets halten die Suche auf, bis ihre Zeit um ist. */
    @Test
    fun `a search across projects that takes too long counts as use`() {
        readableAndClosedProjects()
        DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use { blocker ->
            blocker.autoCommit = false
            blocker.createStatement().use { it.execute("LOCK TABLE work_item IN ACCESS EXCLUSIVE MODE") }
            assertThat(send(POST, "$ALL/query", "{}").refusal.take(2)).isEqualTo(listOf(422, "query.tooSlow"))
            blocker.rollback()
        }
        assertThat(uses()).containsExactly("AA", "BB", "PT")
    }

    /** Der Zweck der Aufzeichnung: Wer nur zählt und nie ein Ticket des Projekts bekam, lässt sich dort sperren. */
    @Test
    fun `whoever only counted can be blocked, and the project is gone from the count`() {
        readableAndClosedProjects()
        val counting = """{"limit":1,"count":true}"""

        fun counted() = send(POST, "$ALL/query", counting).ok().tree["count"]["value"].intValue()
        val block = "/api/v1/projects/PT/tokens/${token.first}/block"
        assertThat(call(HttpMethod.PUT, block, s.lea).status).isEqualTo(404)
        assertThat(counted()).isEqualTo(7)
        assertThat(call(HttpMethod.PUT, block, s.lea).status).isEqualTo(204)
        assertThat(counted()).isEqualTo(6)
    }

    @Test
    fun `searches across projects write once a minute`() {
        readableAndClosedProjects()

        fun times() =
            jdbc
                .sql("SELECT last_used_at FROM project_token_use")
                .query(OffsetDateTime::class.java)
                .list()
                .toSet()
        send(POST, "$ALL/query", "{}").ok()
        jdbc.sql("UPDATE project_token_use SET last_used_at = now() - interval '30 seconds'").update()
        val before = times()
        calls.forEach { search(it, ALL).ok() }
        assertThat(times()).isEqualTo(before)
        jdbc.sql("UPDATE project_token_use SET last_used_at = now() - interval '61 seconds'").update()
        send(GET, "$ALL/query-fields").ok()
        assertThat(times()).hasSize(1).allMatch { it!!.isAfter(before.single()) }
    }

    @Test
    fun `the project refuses a token with the cause, before it reads the query`() {
        val elsewhere = data.usableToken(s.miaId, emptySet()).second
        val noView = data.usableToken(s.miaId, null, setOf(PermissionAction.EDIT)).second
        val outsider = data.usableToken(jdbc.sql("SELECT id FROM app_user WHERE login = 'otto'").query(UUID::class.java).single()).second

        fun answers(secret: String) = calls.map { search(it, ITEMS, secret).refusal }.toSet()
        assertThat(answers(elsewhere)).containsExactly(listOf(403, "token.forbidden", null, null, "token", "view"))
        assertThat(answers(noView)).containsExactly(listOf(403, "token.forbidden", null, null, "token", "view"))
        assertThat(answers(outsider)).containsExactly(listOf(404, "project.notFound", null, null, null, null))
        assertThat(send(POST, "$ITEMS/query", """{"nope":1}""", elsewhere).status).isEqualTo(403)
        jdbc.sql("UPDATE project_agent_limit SET mode = 'off'").update()
        assertThat(answers(token.second)).containsExactly(listOf(403, "token.forbidden", null, null, "project", "view"))
        assertThat(jdbc.sql("SELECT count(*) FROM project_token_use").query(Int::class.java).single()).isZero()
        for (secret in listOf(elsewhere, noView, outsider, token.second)) {
            assertThat(search(calls[0], ALL, secret).ok().json).isEqualTo("""{"rows":[],"next":null,"count":null}""")
        }
    }

    private companion object {
        const val ALL = "/api/v1/work-items"
    }
}
