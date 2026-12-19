package org.protrack.identity.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.identity.Accounts
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.Base64

@AutoConfigureMockMvc
class SessionApiIT : PostgresTestBase() {
    @Autowired lateinit var mvc: MockMvc

    @Autowired lateinit var accounts: Accounts

    @Autowired lateinit var encoder: PasswordEncoder

    private val problem = MediaType.APPLICATION_PROBLEM_JSON

    private fun active(
        login: String,
        isAdmin: Boolean = false,
    ) = activeAccount(accounts, jdbc, encoder, login, isAdmin)

    private fun login(
        login: String,
        password: String = PASSWORD,
        session: Cookie? = null,
    ): MvcResult {
        val request =
            post("/api/v1/session")
                .with(mvc.xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(loginJson(login, password))
        session?.let { request.cookie(it) }
        return mvc.perform(request).andReturn()
    }

    private fun loggedIn(login: String): Cookie {
        val result = login(login)
        assertThat(result.response.status).isEqualTo(200)
        return result.sessionCookie()!!
    }

    private fun sessionRows(userId: Any) =
        jdbc
            .sql("SELECT count(*) FROM spring_session WHERE principal_name = :id")
            .param("id", userId.toString())
            .query(Long::class.java)
            .single()

    @Test
    fun `login with correct password returns account and session cookie`() {
        val ada = active("ada", isAdmin = true)

        val result =
            mvc
                .perform(
                    post("/api/v1/session")
                        .with(mvc.xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("ada", PASSWORD)),
                ).andExpect(status().isOk)
                .andExpect(jsonPath("$.id").value(ada.id.toString()))
                .andExpect(jsonPath("$.login").value("ada"))
                .andExpect(jsonPath("$.displayName").value("ada"))
                .andExpect(jsonPath("$.isAdmin").value(true))
                .andReturn()

        val setCookie = result.response.getHeaders(HttpHeaders.SET_COOKIE).single { it.startsWith("$SESSION_COOKIE=") }
        assertThat(setCookie).contains("HttpOnly").contains("SameSite=Lax").contains("Secure")
        assertThat(sessionRows(ada.id)).isEqualTo(1)
        val maxInactive =
            jdbc
                .sql("SELECT max_inactive_interval FROM spring_session WHERE principal_name = :id")
                .param("id", ada.id.toString())
                .query(Int::class.java)
                .single()
        assertThat(maxInactive).isEqualTo(8 * 60 * 60)
    }

    @Test
    fun `login name is case insensitive`() {
        val ada = active("ada")

        val cookie = loggedIn("ADA")

        mvc
            .perform(get("/api/v1/session").cookie(cookie))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(ada.id.toString()))
    }

    @Test
    fun `login error is identical for unknown login, wrong password, invited and locked account`() {
        active("bob")
        accounts.create("invited", "invited", false)
        val locked = active("locked")
        jdbc.sql("UPDATE app_user SET status = 'locked' WHERE id = :id").param("id", locked.id).update()

        val results =
            listOf(
                login("nobody"),
                login("bob", "wrong password 123"),
                login("invited"),
                login("locked"),
            )

        results.forEach { r ->
            assertThat(r.response.status).isEqualTo(401)
            assertThat(r.response.contentType).isEqualTo(problem.toString())
            assertThat(r.sessionCookie()).isNull()
        }
        assertThat(results.map { it.response.contentAsString }.toSet()).hasSize(1)
        assertThat(results.first().response.contentAsString)
            .contains("\"key\":\"auth.invalid\"")
            .contains("\"status\":401")
            .contains("\"type\":\"about:blank\"")
    }

    @Test
    fun `login with a password over 72 bytes is 401 auth invalid and never 500`() {
        active("bob")
        val longPassword = "ä".repeat(40)

        listOf(login("bob", longPassword), login("nobody", longPassword)).forEach { r ->
            assertThat(r.response.status).isEqualTo(401)
            assertThat(r.response.contentAsString).contains("\"key\":\"auth.invalid\"")
        }
    }

    @Test
    fun `login without csrf token is 403`() {
        active("ada")

        mvc
            .perform(post("/api/v1/session").contentType(MediaType.APPLICATION_JSON).content(loginJson("ada", PASSWORD)))
            .andExpect(status().isForbidden)
            .andExpect(content().contentType(problem))
            .andExpect(jsonPath("$.key").value("auth.forbidden"))
    }

    @Test
    fun `login with malformed body is 400 request invalid`() {
        mvc
            .perform(
                post("/api/v1/session")
                    .with(mvc.xsrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"login":"ada"}"""),
            ).andExpect(status().isBadRequest)
            .andExpect(content().contentType(problem))
            .andExpect(jsonPath("$.key").value("request.invalid"))
    }

    @Test
    fun `session id changes on login`() {
        active("ada")
        val first = loggedIn("ada")

        val second = login("ada", session = first)

        assertThat(second.response.status).isEqualTo(200)
        val renewed = second.sessionCookie()!!
        assertThat(renewed.value).isNotEqualTo(first.value)
        mvc.perform(get("/api/v1/session").cookie(first)).andExpect(status().isUnauthorized)
        mvc.perform(get("/api/v1/session").cookie(renewed)).andExpect(status().isOk)
    }

    @Test
    fun `get session without login is 401 with key auth required`() {
        mvc
            .perform(get("/api/v1/session"))
            .andExpect(status().isUnauthorized)
            .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
            .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
            .andExpect(content().contentType(problem))
            .andExpect(jsonPath("$.key").value("auth.required"))
            .andExpect(jsonPath("$.status").value(401))
    }

    @Test
    fun `get session without login provides the xsrf cookie for the client`() {
        val result = mvc.perform(get("/api/v1/session")).andReturn()

        val xsrf = result.response.getCookie("XSRF-TOKEN")
        assertThat(xsrf).isNotNull
        assertThat(xsrf!!.isHttpOnly).isFalse()
    }

    @Test
    fun `get session returns the logged in account`() {
        val ada = active("ada")
        val cookie = loggedIn("ada")

        mvc
            .perform(get("/api/v1/session").cookie(cookie))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(ada.id.toString()))
            .andExpect(jsonPath("$.login").value("ada"))
            .andExpect(jsonPath("$.isAdmin").value(false))
    }

    @Test
    fun `other api paths need a login and give 401 without redirect`() {
        mvc
            .perform(get("/api/v1/anything"))
            .andExpect(status().isUnauthorized)
            .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
            .andExpect(jsonPath("$.key").value("auth.required"))
    }

    @Test
    fun `logout ends session`() {
        val ada = active("ada")
        val cookie = loggedIn("ada")

        mvc.perform(delete("/api/v1/session").with(mvc.xsrf()).cookie(cookie)).andExpect(status().isNoContent)

        mvc.perform(get("/api/v1/session").cookie(cookie)).andExpect(status().isUnauthorized)
        assertThat(sessionRows(ada.id)).isZero()
    }

    @Test
    fun `logout without csrf token is 403`() {
        active("ada")
        val cookie = loggedIn("ada")

        mvc.perform(delete("/api/v1/session").cookie(cookie)).andExpect(status().isForbidden)
        mvc.perform(get("/api/v1/session").cookie(cookie)).andExpect(status().isOk)
    }

    private fun changePassword(
        cookie: Cookie?,
        oldPassword: String,
        newPassword: String,
    ): MvcResult {
        val request =
            put("/api/v1/session/password")
                .with(mvc.xsrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"oldPassword":${jsonString(oldPassword)},"newPassword":${jsonString(newPassword)}}""")
        cookie?.let { request.cookie(it) }
        return mvc.perform(request).andReturn()
    }

    @Test
    fun `change password requires old password`() {
        active("ada")
        val cookie = loggedIn("ada")

        val wrong = changePassword(cookie, "wrong password 123", "brand new password")
        assertThat(wrong.response.status).isEqualTo(400)
        assertThat(wrong.response.contentAsString).contains("\"key\":\"password.wrongOld\"")

        val ok = changePassword(cookie, PASSWORD, "brand new password")
        assertThat(ok.response.status).isEqualTo(204)
        val renewed = ok.sessionCookie()
        assertThat(renewed).isNotNull
        assertThat(renewed!!.value).isNotEqualTo(cookie.value)

        assertThat(login("ada", PASSWORD).response.status).isEqualTo(401)
        assertThat(login("ada", "brand new password").response.status).isEqualTo(200)
    }

    @Test
    fun `own password change keeps the caller logged in with a new id and ends the other sessions`() {
        val ada = active("ada")
        val caller = loggedIn("ada")
        val other = loggedIn("ada")
        assertThat(sessionRows(ada.id)).isEqualTo(2)

        val ok = changePassword(caller, PASSWORD, "brand new password")

        assertThat(ok.response.status).isEqualTo(204)
        val renewed = ok.sessionCookie()!!
        assertThat(renewed.value).isNotEqualTo(caller.value)
        mvc.perform(get("/api/v1/session").cookie(renewed)).andExpect(status().isOk)
        mvc
            .perform(get("/api/v1/session").cookie(other))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.key").value("auth.required"))
        mvc.perform(get("/api/v1/session").cookie(caller)).andExpect(status().isUnauthorized)
        assertThat(sessionRows(ada.id)).isEqualTo(1)
        val remaining =
            jdbc
                .sql("SELECT session_id FROM spring_session WHERE principal_name = :id")
                .param("id", ada.id.toString())
                .query(String::class.java)
                .single()
        assertThat(remaining).isEqualTo(Base64.getDecoder().decode(renewed.value).toString(Charsets.UTF_8))
    }

    @Test
    fun `change password without csrf token is 403 and keeps the old password`() {
        active("ada")
        val cookie = loggedIn("ada")

        mvc
            .perform(
                put("/api/v1/session/password")
                    .cookie(cookie)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"oldPassword":${jsonString(PASSWORD)},"newPassword":"brand new password"}"""),
            ).andExpect(status().isForbidden)
            .andExpect(content().contentType(problem))
            .andExpect(jsonPath("$.key").value("auth.forbidden"))

        assertThat(login("ada", PASSWORD).response.status).isEqualTo(200)
        mvc.perform(get("/api/v1/session").cookie(cookie)).andExpect(status().isOk)
    }

    @Test
    fun `stale session of a locked account does not block the login of another account`() {
        val ada = active("ada")
        val bob = active("bob")
        val adaCookie = loggedIn("ada")
        jdbc.sql("UPDATE app_user SET status = 'locked' WHERE id = :id").param("id", ada.id).update()

        val result = login("bob", session = adaCookie)

        assertThat(result.response.status).isEqualTo(200)
        assertThat(result.response.contentAsString).contains("\"id\":\"${bob.id}\"")
        val bobCookie = result.sessionCookie()!!
        mvc
            .perform(get("/api/v1/session").cookie(bobCookie))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(bob.id.toString()))
        assertThat(sessionRows(ada.id)).isZero()
        assertThat(sessionRows(bob.id)).isEqualTo(1)
    }

    @Test
    fun `change password with an old password over 72 bytes is 400 wrong old and never 500`() {
        active("ada")
        val cookie = loggedIn("ada")

        val r = changePassword(cookie, "ä".repeat(40), "brand new password")

        assertThat(r.response.status).isEqualTo(400)
        assertThat(r.response.contentAsString).contains("\"key\":\"password.wrongOld\"")
    }

    @Test
    fun `change password with a too short new password is 400`() {
        active("ada")
        val cookie = loggedIn("ada")

        val r = changePassword(cookie, PASSWORD, "short")

        assertThat(r.response.status).isEqualTo(400)
        assertThat(r.response.contentAsString).contains("\"key\":\"password.tooShort\"")
    }

    @Test
    fun `change password without login is 401`() {
        assertThat(changePassword(null, PASSWORD, "brand new password").response.status).isEqualTo(401)
    }

    @Test
    fun `account locked while logged in loses the session on the next request`() {
        val ada = active("ada")
        val cookie = loggedIn("ada")
        jdbc.sql("UPDATE app_user SET status = 'locked' WHERE id = :id").param("id", ada.id).update()

        mvc
            .perform(get("/api/v1/session").cookie(cookie))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.key").value("auth.required"))
        assertThat(sessionRows(ada.id)).isZero()
    }

    @Test
    fun `admin path is 403 for non-admin`() {
        active("bob")
        val cookie = loggedIn("bob")

        mvc
            .perform(get("/api/v1/admin/users").cookie(cookie))
            .andExpect(status().isForbidden)
            .andExpect(content().contentType(problem))
            .andExpect(jsonPath("$.key").value("auth.forbidden"))
    }

    @Test
    fun `admin path is 401 without login`() {
        mvc
            .perform(get("/api/v1/admin/users"))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.key").value("auth.required"))
    }

    @Test
    fun `admin path is not forbidden for an admin`() {
        active("root", isAdmin = true)
        val cookie = loggedIn("root")

        val r = mvc.perform(get("/api/v1/admin/users").cookie(cookie)).andReturn()

        assertThat(r.response.status).isNotIn(401, 403)
    }
}
