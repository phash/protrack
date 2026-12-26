package org.protrack.platform

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.protrack.identity.http.xsrf
import org.protrack.project.AgentLimitMode
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowTestModels
import org.protrack.workflow.http.PROJECT
import org.protrack.workflow.http.REV1
import org.protrack.workflow.http.WorkflowApiTestBase
import org.protrack.workflow.internal.BpmnGenerator
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.DELETE
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.PATCH
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

/** Schlüssel für die vier Aufrufe, die etwas anlegen oder auslösen (Spec S1-7 4.5). Gleichzeitiges prüft [IdempotencyConcurrencyIT]. */
@ExtendWith(OutputCaptureExtension::class)
class IdempotencyIT : WorkflowApiTestBase() {
    @Autowired lateinit var registry: WorkflowModelRegistry

    private lateinit var s: Setup
    private lateinit var miaToken: Pair<UUID, String>
    private lateinit var agent: Caller
    private lateinit var mia: Caller

    /** Token oder Sitzung. */
    private class Caller(
        val name: String,
        val secret: String? = null,
        val cookie: Cookie? = null,
    )

    private class Write(
        val name: String,
        val path: String,
        val body: String,
        val ifMatch: String? = null,
        val success: Int = 201,
    )

    @BeforeEach
    fun world() {
        s = Setup()
        data.agentLimit(s.project.id)
        miaToken = data.usableToken(s.miaId)
        agent = Caller("token", secret = miaToken.second)
        mia = Caller("session", cookie = s.mia)
    }

    private fun run(sql: String) = jdbc.sql(sql).update()

    private fun count(table: String) = jdbc.sql("SELECT count(*) FROM $table").query(Int::class.java).single()

    private fun send(
        method: HttpMethod,
        path: String,
        by: Caller,
        body: String?,
        ifMatch: String?,
        vararg keys: String,
    ): MvcResult {
        val builder = request(method, path)
        by.secret?.let { builder.header("Authorization", "Bearer $it") }
        by.cookie?.let { builder.cookie(it).with(mvc.xsrf()) }
        ifMatch?.let { builder.header("If-Match", it) }
        keys.forEach { builder.header("Idempotency-Key", it) }
        body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
        return mvc.perform(builder).andReturn()
    }

    private fun Write.send(
        by: Caller,
        vararg keys: String,
    ) = send(POST, path, by, body, ifMatch, *keys)

    private fun create(
        title: String = "neu",
        path: String = ITEMS,
    ) = Write("create", path, """{"typeId":"${s.epic}","title":"$title"}""")

    private fun comment(
        number: Long,
        body: String = "Text",
    ) = Write("comment", "$ITEMS/$number/comments", """{"body":"$body"}""")

    private fun transition(
        number: Long,
        ifMatch: String? = REV1,
        transition: String = "start_work",
    ) = Write("transition", "$ITEMS/$number/workflow/transitions", """{"transition":"$transition"}""", ifMatch, 200)

    private fun closedTicket(): Long {
        val number = s.ticket()
        for ((step, revision) in listOf("start_work" to 1, "finish" to 2)) {
            call(POST, "$ITEMS/$number/workflow/transitions", s.lea, """{"transition":"$step"}""", ifMatch = "\"$revision\"").ok()
        }
        return number
    }

    /** Die vier Aufrufe, jeder an einem frischen Ticket. */
    private fun writes(): List<Write> =
        listOf(
            create(),
            comment(s.ticket()),
            transition(s.ticket()),
            Write("reopen", "$ITEMS/${closedTicket()}/workflow/reopen", "{}", "\"3\"", 200),
        )

    /** Hashes als Text, sonst verglichen sich Objekte statt Inhalte. */
    private fun rows() =
        listOf("work_item", "work_item_comment", "activity", "work_item_workflow", "work_item_number_seq", "idempotency_key").map {
            jdbc.sql("SELECT t::text FROM $it t ORDER BY 1").query(String::class.java).list()
        }

    private val MvcResult.replayed: String? get() = response.getHeader("Idempotency-Replayed")

    private fun MvcResult.fresh(status: Int = 201) = ok(status).also { assertThat(it.replayed).isNull() }

    private fun MvcResult.replay(status: Int = 201) = ok(status).also { assertThat(it.replayed).isEqualTo("true") }

    // Pflicht und Form

    @Test
    fun `a token needs a key for the four calls, a session does not`() {
        val writes = writes()
        val before = rows()
        for (write in writes) assertThat(write.send(agent).answer).describedAs(write.name).isEqualTo(REQUIRED)
        assertThat(rows()).isEqualTo(before)
        for (write in writes) write.send(mia).fresh(write.success)
        assertThat(count("idempotency_key")).isZero()
    }

    @Test
    fun `no other call asks for a key or reads one`() {
        val number = s.ticket()
        val comment = comment(number).send(agent, "k").ok(201).field("id")
        for (key in listOf(emptyArray(), arrayOf("k"), arrayOf("ä"), arrayOf("a", "b"))) {
            fun revision(path: String) = send(GET, path, agent, null, null).etag
            val ticket = "$ITEMS/$number"
            send(PATCH, ticket, agent, """{"title":"neu ${key.size}${key.firstOrNull()}"}""", revision(ticket), *key).fresh(200)
            send(PUT, "$ticket/parent", agent, """{"parentNumber":null}""", revision(ticket), *key).fresh(200)
            send(POST, "$ITEMS/query", agent, "{}", null, *key).fresh(200)
            send(GET, ticket, agent, null, null, *key).fresh(200)
        }
        send(DELETE, "$ITEMS/$number/comments/$comment", agent, null, REV1, "k").fresh(204)
        assertThat(count("idempotency_key")).isEqualTo(1)
    }

    @Test
    fun `a key is one value of 1 to 200 printable ascii characters`() {
        val before = rows()
        for (by in listOf(agent, mia)) {
            for (bad in listOf(listOf(""), listOf("k".repeat(201)), listOf("a\tb"), listOf("schlüssel"), listOf("a", "a"))) {
                val answer = create().send(by, *bad.toTypedArray())
                assertThat(answer.answer).describedAs("${by.name} $bad").isEqualTo(400 to "request.invalid")
            }
        }
        assertThat(rows()).isEqualTo(before)
        for (by in listOf(agent, mia)) {
            for (good in listOf("k", "k".repeat(200), " !\"#,;~", "a,b")) {
                create().send(by, good).fresh()
                create().send(by, good).replay()
            }
        }
    }

    // Wiederholung

    @Test
    fun `a repeat answers like the first call and writes nothing`() {
        for (by in listOf(agent, mia)) {
            for (write in writes()) {
                val name = "${by.name} ${write.name}"
                val first = write.send(by, "key").fresh(write.success)
                val before = rows()
                repeat(2) {
                    val again = write.send(by, "key").replay(write.success)
                    assertThat(again.tree).describedAs(name).isEqualTo(first.tree)
                    assertThat(again.etag).describedAs(name).isNotNull().isEqualTo(first.etag)
                }
                assertThat(rows()).describedAs(name).isEqualTo(before)
                run("DELETE FROM idempotency_key")
            }
        }
    }

    @Test
    fun `order of fields and space do not matter, everything else does`() {
        val number = s.ticket()
        val field = data.field("own", "number", s.project.id)
        data.binding(s.epic, field, s.project.id)

        fun body(
            title: String = "\"a\"",
            rest: String = "",
        ) = """{"typeId":"${s.epic}","title":$title,"priority":1,"fields":{"$field":7}$rest}"""
        Write("create", ITEMS, body("\"?\"")).send(agent, "mark").fresh()
        val first = Write("create", ITEMS, body()).send(agent, "k").fresh()
        val same = """ { "fields" : {"$field":7} , "priority":1,"title":"\u0061", "typeId":"${s.epic}" } """
        assertThat(
            Write("create", ITEMS, same)
                .send(agent, "k")
                .replay()
                .tree["number"],
        ).isEqualTo(first.tree["number"])
        transition(number).send(agent, "t").fresh(200)
        comment(number).send(agent, "c").fresh()
        val other = s.ticket()

        val before = rows()
        val different =
            listOf(
                "title" to { Write("", ITEMS, body("\"b\"")).send(agent, "k") },
                "type of a value" to { Write("", ITEMS, body("1")).send(agent, "k") },
                "null instead of missing" to { Write("", ITEMS, body(rest = ""","description":null""")).send(agent, "k") },
                "nested" to { Write("", ITEMS, body().replace(":7}", ":8}")).send(agent, "k") },
                "huge number" to { Write("", ITEMS, body().replace(":7}", ":1e999999999}")).send(agent, "k") },
                "decimal" to { Write("", ITEMS, body().replace(":7}", ":7.5}")).send(agent, "k") },
                "list" to { Write("", ITEMS, "[]").send(agent, "k") },
                // In UTF-8 geschrieben wäre es ein Fragezeichen.
                "half character" to { Write("", ITEMS, body("\"\\ud800\"")).send(agent, "mark") },
                "other call" to { comment(number).send(agent, "k") },
                "other ticket" to { comment(other).send(agent, "c") },
                "other revision" to { transition(number, "\"2\"").send(agent, "t") },
                "no revision" to { transition(number, null).send(agent, "t") },
                "a revision where none is needed" to { send(POST, ITEMS, agent, body(), REV1, "k") },
                "other call at the same ticket" to { send(POST, "$ITEMS/$number/workflow/reopen", agent, REOPEN, REV1, "t") },
            )
        for ((name, call) in different) assertThat(call().answer).describedAs(name).isEqualTo(REUSED)
        assertThat(rows()).isEqualTo(before)
    }

    @Test
    fun `the project is part of the request`() {
        val scheme = jdbc.sql("SELECT permission_scheme_id FROM project WHERE key = 'PT'").query(UUID::class.java).single()
        val other = data.project("OTHER", scheme, s.security.id).id
        run(
            """
            INSERT INTO project_member (project_id, role_id, group_id)
            SELECT '$other', role_id, group_id FROM project_member WHERE project_id = '${s.project.id}'
            """.trimIndent(),
        )
        data.agentLimit(other)
        create().send(agent, "k").fresh()
        assertThat(create(path = "/api/v1/projects/OTHER/work-items").send(agent, "k").answer).isEqualTo(REUSED)
    }

    /** Auch nicht indirekt: Ein fremder Schlüssel ist weder belegt noch anders beantwortet. */
    @Test
    fun `a key belongs to one token or to the sessions of one account`() {
        val callers =
            listOf(
                agent,
                Caller("sibling", secret = data.usableToken(s.miaId).second),
                Caller("token of lea", secret = data.usableToken(s.leaId).second),
                mia,
                Caller("lea", cookie = s.lea),
            )
        val numbers = callers.map { by -> create(by.name).send(by, "k").fresh().tree["number"] }
        assertThat(numbers.toSet()).hasSize(callers.size)
        for ((by, number) in callers.zip(numbers)) assertThat(create(by.name).send(by, "k").replay().tree["number"]).isEqualTo(number)

        val secondSession = Caller("session", cookie = loggedIn("mia"))
        assertThat(create("session").send(secondSession, "k").replay().tree["number"]).isEqualTo(numbers[3])
    }

    // Reihenfolge

    @Test
    fun `the project comes before the key`() {
        val nowhere = Caller("nowhere", secret = data.usableToken(s.miaId, emptySet()).second)
        for (keys in listOf(emptyArray(), arrayOf("ä"), arrayOf("k"))) {
            assertThat(create(path = "/api/v1/projects/NOPE/work-items").send(agent, *keys).answer).isEqualTo(404 to "project.notFound")
            assertThat(create().send(nowhere, *keys).answer).isEqualTo(403 to "token.forbidden")
        }
        create().send(agent, "k").fresh()
        run("INSERT INTO project_token_block (project_id, token_id) VALUES ('${s.project.id}', '${miaToken.first}')")
        assertThat(create().send(agent, "k").answer).isEqualTo(403 to "token.forbidden")
        run("UPDATE access_token SET revoked_at = now()")
        assertThat(create().send(agent, "k").answer).isEqualTo(401 to "token.invalid")
    }

    /** Ein fehlender Schlüssel und ein bekannter gehen vor; ein neuer ändert an der bisherigen Reihenfolge nichts. */
    @Test
    fun `the key comes before the right, the revision, the content and the ticket`() {
        val number = s.ticket()
        val hidden = s.hiddenTicket()
        val viewer = Caller("viewer", secret = data.usableToken(s.miaId, null, setOf(VIEW)).second)
        val cases =
            listOf(
                Triple("right", transition(number), viewer) to (403 to "token.forbidden"),
                Triple("revision missing", transition(number, null), agent) to (428 to "request.ifMatchMissing"),
                Triple("revision old", transition(number, "\"77\""), agent) to (412 to "workflow.stateConflict"),
                Triple("content", Write("", ITEMS, """{"nope":1}"""), agent) to (400 to "request.invalid"),
                Triple("hidden ticket", comment(hidden), agent) to (404 to "workItem.notFound"),
                Triple("missing ticket", comment(999), agent) to (404 to "workItem.notFound"),
            )
        val before = rows()
        for ((case, expected) in cases) {
            val (name, write, by) = case
            assertThat(write.send(by).answer).describedAs(name).isEqualTo(REQUIRED)
            assertThat(write.send(by, "k").answer).describedAs(name).isEqualTo(expected)
        }
        assertThat(rows()).isEqualTo(before)

        create().send(agent, "k").fresh()
        for ((case, _) in cases) {
            val (name, write, by) = case
            if (by === agent) assertThat(write.send(by, "k").answer).describedAs(name).isEqualTo(REUSED)
        }
    }

    // Fehlschläge

    @Test
    fun `a call that fails leaves the key free`() {
        val number = s.ticket()
        val failures =
            listOf(
                transition(number, "\"77\"") to 412,
                transition(number, null) to 428,
                transition(number, transition = "finish") to 409,
                transition(number, transition = "nope") to 409,
                transition(999) to 404,
                create("") to 400,
                Write("", ITEMS, """{"typeId":"${UUID.randomUUID()}","title":"x"}""") to 404,
            )
        for (by in listOf(agent, mia)) {
            val before = rows()
            for ((write, status) in failures) {
                val answers = List(2) { write.send(by, "k").answer }
                assertThat(answers[0].first).describedAs("${write.path} ${write.body}: $answers").isEqualTo(status)
                assertThat(answers[1]).isEqualTo(answers[0])
            }
            assertThat(rows()).isEqualTo(before)
        }
        data.agentLimit(s.project.id, AgentLimitMode.READ)
        assertThat(transition(number).send(agent, "k").answer).isEqualTo(403 to "token.forbidden")
        data.agentLimit(s.project.id)
        transition(number).send(agent, "k").fresh(200)
        transition(number).send(agent, "k").replay(200)
    }

    /** Der Fehler kommt, nachdem das Ticket schon geschrieben ist; im Protokoll und in der Datenbank steht der Schlüssel nirgends. */
    @Test
    fun `if the key cannot be stored, the effect is undone, and the key shows up nowhere`(output: CapturedOutput) {
        val secret = "secret-key-4711"
        run(
            """
            CREATE FUNCTION test_fail() RETURNS trigger LANGUAGE plpgsql AS
            'BEGIN RAISE EXCEPTION ''broken on purpose''; END'
            """.trimIndent(),
        )
        run("CREATE TRIGGER test_fail BEFORE INSERT ON idempotency_key FOR EACH ROW EXECUTE FUNCTION test_fail()")
        val before = rows()
        val error =
            try {
                catchThrowable { create().send(agent, secret) }
            } finally {
                run("DROP FUNCTION test_fail() CASCADE")
            }
        assertThat(error).hasStackTraceContaining("broken on purpose")
        assertThat(error.stackTraceToString()).doesNotContain(secret)
        assertThat(rows()).isEqualTo(before)

        create().send(agent, secret).fresh()
        val refusals = listOf(create("anders").send(agent, secret), create().send(agent, secret, secret))
        assertThat(refusals.map { it.status }).containsExactly(422, 400)
        for (answer in refusals) assertThat(answer.json).doesNotContain(secret)
        assertThat(output.all).doesNotContain(secret)
        // PostgreSQL schreibt Bytes als Hexziffern.
        assertThat(rows().toString()).doesNotContain(secret, secret.toByteArray().toHexString())
    }

    /** Mit einer Frist hält die Engine je Ticket eine Prozessinstanz; sie muss mit dem Ticket verschwinden. */
    @Test
    fun `a ticket with a deadline is created once, and a failure leaves no process behind`() {
        val timed = WorkflowTestModels.withTimer(WorkflowTestModels.simple())
        registry.register(timed, BpmnGenerator.toBpmnXml(timed))
        data.workflowBinding(s.epic, timed.definitionId)
        val instances = { count("act_ru_execution WHERE parent_id_ IS NULL") }
        val others = instances()

        val first = create().send(agent, "k").fresh()
        assertThat(count("work_item_workflow WHERE process_instance_id IS NOT NULL")).isEqualTo(1)
        assertThat(instances()).isEqualTo(others + 1)
        assertThat(create().send(agent, "k").replay().tree).isEqualTo(first.tree)
        assertThat(instances()).isEqualTo(others + 1)

        val before = rows()
        run("ALTER TABLE idempotency_key ADD CONSTRAINT test_fail CHECK (false) NOT VALID")
        val error =
            try {
                catchThrowable { create().send(agent, "k2") }
            } finally {
                run("ALTER TABLE idempotency_key DROP CONSTRAINT test_fail")
            }
        assertThat(error).hasStackTraceContaining("test_fail")
        assertThat(rows()).isEqualTo(before)
        assertThat(instances()).isEqualTo(others + 1)

        val second = create().send(agent, "k2").fresh()
        assertThat(second.tree["number"]).isNotEqualTo(first.tree["number"])
        assertThat(create().send(agent, "k2").replay().tree).isEqualTo(second.tree)
        assertThat(instances()).isEqualTo(others + 2)
        assertThat(count("work_item")).isEqualTo(2)
    }

    @Test
    fun `only fingerprint, status and a reference are stored`() {
        create("vertraulich").send(agent, "k").fresh()
        val row = jdbc.sql("SELECT * FROM idempotency_key").query().singleRow()
        assertThat(row.keys)
            .containsExactlyInAnyOrder("owner_kind", "owner_id", "key_hash", "fingerprint", "status", "result", "expires_at")
        assertThat(row["owner_kind"] to row["owner_id"]).isEqualTo("agent" to miaToken.first)
        assertThat(row["status"]).isEqualTo(201)
        assertThat(row["result"]).isEqualTo("1")
    }

    // Heutige Rechte, heutiger Stand

    @Test
    fun `a repeat shows the result as it is today`() {
        val number =
            create()
                .send(agent, "ticket")
                .fresh()
                .tree["number"]
                .longValue()
        call(PATCH, "$ITEMS/$number", s.lea, """{"title":"von Lea"}""", ifMatch = REV1).ok()
        val ticket = create().send(agent, "ticket").replay()
        assertThat(ticket.tree["title"].stringValue() to ticket.etag).isEqualTo("von Lea" to "\"2\"")

        val id = comment(number).send(agent, "comment").fresh().field("id")
        call(PATCH, "$ITEMS/$number/comments/$id", s.mia, """{"body":"bearbeitet"}""", ifMatch = REV1).ok()
        val comment = comment(number).send(agent, "comment").replay()
        assertThat(comment.tree["body"].stringValue() to comment.etag).isEqualTo("bearbeitet" to "\"2\"")

        transition(number).send(agent, "transition").fresh(200)
        transition(number, "\"2\"", "finish").send(mia).fresh(200)
        val state = transition(number).send(agent, "transition").replay(200)
        assertThat(state.tree["status"]["key"].stringValue() to state.etag).isEqualTo("done" to "\"3\"")

        call(DELETE, "$ITEMS/$number/comments/$id", s.lea, ifMatch = "\"2\"").ok(204)
        assertThat(comment(number).send(agent, "comment").answer).isEqualTo(404 to "comment.notFound")
    }

    /** Zum Lesen reicht „ansehen“; das Recht zur Aktion zählt nicht mehr, denn sie geschieht nicht noch einmal. */
    @Test
    fun `a repeat needs the right to see the result, not the right to the action`() {
        val writes = writes().map { it to it.send(agent, it.name).fresh(it.success) }
        data.agentLimit(s.project.id, AgentLimitMode.READ)
        val before = rows()
        for ((write, _) in writes) write.send(agent, write.name).replay(write.success)
        assertThat(create("noch eins").send(agent, "neu").answer).isEqualTo(403 to "token.forbidden")
        assertThat(rows()).isEqualTo(before)

        for (number in 1..count("work_item").toLong()) {
            val etag = get("$ITEMS/$number", s.lea).etag
            call(PUT, "$ITEMS/$number/security-level", s.lea, """{"levelId":"${s.security.levelIds[1]}"}""", ifMatch = etag).ok()
        }
        for ((write, _) in writes) {
            assertThat(write.send(agent, write.name).answer).describedAs(write.name).isEqualTo(404 to "workItem.notFound")
        }
        run("DELETE FROM group_member WHERE user_id = '${s.miaId}'")
        for ((write, _) in writes) {
            assertThat(write.send(agent, write.name).answer).describedAs(write.name).isEqualTo(404 to "project.notFound")
        }
    }

    @Test
    fun `a repeat counts as a use of the token`() {
        create().send(agent, "k").fresh()
        run("DELETE FROM project_token_use")
        create().send(agent, "k").replay()
        assertThat(jdbc.sql("SELECT token_id FROM project_token_use").query(UUID::class.java).list()).containsExactly(miaToken.first)
        run("DELETE FROM project_token_use")
        assertThat(create("anders").send(agent, "k").answer).isEqualTo(REUSED)
        assertThat(count("project_token_use")).isEqualTo(1)
    }

    // Ablauf

    @Test
    fun `a key lasts 24 hours and counts as unknown afterwards, even while its row is still there`() {
        create().send(agent, "k").fresh()
        val expires = jdbc.sql("SELECT expires_at FROM idempotency_key").query(OffsetDateTime::class.java).single()
        assertThat(Duration.between(Instant.now(), expires.toInstant())).isBetween(Duration.ofMinutes(1_438), Duration.ofMinutes(1_441))

        run("UPDATE idempotency_key SET expires_at = now() + interval '20 seconds'")
        create().send(agent, "k").replay()
        run("UPDATE idempotency_key SET expires_at = now()")
        // Ein Fehlschlag räumt nichts weg, und auch eine andere Anfrage darf den Schlüssel jetzt nehmen.
        assertThat(create("").send(agent, "k").status).isEqualTo(400)
        assertThat(count("idempotency_key")).isEqualTo(1)
        val second = create("anders").send(agent, "k").fresh()
        assertThat(second.tree["number"].longValue()).isEqualTo(2)
        assertThat(count("idempotency_key")).isEqualTo(1)
        assertThat(create("anders").send(agent, "k").replay().tree["number"]).isEqualTo(second.tree["number"])
        assertThat(create().send(agent, "k").answer).isEqualTo(REUSED)
    }

    @Test
    fun `each new key removes at most 100 expired rows, the oldest first`() {
        run(
            """
            INSERT INTO idempotency_key (owner_kind, owner_id, key_hash, fingerprint, status, result, expires_at)
            SELECT 'agent', '${miaToken.first}', sha256(CAST(i::text AS bytea)), sha256('x'), 201, i::text,
                   now() + CASE WHEN i <= 150 THEN -interval '1 minute' * i ELSE interval '1 hour' END
              FROM generate_series(1, 155) i
            """.trimIndent(),
        )
        create().send(agent, "k").fresh()
        val left = jdbc.sql("SELECT result FROM idempotency_key WHERE expires_at < now()").query(Int::class.java).list()
        assertThat(left).containsExactlyInAnyOrderElementsOf(1..50)
        assertThat(count("idempotency_key")).isEqualTo(56)

        // Wiederholung und Fehlschlag fügen nichts ein und löschen nichts.
        create().send(agent, "k").replay()
        assertThat(create("").send(agent, "k2").status).isEqualTo(400)
        assertThat(count("idempotency_key")).isEqualTo(56)
        create().send(agent, "k2").fresh()
        assertThat(count("idempotency_key")).isEqualTo(7)
    }

    /** Ein Token, dem „bearbeiten“ reicht, wiederholt seinen Kommentar, ohne je mehr zu sehen als er darf. */
    @Test
    fun `answers to a token name nothing a session would not get`() {
        val editor = Caller("editor", secret = data.usableToken(s.miaId, setOf(s.project.id), setOf(VIEW, EDIT)).second)
        val number = s.ticket()
        val first = comment(number).send(editor, "k").fresh()
        val again = comment(number).send(editor, "k").replay()
        assertThat(again.json).isEqualTo(first.json)
        assertThat(get("$PROJECT/work-items/$number/comments", s.mia).ok().tree[0]).isEqualTo(again.tree)
    }

    private companion object {
        val REQUIRED = 400 to "request.idempotencyKeyRequired"
        val REUSED = 422 to "request.idempotencyKeyReused"
        const val REOPEN = """{"transition":"start_work"}"""
    }
}
