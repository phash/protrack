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

    /** Spec 4.9: Es zählt, woher Tickets kamen, nicht, wo er hätte suchen dürfen. */
    @Test
    fun `a search across projects counts as use in each project it returned tickets from`() {
        s.ticket()
        projects("AA", "BB", "CC")
        // Reihenfolge ohne Sortierung: Schlüssel, Nummer.
        val all = send(POST, "$ALL/query", """{"limit":4,"count":true}""").ok()
        assertThat(all.tree["rows"].values().map { it["projectKey"].stringValue() }).containsExactly("AA", "AA", "AA", "BB")
        assertThat(uses()).containsExactly("AA", "BB")

        // Die nächste Seite reicht von BB bis CC; BB zählt höchstens einmal je Minute.
        val times = "SELECT last_used_at FROM project_token_use u JOIN project p ON p.id = u.project_id WHERE p.key = 'BB'"
        jdbc.sql("UPDATE project_token_use SET last_used_at = now() - interval '30 seconds'").update()
        val before = jdbc.sql(times).query(java.time.OffsetDateTime::class.java).single()
        send(POST, "$ALL/query", """{"limit":4,"count":true,"after":"${all.tree["next"].stringValue()}"}""").ok()
        assertThat(uses()).containsExactly("AA", "BB", "CC")
        assertThat(jdbc.sql(times).query(java.time.OffsetDateTime::class.java).single()).isEqualTo(before)

        jdbc.sql("DELETE FROM project_token_use").update()
        send(POST, "$ALL/query", """{"where":{"field":"title","op":"eq","value":"nichts"}}""").ok()
        assertThat(send(POST, "$ALL/query", """{"where":{"and":[]}}""").status).isEqualTo(400)
        listOf("query-fields", "query-people").forEach { send(GET, "$ALL/$it").ok() }
        assertThat(call(POST, "$ALL/query", s.mia, "{}").status).isEqualTo(200)
        assertThat(uses()).isEmpty()
        assertThat(jdbc.sql("SELECT count(*) FROM project_token_use").query(Int::class.java).single()).isZero()

        // Im Projekt zählt schon der Einlass, auch ohne Treffer und bei einem Fehler.
        assertThat(send(POST, "$ITEMS/query", """{"where":{"and":[]}}""").status).isEqualTo(400)
        assertThat(uses()).containsExactly("PT")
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
