package org.protrack.platform

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.project.AccessTokensTestBase
import org.protrack.testsupport.LostAnswer
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import tools.jackson.databind.json.JsonMapper
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.Connection
import java.sql.DriverManager
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Gleichzeitige Wiederholungen und Abbrüche (Spec S1-7 4.5) gegen einen echten Server mit nur zwei Verbindungen zur Datenbank: Eine hält
 * der laufende Aufruf; wartete auch nur eine Wiederholung in der Datenbank, stünde der Server still. Der Test selbst nimmt eigene.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["spring.datasource.hikari.maximum-pool-size=2", "spring.datasource.hikari.connection-timeout=8000"],
)
@Import(LostAnswer::class)
class IdempotencyConcurrencyIT : AccessTokensTestBase() {
    @LocalServerPort private var port = 0

    private val mapper = JsonMapper()
    private val client = HttpClient.newHttpClient()
    private lateinit var secret: String
    private lateinit var body: String

    @BeforeEach
    fun ticket() {
        secret = data.usableToken(anna.id).second
        body = """{"typeId":"${data.type("task")}","title":"neu"}"""
        // Erst mit dem ersten Ticket gibt es den Zähler, an dem die Tests einen Aufruf anhalten.
        assertThat(create("first").statusCode()).isEqualTo(201)
    }

    private fun <T> connection(block: (Connection) -> T): T =
        DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use(block)

    private fun send(
        path: String,
        body: String? = null,
        key: String? = null,
        ifMatch: String? = null,
        by: String = secret,
        losesAnswer: Boolean = false,
    ): HttpResponse<String> {
        val request =
            HttpRequest
                .newBuilder(URI("http://127.0.0.1:$port/api/v1$path"))
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer $by")
                .header("Content-Type", "application/json")
        key?.let { request.header("Idempotency-Key", it) }
        ifMatch?.let { request.header("If-Match", it) }
        if (losesAnswer) request.header(LostAnswer.HEADER, "1")
        if (body != null) request.POST(HttpRequest.BodyPublishers.ofString(body))
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun create(
        key: String,
        losesAnswer: Boolean = false,
    ) = send(ITEMS, body, key, losesAnswer = losesAnswer)

    private fun HttpResponse<String>.header(name: String): String? = headers().firstValue(name).orElse(null)

    private val HttpResponse<String>.isReplay get() = header("Idempotency-Replayed") == "true"

    private fun HttpResponse<String>.text(field: String) = mapper.readTree(body())[field].asString()

    private fun Connection.number(sql: String): Int =
        createStatement().use { statement ->
            statement.executeQuery(sql).use {
                it.next()
                it.getInt(1)
            }
        }

    private fun Connection.sql(sql: String) = createStatement().use { it.execute(sql) }

    private fun count(table: String) = connection { it.number("SELECT count(*) FROM $table") }

    private fun await(
        what: String,
        isDone: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (!isDone()) {
            check(System.nanoTime() < deadline) { "$what did not happen" }
            Thread.sleep(10)
        }
    }

    /** Hält [call] im Dienst an, an der Zeile des Zählers und damit nach dem Griff auf den Schlüssel, solange [beside] läuft. */
    private fun <T> stopped(
        call: () -> T,
        beside: (pid: Int) -> Unit,
    ): T =
        Executors.newSingleThreadExecutor().use { pool ->
            connection { blocker ->
                blocker.autoCommit = false
                blocker.sql("SELECT * FROM work_item_number_seq FOR UPDATE")
                val me = blocker.number("SELECT pg_backend_pid()")
                val waiting = "SELECT coalesce(min(pid), 0) FROM pg_stat_activity WHERE $me = ANY (pg_blocking_pids(pid))"
                val running = pool.submit(Callable(call))
                connection { watch ->
                    await("waiting") { watch.number(waiting) > 0 }
                    beside(watch.number(waiting))
                }
                blocker.rollback()
                running.get(20, TimeUnit.SECONDS)
            }
        }

    private fun <T> atOnce(calls: List<() -> T>): List<T> {
        val start = CountDownLatch(1)
        return Executors.newFixedThreadPool(calls.size).use { pool ->
            val running = calls.map { pool.submit(Callable { start.await().let { _ -> it() } }) }
            start.countDown()
            running.map { it.get(60, TimeUnit.SECONDS) }
        }
    }

    @Test
    fun `ten repeats beside a running call are refused at once and hold nothing up`() {
        val first =
            stopped({ create("k") }) {
                val start = System.nanoTime()
                val repeats = atOnce(List(10) { { create("k") } })
                assertThat(repeats.map { it.statusCode() to it.text("key") }).containsOnly(409 to "request.idempotencyKeyInProgress")
                assertThat(repeats.map { it.header("Retry-After") }).containsOnly("1")
                // Auch wer unter dem Schlüssel etwas anderes will, wartet nicht; andere Anfragen gehen weiter.
                assertThat(send(ITEMS, """{"title":"anders"}""", "k").statusCode()).isEqualTo(409)
                assertThat(send(ITEMS).statusCode()).isEqualTo(200)
                assertThat(send("$ITEMS/1/comments", """{"body":"x"}""", "other").statusCode()).isEqualTo(201)
                assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5))
            }
        assertThat(first.statusCode() to first.isReplay).isEqualTo(201 to false)
        val again = create("k")
        assertThat(Triple(again.statusCode(), again.isReplay, again.text("id"))).isEqualTo(Triple(201, true, first.text("id")))
        assertThat(count("work_item")).isEqualTo(2)
    }

    /** Kommentar statt Ticket, denn ein zweites Ticket wartete am Zähler des Projekts, gleich mit welchem Schlüssel. */
    @Test
    fun `another token of the same account is not held up by the same key`() {
        val sibling = data.usableToken(anna.id).second
        val first =
            stopped({ create("k") }) {
                val start = System.nanoTime()
                val answer = send("$ITEMS/1/comments", """{"body":"x"}""", "k", by = sibling)
                assertThat(answer.statusCode() to answer.isReplay).describedAs(answer.body()).isEqualTo(201 to false)
                assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5))
            }
        assertThat(first.statusCode() to first.isReplay).isEqualTo(201 to false)
        assertThat(count("work_item") to count("work_item_comment")).isEqualTo(2 to 1)
        assertThat(count("idempotency_key WHERE key_hash = sha256('k')")).isEqualTo(2)
    }

    @Test
    fun `ten simultaneous calls with one key have one effect`() {
        repeat(10) { round ->
            fun call(): HttpResponse<String> {
                while (true) {
                    val answer = create("k$round")
                    if (answer.statusCode() != 409) return answer
                    Thread.sleep(5)
                }
            }
            val answers = atOnce(List(10) { ::call })
            assertThat(answers.map { it.statusCode() }).containsOnly(201)
            assertThat(answers.map { it.text("id") }.toSet()).hasSize(1)
            assertThat(answers.count { !it.isReplay }).isEqualTo(1)
            assertThat(count("work_item")).isEqualTo(round + 2)
        }
    }

    @Test
    fun `a call that dies before the commit leaves nothing and the key is free`() {
        val broken = stopped({ create("k") }) { pid -> connection { it.number("SELECT pg_terminate_backend($pid)::int") } }
        assertThat(broken.statusCode()).isEqualTo(500)
        assertThat(count("work_item") to count("idempotency_key")).isEqualTo(1 to 1)
        val again = create("k")
        assertThat(again.statusCode() to again.isReplay).describedAs(again.body()).isEqualTo(201 to false)
        assertThat(count("work_item")).isEqualTo(2)
    }

    /** Ginge die Antwort vor dem Commit hinaus, bekäme der Aufrufer hier ein Ticket, das es nicht gibt. */
    @Test
    fun `the answer waits for the commit`() {
        connection { c ->
            c.sql("CREATE FUNCTION test_commit() RETURNS trigger LANGUAGE plpgsql AS 'BEGIN RAISE EXCEPTION ''no commit''; END'")
            c.sql(
                "CREATE CONSTRAINT TRIGGER test_commit AFTER INSERT ON work_item DEFERRABLE INITIALLY DEFERRED " +
                    "FOR EACH ROW EXECUTE FUNCTION test_commit()",
            )
        }
        try {
            assertThat(create("k").statusCode()).isEqualTo(500)
        } finally {
            connection { it.sql("DROP FUNCTION test_commit() CASCADE") }
        }
        assertThat(count("work_item") to count("idempotency_key")).isEqualTo(1 to 1)
        val again = create("k")
        assertThat(again.statusCode() to again.isReplay).isEqualTo(201 to false)
    }

    @Test
    fun `a call whose answer is lost after the commit is answered by its repeat`() {
        assertThat(create("k", losesAnswer = true).statusCode()).isEqualTo(500)
        assertThat(count("work_item")).isEqualTo(2)
        val again = create("k")
        assertThat(Triple(again.statusCode(), again.isReplay, again.text("number"))).isEqualTo(Triple(201, true, "2"))

        sendAndHangUp("$ITEMS/2/workflow/transitions", TRANSITION, "t", "\"1\"")
        await("transition") { connection { it.number("SELECT count(*) FROM idempotency_key WHERE status = 200") } == 1 }
        val transition = send("$ITEMS/2/workflow/transitions", TRANSITION, "t", "\"1\"")
        assertThat(transition.statusCode() to transition.isReplay).describedAs(transition.body()).isEqualTo(200 to true)
        assertThat(transition.header("ETag")).isEqualTo("\"2\"")
        assertThat(count("work_item")).isEqualTo(2)
        assertThat(count("activity WHERE field = 'status'")).isEqualTo(1)
    }

    /** Schließt die Verbindung, sobald die Anfrage draußen ist. */
    private fun sendAndHangUp(
        path: String,
        body: String,
        key: String,
        ifMatch: String,
    ) = Socket("127.0.0.1", port).use { socket ->
        val lines =
            listOf(
                "POST /api/v1$path HTTP/1.1",
                "Host: localhost",
                "Authorization: Bearer $secret",
                "Content-Type: application/json",
                "Content-Length: ${body.length}",
                "Idempotency-Key: $key",
                "If-Match: $ifMatch",
            )
        socket.getOutputStream().write((lines.joinToString("\r\n") + "\r\n\r\n" + body).toByteArray())
        socket.getOutputStream().flush()
    }

    private fun comment(key: String) = send("$ITEMS/1/comments", """{"body":"x"}""", key)

    /** Kommentare, denn neue Tickets warten schon am Zähler des Projekts aufeinander. */
    @Test
    fun `calls that reuse expired keys at once do not lock each other up`() {
        val keys = List(8) { "k$it" }
        repeat(25) {
            connection { it.sql("UPDATE idempotency_key SET expires_at = now() - interval '1 second'") }
            val answers = atOnce(keys.shuffled().map { { comment(it) } })
            assertThat(answers.map { it.statusCode() to it.isReplay }).containsOnly(201 to false)
        }
        assertThat(count("work_item_comment")).isEqualTo(200)
        assertThat(count("idempotency_key")).isEqualTo(8)
    }

    /**
     * Der erste löscht die 100 ältesten Zeilen, darunter die des zweiten, und hält sie; der zweite die nächsten 100. Schriebe jeder seine
     * eigene Zeile erst nach dem Löschen, wartete dann einer auf den anderen.
     */
    @Test
    fun `two calls that remove each other's expired rows both succeed`() {
        listOf("a", "b").forEach { assertThat(comment(it).statusCode()).isEqualTo(201) }
        connection {
            it.sql(
                "INSERT INTO idempotency_key (owner_kind, owner_id, key_hash, fingerprint, status, result, expires_at) " +
                    "SELECT owner_kind, owner_id, sha256(CAST(i::text AS bytea)), fingerprint, 201, '1', now() - interval '1 minute' * i " +
                    "FROM idempotency_key, generate_series(1, 200) i WHERE key_hash = sha256('a')",
            )
            it.sql("UPDATE idempotency_key SET expires_at = now() - interval '50 minutes' WHERE key_hash = sha256('a')")
            it.sql("UPDATE idempotency_key SET expires_at = now() - interval '1 day' WHERE key_hash = sha256('b')")
            it.sql("CREATE FUNCTION test_pause() RETURNS trigger LANGUAGE plpgsql AS 'BEGIN PERFORM pg_sleep(1); RETURN NULL; END'")
            it.sql("CREATE TRIGGER test_pause AFTER DELETE ON idempotency_key FOR EACH STATEMENT EXECUTE FUNCTION test_pause()")
        }
        try {
            Executors.newFixedThreadPool(2).use { pool ->
                val first = pool.submit(Callable { comment("a") })
                connection { c -> await("pause") { c.number("SELECT count(*) FROM pg_stat_activity WHERE wait_event = 'PgSleep'") == 1 } }
                val second = pool.submit(Callable { comment("b") })
                assertThat(listOf(first, second).map { it.get(20, TimeUnit.SECONDS).statusCode() }).containsExactly(201, 201)
            }
        } finally {
            connection { it.sql("DROP FUNCTION test_pause() CASCADE") }
        }
    }

    @Test
    fun `expired rows someone else holds are left alone`() {
        connection { c ->
            c.sql("UPDATE idempotency_key SET expires_at = now() - interval '1 hour'")
            c.autoCommit = false
            c.sql("SELECT * FROM idempotency_key FOR UPDATE")
            val start = System.nanoTime()
            assertThat(create("k").statusCode()).isEqualTo(201)
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5))
            c.rollback()
        }
        assertThat(count("idempotency_key")).isEqualTo(2)
        assertThat(create("next").statusCode()).isEqualTo(201)
        assertThat(count("idempotency_key")).isEqualTo(2)
    }

    /** Die letzte Sicherung, falls jemand am Griff auf den Schlüssel vorbei schreibt. */
    @Test
    fun `a row that appears during the call wins and the effect is undone`() {
        val refused =
            stopped({ create("k") }) {
                connection {
                    it.sql(
                        "INSERT INTO idempotency_key (owner_kind, owner_id, key_hash, fingerprint, status, result, expires_at) " +
                            "SELECT owner_kind, owner_id, sha256('k'), fingerprint, 201, '1', expires_at FROM idempotency_key",
                    )
                }
            }
        assertThat(refused.statusCode() to refused.text("key")).isEqualTo(409 to "request.idempotencyKeyInProgress")
        assertThat(count("work_item")).isEqualTo(1)
    }

    private companion object {
        const val ITEMS = "/projects/PT/work-items"
        const val TRANSITION = """{"transition":"start_work"}"""
    }
}
