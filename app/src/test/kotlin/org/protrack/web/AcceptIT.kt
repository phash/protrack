package org.protrack.web

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.http.TokenAccess
import org.protrack.identity.http.PASSWORD
import org.protrack.identity.http.loginJson
import org.protrack.identity.http.xsrf
import org.protrack.workitem.http.WorkItemApiTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unpassendes `Accept` scheitert an jedem Endpunkt vor dem Dienst (Spec S1-7 4.6), auch an einem, der später ohne jede Angabe dazukommt; dafür
 * steht hier [Later].
 */
@Import(AcceptIT.Later::class)
class AcceptIT : WorkItemApiTestBase() {
    @RestController
    @RequestMapping("/api/v1/later")
    class Later {
        val calls = AtomicInteger()

        @TokenAccess("view")
        @PostMapping("/object")
        fun mapped() = mapOf("calls" to calls.incrementAndGet())

        @TokenAccess("view")
        @PostMapping("/entity")
        fun entity(): ResponseEntity<Any> = ResponseEntity.status(201).body(listOf(calls.incrementAndGet()))

        @PostMapping("/nothing")
        fun nothing() {
            calls.incrementAndGet()
        }

        @TokenAccess("view")
        @GetMapping("/stream", produces = [MediaType.TEXT_EVENT_STREAM_VALUE])
        fun stream() = SseEmitter().also { it.complete() }
    }

    @Autowired lateinit var later: Later

    private lateinit var s: Setup
    private lateinit var root: Cookie
    private lateinit var secret: String

    @BeforeEach
    fun world() {
        s = Setup()
        root = loggedIn("root")
        data.agentLimit(s.project.id)
        secret = data.usableToken(s.miaId).second
        later.calls.set(0)
    }

    private val all get() = endpoints(listOf(mappings)).filterNot { it.path == "/error" || it.path.endsWith("/stream") }

    private fun send(
        method: HttpMethod,
        path: String,
        accept: List<String>,
        cookie: Cookie? = null,
        body: String? = null,
    ): MvcResult {
        val builder = request(method, path)
        if (cookie == null) {
            builder.header("Authorization", "Bearer $secret").header("Idempotency-Key", "${UUID.randomUUID()}")
        } else {
            builder.cookie(cookie).with(mvc.xsrf())
        }
        accept.forEach { builder.header("Accept", it) }
        body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
        return mvc.perform(builder).andReturn()
    }

    private fun Endpoint.concrete() =
        path
            .replace("{key}", "PT")
            .replace("{number}", "1")
            .replace(Regex("\\{[^}]+}"), "${UUID(7, 7)}")

    /** Alle Tabellen außer den Sitzungen, die jede Anfrage verlängert, und der Nutzung von Tokens. */
    private fun stored(): Map<String, List<String>> =
        jdbc
            .sql(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename NOT LIKE 'spring_session%' " +
                    "AND tablename NOT LIKE 'act\\_%' AND tablename NOT LIKE 'flw\\_%' ORDER BY 1",
            ).query { rs, _ -> rs.getString(1) }
            .list()
            .associateWith { jdbc.sql("SELECT t::text FROM $it t ORDER BY 1").query { rs, _ -> rs.getString(1) }.list() }

    @Test
    fun `an unacceptable Accept is refused at every endpoint before anything happens, for people and tokens`() {
        s.ticket()
        assertThat(all).hasSizeGreaterThan(120)
        val before = stored()
        for (endpoint in all) {
            val method = HttpMethod.valueOf(endpoint.method)
            for (accept in UNACCEPTABLE) {
                val name = "${endpoint.line} $accept"
                val person = send(method, endpoint.concrete(), accept, root, "{}")
                assertThat(person.status to person.key).describedAs(name).isEqualTo(406 to "request.invalid")
                assertThat(person.response.contentType).describedAs(name).isEqualTo("application/problem+json")
                val agent = send(method, endpoint.concrete(), accept, body = "{}")
                val expected = if (endpoint.action == null) 403 to "token.forbidden" else 406 to "request.invalid"
                assertThat(agent.status to agent.key).describedAs(name).isEqualTo(expected)
            }
        }
        assertThat(stored()).isEqualTo(before)
        assertThat(later.calls.get()).isZero()
    }

    @Test
    fun `whoever takes JSON among others is never refused for it`() {
        s.ticket()
        for (endpoint in all) {
            val method = HttpMethod.valueOf(endpoint.method)
            for (accept in ACCEPTABLE) {
                val name = "${endpoint.line} $accept"
                for (cookie in listOf(root, null)) {
                    val answer = send(method, endpoint.concrete(), accept, cookie, "{}")
                    assertThat(answer.status).describedAs("$name ${answer.json}").isNotEqualTo(406).isLessThan(500)
                    val type = answer.response.contentType?.let(MediaType::parseMediaType) ?: continue
                    val expected = if (answer.status < 400) MediaType.APPLICATION_JSON else MediaType.APPLICATION_PROBLEM_JSON
                    assertThat(type.equalsTypeAndSubtype(expected)).describedAs("$name ${answer.status} $type").isTrue()
                }
            }
        }
    }

    /** Vollständige Anfragen, die sonst schreiben; an den ersten vieren gibt es kein `produces`. */
    @Test
    fun `valid writes are refused too and pass with an ordinary Accept`() {
        val type = data.type("free", projectId = s.project.id)
        val writes =
            listOf(
                Triple("/api/v1/admin/users", root, """{"login":"neu","displayName":"Neu","isAdmin":false}"""),
                Triple("/api/v1/admin/groups", root, """{"key":"neu","name":"Neu"}"""),
                Triple("/api/v1/admin/roles", root, """{"key":"neu","name":"Neu"}"""),
                Triple("/api/v1/session", root, loginJson("mia", PASSWORD)),
                Triple(ITEMS, s.mia, """{"typeId":"$type","title":"neu"}"""),
                Triple(ITEMS, null, """{"typeId":"$type","title":"neu"}"""),
                Triple("/api/v1/later/object", s.mia, "{}"),
                Triple("/api/v1/later/entity", null, "{}"),
            )
        val before = stored()
        val sessions = { jdbc.sql("SELECT count(*) FROM spring_session").query(Int::class.java).single() }
        val open = sessions()
        for ((path, cookie, body) in writes) {
            for (accept in UNACCEPTABLE) {
                assertThat(send(POST, path, accept, cookie, body).status).describedAs("$path $accept").isEqualTo(406)
            }
        }
        val password = """{"oldPassword":"$PASSWORD","newPassword":"another long password"}"""
        assertThat(send(PUT, "/api/v1/session/password", UNACCEPTABLE[0], s.mia, password).status).isEqualTo(406)
        assertThat(stored()).isEqualTo(before)
        assertThat(sessions()).isEqualTo(open)
        assertThat(later.calls.get()).isZero()
        for ((path, cookie, body) in writes) {
            val answer = send(POST, path, listOf("application/json, application/problem+json"), cookie, body)
            assertThat(answer.status).describedAs("$path ${answer.json}").isIn(200, 201)
        }
    }

    /** Wer etwas anderes liefert, sagt es mit `produces`; dann gilt dieselbe Regel dafür. */
    @Test
    fun `an endpoint for events takes their type and not JSON`() {
        assertThat(send(GET, "/api/v1/later/stream", listOf("text/event-stream")).status).isEqualTo(200)
        assertThat(send(GET, "/api/v1/later/stream", emptyList()).status).isEqualTo(200)
        assertThat(send(GET, "/api/v1/later/stream", listOf("application/json")).status).isEqualTo(406)
        assertThat(send(GET, "/api/v1/later/stream", listOf("application/problem+json")).status).isEqualTo(406)
    }

    private companion object {
        val UNACCEPTABLE =
            listOf(
                listOf("text/html"),
                listOf("text/event-stream"),
                listOf("image/*"),
                listOf("application/xml, text/plain;q=0.5"),
                listOf("application/json;charset=ISO-8859-1"),
                listOf("application/json;charset=windows-1252, text/html"),
                listOf("application/problem+json;charset=ISO-8859-1"),
                listOf("application/json;charset=no-such-charset"),
                listOf("application/json;q=0"),
                listOf("json"),
            )

        val ACCEPTABLE =
            listOf(
                emptyList(),
                listOf(""),
                listOf("*/*"),
                listOf("application/*"),
                listOf("application/json"),
                listOf("application/json;charset=UTF-8"),
                listOf("application/json;version=1"),
                listOf("application/*+json"),
                listOf("application/problem+json"),
                listOf("application/json, application/problem+json"),
                listOf("application/problem+json", "application/json;q=0.5"),
                listOf("text/html, application/xhtml+xml, */*;q=0.1"),
                listOf("application/json;charset=ISO-8859-1, application/json;q=0.9"),
                listOf("application/json;charset=windows-1252, */*;q=0.1"),
            )
    }
}
