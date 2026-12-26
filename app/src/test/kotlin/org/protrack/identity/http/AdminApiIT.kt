package org.protrack.identity.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.protrack.identity.Groups
import org.protrack.identity.LinkPurpose
import org.protrack.identity.PasswordLinks
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.util.UUID
import java.util.stream.Stream

@AutoConfigureMockMvc
class AdminApiIT : PostgresTestBase() {
    @Autowired lateinit var mvc: MockMvc

    @Autowired lateinit var accounts: Accounts

    @Autowired lateinit var groups: Groups

    @Autowired lateinit var links: PasswordLinks

    @Autowired lateinit var encoder: PasswordEncoder

    @Value("\${protrack.base-url}")
    lateinit var baseUrl: String

    private val problem = MediaType.APPLICATION_PROBLEM_JSON

    private fun active(
        login: String,
        isAdmin: Boolean = false,
    ) = activeAccount(accounts, jdbc, encoder, login, isAdmin)

    private fun loggedIn(login: String): Cookie {
        val result =
            mvc
                .perform(
                    post("/api/v1/session")
                        .with(mvc.xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(login, PASSWORD)),
                ).andReturn()
        assertThat(result.response.status).isEqualTo(200)
        return result.sessionCookie()!!
    }

    /** Ändernde Anfrage mit Sitzung, CSRF-Token und optionalem JSON-Körper. */
    private fun call(
        method: HttpMethod,
        path: String,
        cookie: Cookie,
        body: String? = null,
    ): MvcResult {
        val builder: MockHttpServletRequestBuilder = request(method, path).cookie(cookie).with(mvc.xsrf())
        body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
        return mvc.perform(builder).andReturn()
    }

    private fun sessionRows(userId: UUID) =
        jdbc
            .sql("SELECT count(*) FROM spring_session WHERE principal_name = :id")
            .param("id", userId.toString())
            .query(Long::class.java)
            .single()

    private fun MvcResult.json(): String = response.contentAsString

    @Test
    fun `admin creates user and link url contains base url and token`() {
        val root = active("root", isAdmin = true)
        val admin = loggedIn("root")

        val created = call(HttpMethod.POST, "/api/v1/admin/users", admin, """{"login":"ada","displayName":"Ada L.","isAdmin":false}""")

        assertThat(created.response.status).isEqualTo(201)
        val ada = accounts.findByLogin("ada")!!
        assertThat(created.json())
            .contains("\"id\":\"${ada.id}\"")
            .contains("\"login\":\"ada\"")
            .contains("\"displayName\":\"Ada L.\"")
            .contains("\"status\":\"INVITED\"")
            .contains("\"isAdmin\":false")

        val link = call(HttpMethod.POST, "/api/v1/admin/users/${ada.id}/password-links", admin)

        assertThat(link.response.status).isEqualTo(201)
        val url = Regex("\"url\":\"([^\"]+)\"").find(link.json())!!.groupValues[1]
        val prefix = "$baseUrl/passwort-setzen/"
        assertThat(url).startsWith(prefix)
        val token = url.removePrefix(prefix)
        assertThat(token).matches("[A-Za-z0-9_-]{43}")
        assertThat(links.inspect(token).purpose).isEqualTo(LinkPurpose.INVITE)
        val expiresAt = Regex("\"expiresAt\":\"([^\"]+)\"").find(link.json())!!.groupValues[1]
        assertThat(Instant.parse(expiresAt)).isAfter(Instant.now())
        val createdBy =
            jdbc
                .sql("SELECT created_by FROM password_link WHERE user_id = :id")
                .param("id", ada.id)
                .query(UUID::class.java)
                .single()
        assertThat(createdBy).isEqualTo(root.id)
    }

    @Test
    fun `admin lists users`() {
        active("root", isAdmin = true)
        accounts.create("Bob", "Bob B.", false)
        val admin = loggedIn("root")

        mvc
            .perform(get("/api/v1/admin/users").cookie(admin))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].login").value("Bob"))
            .andExpect(jsonPath("$[0].status").value("INVITED"))
            .andExpect(jsonPath("$[1].login").value("root"))
            .andExpect(jsonPath("$[1].isAdmin").value(true))
    }

    @Test
    fun `admin changes display name, admin flag and status`() {
        active("root", isAdmin = true)
        val bob = active("bob")
        val admin = loggedIn("root")

        val r =
            call(
                HttpMethod.PATCH,
                "/api/v1/admin/users/${bob.id}",
                admin,
                """{"displayName":"Robert","isAdmin":true,"status":"LOCKED"}""",
            )

        assertThat(r.response.status).isEqualTo(200)
        assertThat(r.json()).contains("\"displayName\":\"Robert\"").contains("\"isAdmin\":true").contains("\"status\":\"LOCKED\"")
        assertThat(accounts.find(bob.id)!!.status).isEqualTo(AccountStatus.LOCKED)
    }

    /** Sonst antwortete der Server 200, und das Konto bliebe trotz Sperre aktiv. */
    @Test
    fun `a misspelt or repeated field changes nothing in the account`() {
        active("root", isAdmin = true)
        val bob = active("bob", isAdmin = true)
        val admin = loggedIn("root")
        loggedIn("bob")
        val token = data.token(bob.id)
        val before = accounts.find(bob.id)
        val path = "/api/v1/admin/users/${bob.id}"

        for (body in listOf(
            """{"Status":"LOCKED"}""",
            """{"isadmin":false}""",
            """{"status":"LOCKED","reason":"x"}""",
            """{"status":"ACTIVE","status":"LOCKED"}""",
            """{"displayName":"Robert","status":"locked"}""",
            """{"displayName":" ","status":"LOCKED"}""",
            """{"isAdmin":"false"}""",
            "[]",
            "null",
        )) {
            val answer = call(HttpMethod.PATCH, path, admin, body)
            assertThat(answer.response.status).describedAs(body).isEqualTo(400)
            assertThat(answer.json()).describedAs(body).contains("\"key\":\"request.invalid\"")
            assertThat(accounts.find(bob.id)).describedAs(body).isEqualTo(before)
            assertThat(sessionRows(bob.id)).describedAs(body).isEqualTo(1)
            assertThat(isRevoked(token)).describedAs(body).isFalse()
        }

        for (body in listOf("{}", """{"displayName":null,"status":null,"isAdmin":null}""")) {
            assertThat(call(HttpMethod.PATCH, path, admin, body).response.status).describedAs(body).isEqualTo(200)
            assertThat(accounts.find(bob.id)).describedAs(body).isEqualTo(before)
        }
        assertThat(call(HttpMethod.PATCH, path, admin, """{"status":"LOCKED"}""").response.status).isEqualTo(200)
        assertThat(sessionRows(bob.id)).isZero()
        assertThat(isRevoked(token)).isTrue()
    }

    private fun isRevoked(token: UUID) =
        jdbc
            .sql("SELECT revoked_at IS NOT NULL FROM access_token WHERE id = :id")
            .param("id", token)
            .query(Boolean::class.java)
            .single()

    /** Was die Übersicht der Beschreibung über Körper ohne eigenes Schema sagt. */
    @Test
    fun `a body without a schema of its own ignores unknown fields and takes the last of repeated ones`() {
        active("root", isAdmin = true)
        val body = """{"login":"eve","login":"root","displayName":"Eve","isAdmin":false,"nope":1}"""

        val answer = call(HttpMethod.POST, "/api/v1/admin/users", loggedIn("root"), body)

        assertThat(answer.response.status).isEqualTo(409)
        assertThat(answer.json()).contains("\"key\":\"user.loginTaken\"")
    }

    @Test
    fun `admin errors are problem json with key`() {
        val root = active("root", isAdmin = true)
        val admin = loggedIn("root")

        val lastAdmin = call(HttpMethod.PATCH, "/api/v1/admin/users/${root.id}", admin, """{"isAdmin":false}""")
        assertThat(lastAdmin.response.status).isEqualTo(409)
        assertThat(lastAdmin.response.contentType).isEqualTo(problem.toString())
        assertThat(lastAdmin.json()).contains("\"key\":\"user.lastAdmin\"")

        val unknown = call(HttpMethod.PATCH, "/api/v1/admin/users/${UUID.randomUUID()}", admin, """{"displayName":"x"}""")
        assertThat(unknown.response.status).isEqualTo(404)
        assertThat(unknown.json()).contains("\"key\":\"user.notFound\"")

        val badStatus = call(HttpMethod.PATCH, "/api/v1/admin/users/${root.id}", admin, """{"status":"GONE"}""")
        assertThat(badStatus.response.status).isEqualTo(400)
        assertThat(badStatus.json()).contains("\"key\":\"request.invalid\"")

        val blank = call(HttpMethod.POST, "/api/v1/admin/users", admin, """{"login":" ","displayName":"x","isAdmin":false}""")
        assertThat(blank.response.status).isEqualTo(400)
        assertThat(blank.json()).contains("\"key\":\"request.invalid\"")
    }

    @Test
    fun `create user with login differing only in case is 409 user loginTaken`() {
        active("root", isAdmin = true)
        accounts.create("ada", "Ada", false)
        val admin = loggedIn("root")

        val r = call(HttpMethod.POST, "/api/v1/admin/users", admin, """{"login":"Ada","displayName":"Ada 2","isAdmin":false}""")

        assertThat(r.response.status).isEqualTo(409)
        assertThat(r.response.contentType).isEqualTo(problem.toString())
        assertThat(r.json()).contains("\"key\":\"user.loginTaken\"")
    }

    @Test
    fun `locking a user kills the session of that user`() {
        active("root", isAdmin = true)
        val bob = active("bob")
        val admin = loggedIn("root")
        val bobSession = loggedIn("bob")
        val bobSecondSession = loggedIn("bob")
        assertThat(sessionRows(bob.id)).isEqualTo(2)

        val r = call(HttpMethod.PATCH, "/api/v1/admin/users/${bob.id}", admin, """{"status":"LOCKED"}""")

        assertThat(r.response.status).isEqualTo(200)
        assertThat(sessionRows(bob.id)).isZero()
        listOf(bobSession, bobSecondSession).forEach {
            mvc
                .perform(get("/api/v1/session").cookie(it))
                .andExpect(status().isUnauthorized)
                .andExpect(jsonPath("$.key").value("auth.required"))
        }
        mvc.perform(get("/api/v1/admin/users").cookie(admin)).andExpect(status().isOk)
    }

    @Test
    fun `demoted admin loses admin access on next request without new login`() {
        active("root", isAdmin = true)
        val eve = active("eve", isAdmin = true)
        val eveSession = loggedIn("eve")
        mvc.perform(get("/api/v1/admin/users").cookie(eveSession)).andExpect(status().isOk)

        accounts.update(eve.id, null, null, false)

        mvc
            .perform(get("/api/v1/admin/users").cookie(eveSession))
            .andExpect(status().isForbidden)
            .andExpect(content().contentType(problem))
            .andExpect(jsonPath("$.key").value("auth.forbidden"))
        mvc
            .perform(get("/api/v1/session").cookie(eveSession))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.isAdmin").value(false))
    }

    @Test
    fun `missing csrf on admin post is 403`() {
        active("root", isAdmin = true)
        val admin = loggedIn("root")

        mvc
            .perform(
                post("/api/v1/admin/users")
                    .cookie(admin)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"login":"ada","displayName":"Ada","isAdmin":false}"""),
            ).andExpect(status().isForbidden)
            .andExpect(jsonPath("$.key").value("auth.forbidden"))
        assertThat(accounts.findByLogin("ada")).isNull()
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("adminEndpoints")
    fun `non-admin gets 403 auth forbidden on every admin endpoint`(
        method: HttpMethod,
        path: String,
        body: String?,
    ) {
        active("root", isAdmin = true)
        active("bob")
        val bob = loggedIn("bob")

        val r = call(method, path, bob, body)

        assertThat(r.response.status).isEqualTo(403)
        assertThat(r.response.contentType).isEqualTo(problem.toString())
        assertThat(r.json()).contains("\"key\":\"auth.forbidden\"")
    }

    @Test
    fun `groups crud and membership over http`() {
        active("root", isAdmin = true)
        val ada = active("ada")
        val admin = loggedIn("root")

        val created = call(HttpMethod.POST, "/api/v1/admin/groups", admin, """{"key":"dev","name":"Entwicklung"}""")
        assertThat(created.response.status).isEqualTo(201)
        val group = groups.list().single()
        assertThat(created.json()).contains("\"id\":\"${group.id}\"").contains("\"key\":\"dev\"").contains("\"name\":\"Entwicklung\"")

        val duplicate = call(HttpMethod.POST, "/api/v1/admin/groups", admin, """{"key":"dev","name":"Noch mal"}""")
        assertThat(duplicate.response.status).isEqualTo(409)
        assertThat(duplicate.json()).contains("\"key\":\"group.keyTaken\"")
        val invalidKey = call(HttpMethod.POST, "/api/v1/admin/groups", admin, """{"key":"Dev","name":"Groß"}""")
        assertThat(invalidKey.response.status).isEqualTo(400)
        assertThat(invalidKey.json()).contains("\"key\":\"group.keyInvalid\"")

        val renamed = call(HttpMethod.PATCH, "/api/v1/admin/groups/${group.id}", admin, """{"name":"Entwicklung und Test"}""")
        assertThat(renamed.response.status).isEqualTo(200)
        assertThat(renamed.json()).contains("\"name\":\"Entwicklung und Test\"").contains("\"key\":\"dev\"")

        assertThat(call(HttpMethod.PUT, "/api/v1/admin/groups/${group.id}/members/${ada.id}", admin).response.status).isEqualTo(204)
        mvc
            .perform(get("/api/v1/admin/groups").cookie(admin))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].key").value("dev"))
            .andExpect(jsonPath("$[0].memberIds[0]").value(ada.id.toString()))
        val unknownUser = call(HttpMethod.PUT, "/api/v1/admin/groups/${group.id}/members/${UUID.randomUUID()}", admin)
        assertThat(unknownUser.response.status).isEqualTo(404)
        assertThat(unknownUser.json()).contains("\"key\":\"user.notFound\"")

        assertThat(call(HttpMethod.DELETE, "/api/v1/admin/groups/${group.id}/members/${ada.id}", admin).response.status).isEqualTo(204)
        assertThat(groups.list().single().memberIds).isEmpty()

        call(HttpMethod.PUT, "/api/v1/admin/groups/${group.id}/members/${ada.id}", admin)
        assertThat(call(HttpMethod.DELETE, "/api/v1/admin/groups/${group.id}", admin).response.status).isEqualTo(204)
        assertThat(groups.list()).isEmpty()
        assertThat(accounts.find(ada.id)).isNotNull

        val gone = call(HttpMethod.PATCH, "/api/v1/admin/groups/${group.id}", admin, """{"name":"x"}""")
        assertThat(gone.response.status).isEqualTo(404)
        assertThat(gone.json()).contains("\"key\":\"group.notFound\"")
    }

    companion object {
        @JvmStatic
        fun adminEndpoints(): Stream<Arguments> {
            val id = UUID.randomUUID()
            val other = UUID.randomUUID()
            return Stream.of(
                Arguments.of(HttpMethod.GET, "/api/v1/admin/users", null),
                Arguments.of(HttpMethod.POST, "/api/v1/admin/users", """{"login":"x","displayName":"x","isAdmin":false}"""),
                Arguments.of(HttpMethod.PATCH, "/api/v1/admin/users/$id", """{"displayName":"x"}"""),
                Arguments.of(HttpMethod.POST, "/api/v1/admin/users/$id/password-links", null),
                Arguments.of(HttpMethod.GET, "/api/v1/admin/groups", null),
                Arguments.of(HttpMethod.POST, "/api/v1/admin/groups", """{"key":"dev","name":"x"}"""),
                Arguments.of(HttpMethod.PATCH, "/api/v1/admin/groups/$id", """{"name":"x"}"""),
                Arguments.of(HttpMethod.DELETE, "/api/v1/admin/groups/$id", null),
                Arguments.of(HttpMethod.PUT, "/api/v1/admin/groups/$id/members/$other", null),
                Arguments.of(HttpMethod.DELETE, "/api/v1/admin/groups/$id/members/$other", null),
            )
        }
    }
}
