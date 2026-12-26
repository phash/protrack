package org.protrack.web

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.http.TokenAccess
import org.protrack.project.AccessTokensTestBase
import org.protrack.project.PermissionAction.VIEW
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.DriverManager
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

/**
 * Letzte Nutzung je Token und Projekt (Spec S1-7 4.9) gegen einen echten Server mit einer einzigen Verbindung zur Datenbank: Brauchte eine
 * Anfrage zwei zugleich, wartete sie auf sich selbst.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["spring.datasource.hikari.maximum-pool-size=1", "spring.datasource.hikari.connection-timeout=10000"],
)
@Import(TokenUseIT.Failing::class)
class TokenUseIT : AccessTokensTestBase() {
    @RestController
    class Failing {
        @TokenAccess("view")
        @GetMapping("/api/v1/projects/{key}/fails")
        fun fails(
            @PathVariable key: String,
        ): String = error("broken on purpose in $key")
    }

    @LocalServerPort private var port = 0

    private val client = HttpClient.newHttpClient()
    private lateinit var token: Pair<UUID, String>

    @BeforeEach
    fun token() {
        token = data.usableToken(anna.id)
    }

    private fun send(
        path: String,
        method: String = "GET",
        body: String? = null,
        secret: String = token.second,
    ): HttpResponse<String> {
        val request =
            HttpRequest
                .newBuilder(URI("http://127.0.0.1:$port/api/v1$path"))
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer $secret")
                .header("Content-Type", "application/json")
                .method(method, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody())
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun uses(): Map<UUID, Instant> =
        jdbc
            .sql("SELECT token_id, last_used_at FROM project_token_use")
            .query { rs, _ ->
                rs.getObject("token_id", UUID::class.java) to rs.getObject("last_used_at", OffsetDateTime::class.java).toInstant()
            }.list()
            .toMap()

    /** Die Antwort kommt vor dem Schreiben an. */
    private fun awaitUse(isDone: (Instant?) -> Boolean = { it != null }): Instant {
        val deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (!isDone(uses()[token.first])) {
            check(System.nanoTime() < deadline) { "no use recorded" }
            Thread.sleep(10)
        }
        return uses().getValue(token.first)
    }

    /** Wartet, bis eine weitere Anfrage ganz durch ist; danach hätte die vorige geschrieben. */
    private fun settle() {
        repeat(3) { assertThat(send("/me").statusCode()).isEqualTo(200) }
        Thread.sleep(300)
    }

    @Test
    fun `a successful call in a project is recorded, reading and writing`() {
        val type = data.type("task")
        assertThat(send("/projects/PT/work-items").statusCode()).isEqualTo(200)
        assertThat(awaitUse()).isBetween(Instant.now().minusSeconds(30), Instant.now().plusSeconds(30))
        assertThat(tokens.usedIn(project.id).map { it.tokenId }).containsExactly(token.first)

        jdbc.sql("DELETE FROM project_token_use").update()
        val created = send("/projects/PT/work-items", "POST", """{"typeId":"$type","title":"neu"}""")
        assertThat(created.statusCode()).describedAs(created.body()).isEqualTo(201)
        awaitUse()
    }

    @Test
    fun `failures, paths without a project and people leave no trace`() {
        val reader = data.usableToken(anna.id, null, setOf(VIEW)).second
        val outsider = data.usableToken(bert.id).second
        val answers =
            listOf(
                send("/me"),
                send("/projects"),
                send("/projects/PT/work-items/999"),
                send("/projects/PT/work-items?limit=x"),
                send("/projects/PT/fails"),
                send("/projects/PT/members"),
                send("/projects/PT/work-items", "POST", "{}"),
                send("/projects/PT/work-items", "POST", """{"typeId":"${UUID.randomUUID()}","title":"x"}""", reader),
                send("/projects/PT", secret = outsider),
                send("/projects/NOPE"),
            ).map { it.statusCode() }
        assertThat(answers).containsExactly(200, 200, 404, 400, 500, 403, 400, 403, 404, 404)
        settle()
        assertThat(uses()).isEmpty()
    }

    @Test
    fun `at most one write a minute per token and project`() {
        val recent = Instant.now().minusSeconds(40).truncatedTo(java.time.temporal.ChronoUnit.MILLIS)
        data.tokenUse(project.id, token.first, recent)
        val other = data.usableToken(anna.id)
        assertThat(send("/projects/PT").statusCode()).isEqualTo(200)
        assertThat(send("/projects/PT", secret = other.second).statusCode()).isEqualTo(200)
        settle()
        assertThat(uses()[token.first]).isEqualTo(recent)
        assertThat(uses()).containsKey(other.first)

        jdbc.sql("UPDATE project_token_use SET last_used_at = last_used_at - interval '30 seconds'").update()
        assertThat(send("/projects/PT").statusCode()).isEqualTo(200)
        assertThat(awaitUse { it!! > recent }).isAfter(recent.plusSeconds(20))
    }

    @Test
    fun `a failing write changes nothing for the caller`() {
        jdbc.sql("ALTER TABLE project_token_use RENAME TO project_token_use_away").update()
        try {
            repeat(3) { assertThat(send("/projects/PT").statusCode()).isEqualTo(200) }
            settle()
        } finally {
            jdbc.sql("ALTER TABLE project_token_use_away RENAME TO project_token_use").update()
        }
        assertThat(send("/projects/PT").statusCode()).isEqualTo(200)
        awaitUse()
    }

    /** Eine Sperre hält das Schreiben auf, bis es abbricht; die Antwort ist da schon vollständig angekommen. */
    @Test
    fun `the answer does not wait for the write`() {
        val large = "x".repeat(60_000)
        val type = data.type("task")
        assertThat(send("/projects/PT/work-items", "POST", """{"typeId":"$type","title":"a","description":"$large"}""").statusCode())
            .isEqualTo(201)
        awaitUse()
        jdbc.sql("DELETE FROM project_token_use").update()
        DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use { blocker ->
            blocker.autoCommit = false
            blocker.createStatement().use { it.execute("LOCK TABLE project_token_use IN ACCESS EXCLUSIVE MODE") }
            val start = System.nanoTime()
            val answer = send("/projects/PT/work-items/1")
            val took = Duration.ofNanos(System.nanoTime() - start)
            assertThat(answer.statusCode() to answer.body().contains(large)).isEqualTo(200 to true)
            assertThat(took).isLessThan(Duration.ofSeconds(2))
            // Nach Ablauf der Frist gibt das Schreiben seine Verbindung zurück, obwohl die Sperre noch steht.
            assertThat(send("/me").statusCode()).isEqualTo(200)
            blocker.rollback()
        }
        assertThat(uses()).isEmpty()
        assertThat(send("/projects/PT").statusCode()).isEqualTo(200)
        awaitUse()
    }
}
