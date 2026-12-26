package org.protrack.web

import jakarta.servlet.http.HttpServletRequest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.protrack.common.http.TokenAccess
import org.protrack.identity.http.PASSWORD
import org.protrack.identity.http.loginJson
import org.protrack.project.AccessTokensTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.io.InputStream
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID

private const val LIMIT = 2 * 1024 * 1024
private const val ITEMS = "/api/v1/projects/PT/work-items"

/**
 * Grenze für Anfragekörper (Spec S1-7 4.6) gegen den echten Server, denn Lesen, Verwerfen des Rests und Verbindungsende sind Sache von Tomcat.
 */
@ExtendWith(OutputCaptureExtension::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(BodyLimitIT.Probe::class)
class BodyLimitIT : AccessTokensTestBase() {
    /** Andere Wege, einen Körper zu lesen, als der Konverter für JSON. */
    @RestController
    @RequestMapping("/api/v1/probe")
    class Probe {
        @TokenAccess("view")
        @PostMapping("/single")
        fun single(request: HttpServletRequest): Map<String, Int> {
            val bytes = generateSequence { request.inputStream.read().takeIf { it >= 0 } }
            return mapOf("read" to bytes.count())
        }

        @TokenAccess("view")
        @PostMapping("/skip")
        fun skip(request: HttpServletRequest) =
            mapOf("read" to generateSequence { request.inputStream.skip(100_000).takeIf { it > 0 } }.sum())

        @TokenAccess("view")
        @PostMapping("/reader")
        fun reader(request: HttpServletRequest) = mapOf("read" to request.reader.readText().length)

        /** Fängt den Fehler und liest weiter. */
        @TokenAccess("view")
        @PostMapping("/stubborn")
        fun stubborn(request: HttpServletRequest): Map<String, Int> {
            runCatching { request.inputStream.readAllBytes() }
            return mapOf("read" to request.inputStream.readAllBytes().size)
        }

        @TokenAccess("view")
        @PostMapping("/form")
        fun form(
            @RequestParam(required = false) a: String?,
        ) = mapOf("read" to (a?.length ?: 0))
    }

    @LocalServerPort private var port = 0

    @Autowired lateinit var mappings: List<RequestMappingHandlerMapping>

    private lateinit var secret: String
    private lateinit var type: UUID

    @BeforeEach
    fun token() {
        secret = data.usableToken(anna.id).second
        type = data.type("task")
    }

    private val bearer get() = "Authorization: Bearer $secret"

    private class Answer(
        raw: String,
    ) {
        val status = raw.substringAfter(' ').take(3).toIntOrNull()
        val head = raw.substringBefore("\r\n\r\n")
        val body = raw.substringAfter("\r\n\r\n", "")
        val key = Regex("\"key\":\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        val outcome get() = status to key
    }

    private val tooLarge = 413 to "request.tooLarge"

    /** Schickt erst alles, dann liest es: So verhalten sich die meisten Clients, und so ginge eine zu früh beendete Verbindung verloren. */
    private fun send(
        start: String,
        headers: List<String>,
        body: ByteArray,
        chunked: Boolean = true,
        length: Long? = null,
    ): Answer =
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 20_000
            val size = listOfNotNull(length?.let { "Content-Length: $it" }, if (chunked) "Transfer-Encoding: chunked" else null)
            val out = socket.getOutputStream().buffered(65_536)
            val head = listOf("$start HTTP/1.1", "Host: x", "Connection: close") + headers + size
            out.write((head.joinToString("\r\n") + "\r\n\r\n").toByteArray())
            if (chunked) {
                body.asList().chunked(50_000).forEach { part ->
                    out.write("${part.size.toString(16)}\r\n".toByteArray())
                    out.write(part.toByteArray())
                    out.write("\r\n".toByteArray())
                }
                out.write("0\r\n\r\n".toByteArray())
            } else {
                out.write(body)
            }
            out.flush()
            Answer(socket.getInputStream().readAllBytes().decodeToString())
        }

    /** Nur die Kopfzeilen; der angekündigte Körper kommt nie. */
    private fun announce(
        start: String,
        vararg headers: String,
        length: Long = LIMIT + 1L,
    ): Answer =
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5_000
            val lines = listOf("$start HTTP/1.1", "Host: x", "Content-Type: application/json", "Content-Length: $length") + headers
            socket.getOutputStream().write((lines.joinToString("\r\n") + "\r\n\r\n").toByteArray())
            Answer(socket.getInputStream().firstAnswer())
        }

    /** Kopf und Körper einer Antwort, ohne auf das Ende der Verbindung zu warten. */
    private fun InputStream.firstAnswer(): String {
        val seen = StringBuilder()
        while (!(seen.contains("\r\n\r\n") && (seen.endsWith("}") || seen.endsWith("0\r\n\r\n")))) {
            val next = read()
            if (next < 0) break
            seen.append(next.toChar())
        }
        return seen.toString()
    }

    private val json = "Content-Type: application/json"

    /** Gültiges JSON mit genau [size] Bytes; der Rest ist Leerraum hinter dem Objekt oder, mit [inside], darin. */
    private fun padded(
        json: String,
        size: Int,
        inside: Boolean = false,
    ): ByteArray {
        val space = " ".repeat(size - json.toByteArray().size)
        return (if (inside) "{" + space + json.drop(1) else json + space).toByteArray().also { check(it.size == size) }
    }

    private fun newTicket(title: String = "neu") = """{"typeId":"$type","title":"$title"}"""

    private fun count(table: String) = jdbc.sql("SELECT count(*) FROM $table").query(Int::class.java).single()

    @Test
    fun `an announced body over the limit is refused everywhere before it arrives, logged in or not`() {
        val all = endpoints(mappings).filterNot { it.path == "/error" }
        assertThat(all).hasSizeGreaterThan(120)
        for (endpoint in all) {
            val start = "${endpoint.method} ${endpoint.path.replace(Regex("\\{[^}]+}"), "1")}"
            for (headers in listOf(arrayOf(bearer), arrayOf("Authorization: Bearer x"), arrayOf("Cookie: SESSION=x"), emptyArray())) {
                assertThat(announce(start, *headers).outcome).describedAs("$start ${headers.toList()}").isEqualTo(tooLarge)
            }
        }
        for (start in listOf("POST /no-such-path", "GET /", "DELETE /api/v1/session", "OPTIONS /api/v1/projects", "GET /error")) {
            assertThat(announce(start).outcome).describedAs(start).isEqualTo(tooLarge)
        }
        assertThat(announce("POST $ITEMS", bearer, length = Long.MAX_VALUE).outcome).isEqualTo(tooLarge)
        assertThat(announce("POST $ITEMS", bearer, length = 5_000_000_000).head).contains("application/problem+json")
    }

    @Test
    fun `exactly 2 MiB pass and one byte more does not`() {
        var key = 0
        for (chunked in listOf(true, false)) {
            for (inside in listOf(true, false)) {
                fun create(size: Int) =
                    send(
                        "POST $ITEMS",
                        listOf(bearer, json, "Idempotency-Key: k${key++}"),
                        padded(newTicket(), size, inside),
                        chunked,
                        if (chunked) null else size.toLong(),
                    )
                val before = count("work_item")
                assertThat(create(LIMIT + 1).outcome).describedAs("$chunked $inside").isEqualTo(tooLarge)
                assertThat(count("work_item")).isEqualTo(before)
                assertThat(create(LIMIT).status).describedAs("$chunked $inside").isEqualTo(201)
            }
        }
    }

    @Test
    fun `a refused body writes nothing and leaves the key free`() {
        assertThat(send("POST $ITEMS", listOf(bearer, json, "Idempotency-Key: first"), newTicket().toByteArray()).status).isEqualTo(201)
        val tables = listOf("work_item", "work_item_comment", "activity", "work_item_workflow", "idempotency_key", "project_token_use")
        jdbc.sql("DELETE FROM project_token_use").update()
        val calls =
            listOf(
                "POST $ITEMS" to newTicket(),
                "POST $ITEMS/1/comments" to """{"body":"x"}""",
                "POST $ITEMS/1/workflow/transitions" to """{"transition":"start_work"}""",
                "PATCH $ITEMS/1" to """{"title":"anders"}""",
            )
        val before = tables.map(::count)
        for ((start, body) in calls) {
            val headers = listOf(bearer, json, "Idempotency-Key: k $start", "If-Match: \"1\"")
            assertThat(send(start, headers, padded(body, LIMIT + 1)).outcome).describedAs(start).isEqualTo(tooLarge)
        }
        assertThat(tables.map(::count)).isEqualTo(before)
        for ((start, body) in calls) {
            val answer = send(start, listOf(bearer, json, "Idempotency-Key: k $start", "If-Match: \"1\""), body.toByteArray())
            assertThat(answer.status).describedAs("$start ${answer.body}").isIn(200, 201)
            assertThat(answer.head).doesNotContain("Idempotency-Replayed")
        }
    }

    /** Beim Anmelden bindet Jackson den Körper an ein Objekt und verpackt dabei jeden Fehler. */
    @Test
    fun `without a login the limit holds while reading too`() {
        val first = send("GET /api/v1/session", emptyList(), ByteArray(0))
        val xsrf = Regex("XSRF-TOKEN=([^;]+)").find(first.head)!!.groupValues[1]
        val headers = listOf("Cookie: XSRF-TOKEN=$xsrf", "X-XSRF-TOKEN: $xsrf", json)
        val long = loginJson("anna", "x".repeat(LIMIT))
        assertThat(send("POST /api/v1/session", headers, long.toByteArray()).outcome).isEqualTo(tooLarge)
        assertThat(send("POST /api/v1/session", headers, padded(loginJson("anna", PASSWORD), LIMIT + 1)).outcome).isEqualTo(tooLarge)
        assertThat(count("spring_session")).isZero()
        assertThat(send("POST /api/v1/session", headers, loginJson("anna", PASSWORD).toByteArray()).status).isEqualTo(200)
    }

    @Test
    fun `every way to read a body counts`() {
        for (path in listOf("single", "skip", "reader", "stubborn")) {
            val headers = listOf(bearer, "Content-Type: text/plain; charset=utf-8")
            val fits = send("POST /api/v1/probe/$path", headers, ByteArray(LIMIT) { 'a'.code.toByte() })
            // Der hartnäckige Leser hat beim zweiten Mal nichts mehr übrig.
            val expected = if (path == "stubborn") 0 else LIMIT
            assertThat(fits.status to fits.body.contains("\"read\":$expected}")).describedAs("$path ${fits.body}").isEqualTo(200 to true)
            val over = send("POST /api/v1/probe/$path", headers, ByteArray(LIMIT + 1) { 'a'.code.toByte() })
            assertThat(over.outcome).describedAs(path).isEqualTo(tooLarge)
        }
        val umlauts = send("POST /api/v1/probe/reader", listOf(bearer, "Content-Type: text/plain; charset=utf-8"), "äöü".toByteArray())
        assertThat(umlauts.body).contains("\"read\":3}")
    }

    /**
     * Formulare liest Tomcat selbst, am Strom der Anwendung vorbei, sobald jemand nach einem Parameter fragt. Bei einer Sitzung fragt schon die
     * Prüfung auf CSRF, also vor der Anmeldung.
     */
    @Test
    fun `forms have the same limit, with a token and before the login`(output: CapturedOutput) {
        val form = "Content-Type: application/x-www-form-urlencoded"
        val multipart = "Content-Type: multipart/form-data; boundary=x"

        fun part(size: Int): ByteArray {
            val head = "--x\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n"
            val tail = "\r\n--x--\r\n"
            return (head + "a".repeat(size - head.length - tail.length) + tail).toByteArray()
        }

        fun file(size: Int) = part(size).decodeToString().replaceFirst("name=\"a\"", "name=\"b\"; filename=\"f\"").toByteArray()
        val over =
            mapOf(
                "form" to (form to ("a=" + "a".repeat(LIMIT)).toByteArray()),
                "part" to (multipart to part(LIMIT + 1_000)),
                "file" to (multipart to file(LIMIT + 1_000)),
            )
        for ((name, request) in over) {
            for (start in listOf("POST /api/v1/probe/form", "POST /api/v1/session", "POST $ITEMS")) {
                for (login in listOf(listOf(bearer), emptyList())) {
                    // Mit Token liest dort niemand ein Formular; 403 und 415 kommen vorher.
                    if (login.isNotEmpty() && start != "POST /api/v1/probe/form") continue
                    val answer = send(start, login + request.first, request.second)
                    assertThat(answer.outcome).describedAs("$name $start $login ${answer.body}").isEqualTo(tooLarge)
                }
            }
        }
        val fits = send("POST /api/v1/probe/form", listOf(bearer, form), ("a=" + "a".repeat(LIMIT - 2)).toByteArray())
        assertThat(fits.body).contains("\"read\":${LIMIT - 2}}")
        assertThat(output.all).doesNotContain("InvalidParameterException", "MaxUploadSize")
    }

    /** Eine Länge neben `chunked` zählt nicht; eine zu kleine beendet den Körper dort. */
    @Test
    fun `a wrong length does not get around the limit`() {
        val headers = listOf(bearer, json, "Idempotency-Key: k")
        val big = padded(newTicket(), LIMIT + 1)
        assertThat(send("POST $ITEMS", headers, big, chunked = true, length = 10).outcome.first).isIn(400, 413)
        for (bad in listOf("-1", "x", "10, 20")) {
            val answer = send("POST $ITEMS", headers + "Content-Length: $bad", ByteArray(0), chunked = false)
            assertThat(answer.status).describedAs(bad).isEqualTo(400)
        }
        val short = send("POST $ITEMS", headers, big, chunked = false, length = 20)
        assertThat(short.status).isEqualTo(400)
        assertThat(count("work_item")).isZero()
    }

    /** Wer erst alles schickt und dann liest, bekommt 413 und keinen Abbruch; dieselbe Verbindung geht danach weiter. */
    @Test
    fun `an ordinary client reads the answer after sending far too much`() {
        val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()

        fun post(body: HttpRequest.BodyPublisher) =
            client.send(
                HttpRequest
                    .newBuilder(URI("http://127.0.0.1:$port$ITEMS"))
                    .timeout(Duration.ofSeconds(30))
                    .header("Authorization", "Bearer $secret")
                    .header("Content-Type", "application/json")
                    .header("Idempotency-Key", "k")
                    .POST(body)
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )
        for (size in listOf(3, 10, 20)) {
            val body = padded(newTicket(), size * 1024 * 1024)
            val withLength = HttpRequest.BodyPublishers.ofByteArray(body)
            val chunked = HttpRequest.BodyPublishers.ofInputStream { body.inputStream() }
            for (publisher in listOf(withLength, chunked)) {
                val answer = post(publisher)
                assertThat(answer.statusCode()).describedAs("$size MiB").isEqualTo(413)
                assertThat(answer.body()).contains("\"key\":\"request.tooLarge\"")
                assertThat(answer.headers().firstValue("Content-Type").get()).startsWith("application/problem+json")
            }
        }
        // Dasselbe ohne HttpClient, der eine Antwort auch schon während des Sendens nimmt.
        for (size in listOf(3, 20)) {
            val body = padded(newTicket(), size * 1024 * 1024)
            for (chunked in listOf(true, false)) {
                val answer = send("POST $ITEMS", listOf(bearer, json), body, chunked, if (chunked) null else body.size.toLong())
                assertThat(answer.outcome).describedAs("$size MiB $chunked").isEqualTo(tooLarge)
            }
        }
        assertThat(post(HttpRequest.BodyPublishers.ofString(newTicket())).statusCode()).isEqualTo(201)
    }

    /** Der Server liest den Rest nicht endlos mit. */
    @Test
    fun `an endless body ends`() {
        val written =
            Socket("127.0.0.1", port).use { socket ->
                val head = listOf("POST $ITEMS HTTP/1.1", "Host: x", bearer, json, "Transfer-Encoding: chunked")
                val out = socket.getOutputStream()
                out.write((head.joinToString("\r\n") + "\r\n\r\n").toByteArray())
                val part = "100000\r\n".toByteArray() + ByteArray(1024 * 1024) { ' '.code.toByte() } + "\r\n".toByteArray()
                generateSequence { runCatching { out.write(part) }.getOrNull() }.take(200).count()
            }
        assertThat(written).isLessThan(100)
    }
}
