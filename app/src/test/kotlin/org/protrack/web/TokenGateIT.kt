package org.protrack.web

import jakarta.servlet.http.HttpServletRequest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.protrack.common.http.TokenAccess
import org.protrack.identity.AccountStatus
import org.protrack.identity.CurrentAccount
import org.protrack.identity.http.loginJson
import org.protrack.project.AccessTokensTestBase
import org.protrack.project.CurrentActor
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.web.HttpRequestHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.function.RouterFunction
import org.springframework.web.servlet.function.RouterFunctions
import org.springframework.web.servlet.function.ServerResponse
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import tools.jackson.databind.JsonNode
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Keine Meldung nennt den Klartext eines Tokens, auch wenn ein Test scheitert.
 *
 * Anmeldung mit Token und das Tor vor den Endpunkten (Spec S1-7 4.3, 4.4). Gegen einen echten Server: Kopfzeilen, Fehlerpfad und ungelesene
 * Körper verhalten sich in MockMvc anders. Die fachlichen Endpunkte prüfen [TokenAttackIT] und [TokenApiIT]; hier gibt es eigene.
 */
@ExtendWith(OutputCaptureExtension::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TokenGateIT.Probe::class, TokenGateIT.MarkedAdministration::class, TokenGateIT.OtherMappings::class)
class TokenGateIT : AccessTokensTestBase() {
    @RestController
    @RequestMapping("/api/v1/probe")
    class Probe(
        private val currentActor: CurrentActor,
        private val currentAccount: CurrentAccount,
    ) {
        val entered = CountDownLatch(1)
        val goOn = CountDownLatch(1)

        private fun who() = currentActor.require().let { "${it.kind} ${it.principalId} ${it.tokenId}" }

        @TokenAccess("view")
        @GetMapping("/open", produces = ["application/json"])
        fun open() = mapOf("who" to who(), "admin" to currentActor.caller().isAdmin)

        @TokenAccess("create")
        @PostMapping("/open", consumes = ["application/json"])
        fun create(
            @RequestBody body: JsonNode,
        ) = mapOf("read" to body)

        @PutMapping("/open", consumes = ["application/json"], produces = ["application/json"])
        fun unmarked() = "reached"

        @TokenAccess("administer")
        @GetMapping("/blocked-action")
        fun blockedAction() = "reached"

        @TokenAccess("no_such_action")
        @GetMapping("/unknown-action")
        fun unknownAction() = "reached"

        @TokenAccess("view")
        @GetMapping("/account")
        fun account() = currentAccount.require().login

        @TokenAccess("view")
        @GetMapping("/session")
        fun session(request: HttpServletRequest) = "session:${request.getSession(false) != null}:${request.requestedSessionId}"

        @TokenAccess("view")
        @GetMapping("/new-session")
        fun newSession(request: HttpServletRequest): String = request.getSession(true).id

        @TokenAccess("view")
        @GetMapping("/fails")
        fun fails(): String = error("broken on purpose")

        @TokenAccess("view")
        @GetMapping("/needs-header")
        fun needsHeader(
            @RequestHeader("X-Needed") value: String,
        ) = value

        @TokenAccess("view")
        @GetMapping("/needs-parameter", params = ["a"])
        fun needsParameter() = "reached"

        @TokenAccess("view")
        @GetMapping("/conflict")
        fun conflict(): String = throw ResponseStatusException(HttpStatus.CONFLICT, "broken on purpose")

        @TokenAccess("view")
        @GetMapping("/unavailable")
        fun unavailable(): String = throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "broken on purpose")

        @TokenAccess("view")
        @GetMapping("/later")
        fun later() = Callable { "later" }

        @TokenAccess("view")
        @GetMapping("/later-actor")
        fun laterActor(): Callable<String> = Callable { who() }

        @GetMapping("/waits")
        fun waits() =
            Callable {
                entered.countDown()
                check(goOn.await(20, TimeUnit.SECONDS))
                "waited"
            }
    }

    @RestController
    class MarkedAdministration {
        @TokenAccess("view")
        @GetMapping("/api/v1/admin/probe")
        fun marked() = "reached"
    }

    /** Handler, die nicht über die Konfiguration von Spring MVC entstehen. */
    @TestConfiguration(proxyBeanMethods = false)
    class OtherMappings {
        @Bean
        fun extraMapping() =
            SimpleUrlHandlerMapping(mapOf("/extra" to HttpRequestHandler { _, response -> response.writer.write("reached") }), 0)

        @Bean
        fun extraFunction(): RouterFunction<ServerResponse> =
            RouterFunctions.route().GET("/extra-function") { ServerResponse.ok().body("reached") }.build()
    }

    @LocalServerPort private var port = 0

    @Autowired lateinit var mappings: List<RequestMappingHandlerMapping>

    @Autowired lateinit var probe: Probe

    private lateinit var tokenId: UUID
    private lateinit var secret: String

    @BeforeEach
    fun token() {
        val created = tokens.create(caller(anna), everything)
        tokenId = created.token.id
        secret = created.secret
    }

    private class Answer(
        raw: String,
    ) {
        val status = raw.substringAfter(' ').take(3).toInt()
        private val head = raw.substringBefore("\r\n\r\n").lines().drop(1)
        val body = raw.substringAfter("\r\n\r\n")
        val key = Regex("\"key\":\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        val cause = Regex("\"cause\":\"([^\"]+)\"").find(body)?.groupValues?.get(1)

        fun header(name: String) =
            head.filter { it.substringBefore(':').equals(name, ignoreCase = true) }.map { it.substringAfter(':').trim() }

        val cookies get() = header("Set-Cookie")
        val outcome get() = Triple(status, key, cause)
    }

    private fun send(
        method: String,
        path: String,
        vararg headers: String,
        body: String? = null,
    ): Answer =
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 20_000
            val lines = listOf("$method $path HTTP/1.1", "Host: x", "Connection: close") + headers
            val length = body?.let { listOf("Content-Type: application/json", "Content-Length: ${it.toByteArray().size}") }.orEmpty()
            socket.getOutputStream().write(((lines + length).joinToString("\r\n") + "\r\n\r\n" + body.orEmpty()).toByteArray())
            Answer(socket.getInputStream().readAllBytes().decodeToString())
        }

    private val bearer get() = "Authorization: Bearer $secret"

    private fun login(name: String): String {
        val xsrf = xsrf()
        val answer = send("POST", "/api/v1/session", xsrf.first, xsrf.second, body = loginJson(name, PASSWORD))
        assertThat(answer.status).isEqualTo(200)
        return "Cookie: SESSION=" + cookie(answer, "SESSION")
    }

    private fun xsrf(): Pair<String, String> =
        cookie(send("GET", "/api/v1/session"), "XSRF-TOKEN").let { "Cookie: XSRF-TOKEN=$it" to "X-XSRF-TOKEN: $it" }

    private fun cookie(
        answer: Answer,
        name: String,
    ) = answer.cookies
        .last { it.startsWith("$name=") && !it.startsWith("$name=;") }
        .substringAfter('=')
        .substringBefore(';')

    private fun sessionRows(): List<Map<String, Any?>> =
        jdbc.sql("SELECT session_id, last_access_time, expiry_time FROM spring_session ORDER BY session_id").query().listOfRows()

    private val forbidden = Triple(403, "token.forbidden", "token")

    @Test
    fun `a token acts as an agent for its human, never as an administrator`() {
        jdbc.sql("UPDATE app_user SET is_admin = true WHERE id = :id").param("id", anna.id).update()

        val answer = send("GET", "/api/v1/probe/open", bearer)

        assertThat(answer.status).isEqualTo(200)
        assertThat(answer.body).contains("AGENT ${anna.id} $tokenId").contains("\"admin\":false")
    }

    @Test
    fun `the principal of a token is not an account`() {
        assertThat(send("GET", "/api/v1/probe/account", bearer).key).isEqualTo("auth.required")
    }

    @Test
    fun `the scheme is case-insensitive and several spaces are allowed, as in RFC 9110`() {
        val valid =
            listOf(
                "Authorization: Bearer _",
                "authorization: bearer _",
                "AUTHORIZATION: BEARER _",
                "Authorization:Bearer _",
                "Authorization: Bearer    _",
                "Authorization:   Bearer _   ",
            )
        for (form in valid) {
            assertThat(send("GET", "/api/v1/probe/open", form.replace("_", secret)).status).describedAs(form).isEqualTo(200)
        }
    }

    @Test
    fun `every other form of the header is refused and the session never counts instead`() {
        val session = login("admin")
        val invalid =
            mapOf(
                "empty" to listOf("Authorization:"),
                "only spaces" to listOf("Authorization:    "),
                "scheme only" to listOf("Authorization: Bearer"),
                "scheme and space" to listOf("Authorization: Bearer "),
                "no scheme" to listOf("Authorization: $secret"),
                "basic" to listOf("Authorization: Basic YWRtaW46YWRtaW4="),
                "basic with the token" to listOf("Authorization: Basic $secret"),
                "other scheme" to listOf("Authorization: Token $secret"),
                "no space" to listOf("Authorization: Bearer$secret"),
                "tab" to listOf("Authorization: Bearer\t$secret"),
                "equals" to listOf("Authorization: Bearer=$secret"),
                "quoted" to listOf("Authorization: Bearer \"$secret\""),
                "two values" to listOf("Authorization: Bearer $secret $secret"),
                "list" to listOf("Authorization: Bearer $secret, Bearer $secret"),
                "trailing comma" to listOf("Authorization: Bearer $secret,"),
                "two valid headers" to listOf(bearer, bearer),
                "valid and basic" to listOf(bearer, "Authorization: Basic YTpi"),
                "valid and empty" to listOf(bearer, "Authorization:"),
                "too short" to listOf("Authorization: Bearer ${secret.dropLast(1)}"),
                "one too long" to listOf("Authorization: Bearer ${secret}A"),
                "over-long" to listOf("Authorization: Bearer ptk_${"A".repeat(7000)}"),
                "other prefix" to listOf("Authorization: Bearer ${secret.replace("ptk_", "PTK_")}"),
                "unknown" to listOf("Authorization: Bearer ptk_${"A".repeat(43)}"),
                "not ASCII" to listOf("Authorization: Bearer ptk_${"ä".repeat(43)}"),
            )
        val bodies =
            invalid.map { (name, headers) ->
                val answer = send("GET", "/api/v1/probe/open", session, *headers.toTypedArray())
                assertThat(answer.status to answer.key).describedAs(name).isEqualTo(401 to "token.invalid")
                assertThat(answer.header("WWW-Authenticate")).describedAs(name).containsExactly("Bearer")
                assertThat(answer.header("Content-Type")).describedAs(name).allMatch { it.startsWith("application/problem+json") }
                assertThat(answer.cookies).describedAs(name).isEmpty()
                answer.body
            }
        assertThat(bodies.toSet()).hasSize(1)
        assertThat(send("GET", "/api/v1/probe/open", session).status).isEqualTo(200)
    }

    /** Über der Grenze von Tomcat für alle Kopfzeilen (8 KiB) kommt die Anfrage gar nicht erst an. */
    @Test
    fun `a header beyond the limit of the server is refused before the application`() {
        assertThat(send("GET", "/api/v1/probe/open", "Authorization: Bearer ${"A".repeat(20_000)}").status).isIn(400, 431)
    }

    /** Eine Zeile, die Tomcat nicht versteht, schreibt es samt Inhalt auf INFO ins Protokoll, je Server nur beim ersten Mal. */
    @Test
    fun `a malformed header line reaches neither the log nor the answer`(output: CapturedOutput) {
        for (line in listOf(
            "Authorization : Bearer $secret",
            "Authorization: Bearer $secret\u0001",
            "Authorization: Bearer $secret\u0000",
        )) {
            val answer = send("GET", "/api/v1/probe/open", line)
            assertThat(answer.status).isIn(400, 401)
            assertThat(secret in answer.body).isFalse()
        }
        assertThat(secret in output.all).isFalse()
        val parser = LoggerFactory.getLogger("org.apache.coyote.http11.Http11Processor")
        assertThat(parser.isInfoEnabled).isFalse()
    }

    @Test
    fun `revoked, expired and locked look like unknown`() {
        val unknown = send("GET", "/api/v1/probe/open", "Authorization: Bearer ptk_${"A".repeat(43)}")
        val expired = tokens.create(caller(anna), everything).also { expire(it.token.id) }.secret
        val revoked = tokens.create(caller(anna), everything).also { tokens.revoke(caller(anna), it.token.id) }.secret
        accounts.update(anna.id, null, AccountStatus.LOCKED, null)

        for (dead in listOf(expired, revoked, secret)) {
            val answer = send("GET", "/api/v1/probe/open", "Authorization: Bearer $dead")
            assertThat(answer.status to answer.body).isEqualTo(401 to unknown.body)
        }
    }

    @Test
    fun `a session beside the token is neither read nor extended, and none is created`() {
        val session = login("admin")
        jdbc.sql("UPDATE spring_session SET last_access_time = last_access_time - 60000").update()
        val before = sessionRows()

        val open = send("GET", "/api/v1/probe/open", session, bearer)
        assertThat(open.body).contains("AGENT ${anna.id}")
        val closed = send("GET", "/api/v1/session", session, bearer)
        assertThat(closed.outcome).isEqualTo(forbidden)
        assertThat(send("GET", "/api/v1/probe/session", session, bearer).body).contains("session:false:null")
        assertThat(send("GET", "/api/v1/probe/new-session", session, bearer).status).isNotEqualTo(200)

        assertThat(open.cookies + closed.cookies).isEmpty()
        assertThat(sessionRows()).isEqualTo(before)
    }

    @Test
    fun `there is no login, logout or open path with a token`() {
        val session = login("admin")
        val before = sessionRows()
        val requests =
            listOf(
                Triple("POST", "/api/v1/session", loginJson("anna", PASSWORD)),
                Triple("DELETE", "/api/v1/session", null),
                Triple("GET", "/api/v1/session", null),
                Triple("PUT", "/api/v1/session/password", "{}"),
                Triple("GET", "/api/v1/password-links/x", null),
                Triple("POST", "/api/v1/password-links/x", "{}"),
            )
        for ((method, path, body) in requests) {
            val name = "$method $path"
            assertThat(send(method, path, session, bearer, body = body).outcome).describedAs(name).isEqualTo(forbidden)
            assertThat(send(method, path, session, "Authorization: Bearer x", body = body).key).describedAs(name).isEqualTo("token.invalid")
        }
        assertThat(sessionRows()).isEqualTo(before)
    }

    @Test
    fun `an open endpoint needs no CSRF token`() {
        assertThat(send("POST", "/api/v1/probe/open", bearer, body = """{"a":1}""").status).isEqualTo(200)
        assertThat(send("POST", "/api/v1/probe/open", login("anna"), body = """{"a":1}""").status).isEqualTo(403)
    }

    @Test
    fun `every real endpoint is closed`() {
        val real = endpoints(mappings).filterNot { "/probe" in it.path || it.action != null }
        assertThat(real).hasSizeGreaterThan(80)
        for (endpoint in real) {
            val method = endpoint.method.replace("ANY", "GET")
            val path = endpoint.path.replace(Regex("\\{[^}]+}"), "1")
            assertThat(send(method, path, bearer).outcome).describedAs(endpoint.line).isEqualTo(forbidden)
        }
    }

    @Test
    fun `a new endpoint shows up in the list, marked or not`() {
        val new = endpoints(mappings).map { it.line } - checkedInEndpoints().toSet()

        assertThat(new).contains(
            "GET /api/v1/probe/open view Probe.open produces=application/json",
            "PUT /api/v1/probe/open closed Probe.unmarked consumes=application/json produces=application/json",
            "GET /api/v1/probe/needs-parameter view Probe.needsParameter params=a",
            "GET /api/v1/admin/probe view MarkedAdministration.marked",
        )
        assertThat(new).allMatch { "/probe" in it }
    }

    @Test
    fun `everything that is not a marked endpoint is closed`() {
        val closed =
            listOf(
                "PUT" to "/api/v1/probe/open",
                "GET" to "/api/v1/probe/waits",
                "GET" to "/api/v1/probe/blocked-action",
                "GET" to "/api/v1/probe/unknown-action",
                // Auch gekennzeichnet nie.
                "GET" to "/api/v1/admin/probe",
                "GET" to "/api/v1/admin/no-such-path",
                "GET" to "/api/v1/no-such-path",
                "GET" to "/no-such-path",
                "GET" to "/",
                "GET" to "/index.html",
                "GET" to "/favicon.ico",
                "GET" to "/error",
                "GET" to "/extra",
                "GET" to "/extra-function",
                // Methode, die es am Pfad nicht gibt.
                "DELETE" to "/api/v1/probe/open",
                "PATCH" to "/api/v1/projects",
                "OPTIONS" to "/api/v1/probe/open",
            )
        for ((method, path) in closed) {
            val answer = send(method, path, bearer)
            assertThat(answer.outcome).describedAs("$method $path").isEqualTo(forbidden)
            // Bei OPTIONS ergänzt Spring immer dieselbe Liste aller Methoden, gleich was es am Pfad gibt.
            if (method != "OPTIONS") assertThat(answer.header("Allow")).describedAs("$method $path").isEmpty()
        }
        assertThat(send("HEAD", "/api/v1/tokens", bearer).status).isEqualTo(403)
        assertThat(send("HEAD", "/api/v1/probe/open", bearer).status).isEqualTo(200)
        val preflight = arrayOf("Origin: http://a", "Access-Control-Request-Method: GET")
        assertThat(send("OPTIONS", "/api/v1/probe/open", bearer, *preflight).status).isEqualTo(403)
    }

    @Test
    fun `wrong media types are named only at an open endpoint`() {
        assertThat(send("GET", "/api/v1/probe/open", bearer, "Accept: text/plain").status).isEqualTo(406)
        val text = arrayOf("Content-Type: text/plain", "Content-Length: 0")
        assertThat(send("POST", "/api/v1/probe/open", bearer, *text).status).isEqualTo(415)
        assertThat(send("PUT", "/api/v1/probe/open", bearer, *text).outcome).isEqualTo(forbidden)
        assertThat(send("PUT", "/api/v1/probe/open", bearer, "Accept: text/plain", body = "{}").outcome).isEqualTo(forbidden)
    }

    /** Die Kopfzeilen kündigen einen Körper an, der nie kommt: Wer ihn liest, antwortet nicht. */
    @Test
    fun `a closed endpoint refuses before it reads the body`() {
        val types = listOf("application/json", "application/x-www-form-urlencoded", "multipart/form-data; boundary=x")
        for (method in listOf("PUT", "DELETE", "POST")) {
            for (type in types) {
                Socket("127.0.0.1", port).use { socket ->
                    socket.soTimeout = 5_000
                    val head = listOf("$method /api/v1/session HTTP/1.1", "Host: x", bearer, "Content-Type: $type", "Content-Length: 1000")
                    socket.getOutputStream().write((head.joinToString("\r\n") + "\r\n\r\n").toByteArray())
                    val status = runCatching { socket.getInputStream().bufferedReader().readLine() }.getOrElse { "$it" }
                    assertThat(status).describedAs("$method $type").startsWith("HTTP/1.1 403")
                }
            }
        }
    }

    private val serverError = Triple(500, "server.error", null)

    /** Ein Agent soll einen Fehler des Servers oder seiner Anfrage nicht für ein fehlendes Recht halten. */
    @Test
    fun `an error at an open endpoint keeps its meaning and tells no details`() {
        val expected =
            mapOf(
                "/fails" to serverError,
                "/unavailable" to serverError,
                "/needs-header" to Triple(400, "request.invalid", null),
                "/needs-parameter" to Triple(400, "request.invalid", null),
                "/conflict" to Triple(409, "request.invalid", null),
            )
        for ((path, outcome) in expected) {
            val answer = send("GET", "/api/v1/probe$path", bearer)
            assertThat(answer.outcome).describedAs(path).isEqualTo(outcome)
            assertThat(answer.header("Content-Type")).describedAs(path).allMatch { it.startsWith("application/problem+json") }
            assertThat(answer.body)
                .describedAs(path)
                .doesNotContain("purpose")
                .doesNotContain("timestamp")
                .doesNotContain("/probe")
        }
        assertThat(send("GET", "/api/v1/probe/fails", login("anna")).status).isEqualTo(500)
    }

    /** Von der Firewall abgelehnt, also ohne Filterkette: Der Token wird erst im Fehlerpfad geprüft. */
    @Test
    fun `an error before any open endpoint stays closed`() {
        assertThat(send("GET", "/api//v1/probe/open", bearer).outcome).isEqualTo(forbidden)
        assertThat(send("GET", "/api//v1/probe/open", "Authorization: Bearer x").key).isEqualTo("token.invalid")
    }

    /** Auch wenn die Datenbank noch im Fehlerpfad fehlt, wo der Token ein zweites Mal geprüft würde. */
    @Test
    fun `a failing database is a server error and not an invalid token`() {
        val header = bearer
        jdbc.sql("ALTER TABLE access_token RENAME TO access_token_away").update()
        try {
            for (path in listOf("/api/v1/probe/open", "/api/v1/projects")) {
                assertThat(send("GET", path, header).outcome).describedAs(path).isEqualTo(serverError)
            }
        } finally {
            jdbc.sql("ALTER TABLE access_token_away RENAME TO access_token").update()
        }
        assertThat(send("GET", "/api/v1/probe/open", header).status).isEqualTo(200)
    }

    /** Solche Bytes weist die Firewall von Spring Security ab, auch noch im Fehlerpfad; darum hat die Antwort keinen Körper. */
    @Test
    fun `a control byte in the header is refused by the firewall without a body`() {
        val answer = send("GET", "/api/v1/probe/open", "Authorization: Bearer \u0081")
        assertThat(answer.status to answer.body).isEqualTo(400 to "")
    }

    @Test
    fun `an answer that comes later passes both chains`() {
        assertThat(send("GET", "/api/v1/probe/later", bearer).body).contains("later")
        assertThat(send("GET", "/api/v1/probe/later-actor", bearer).body).contains("AGENT ${anna.id} $tokenId")

        val session = login("anna")
        val waiting = Callable { send("GET", "/api/v1/probe/waits", session) }
        Executors.newSingleThreadExecutor().use { executor ->
            val answer = executor.submit(waiting)
            assertThat(probe.entered.await(20, TimeUnit.SECONDS)).isTrue()
            jdbc.sql("DELETE FROM spring_session").update()
            probe.goOn.countDown()
            assertThat(answer.get(20, TimeUnit.SECONDS).let { it.status to it.body.contains("waited") }).isEqualTo(200 to true)
        }
    }
}
