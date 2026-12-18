package org.protrack.identity.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.identity.Accounts
import org.protrack.identity.PasswordLinks
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@AutoConfigureMockMvc
class PasswordLinkApiIT : PostgresTestBase() {
    @Autowired lateinit var mvc: MockMvc

    @Autowired lateinit var accounts: Accounts

    @Autowired lateinit var links: PasswordLinks

    @Autowired lateinit var encoder: PasswordEncoder

    private fun redeem(
        token: String,
        password: String,
    ) = post("/api/v1/password-links/$token")
        .with(mvc.xsrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content("""{"password":${jsonString(password)}}""")

    @Test
    fun `link inspect and redeem without login`() {
        val ada = accounts.create("ada", "Ada", false)
        val token = links.issue(ada.id, null).token

        mvc
            .perform(get("/api/v1/password-links/$token"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.login").value("ada"))
            .andExpect(jsonPath("$.purpose").value("INVITE"))

        mvc.perform(redeem(token, PASSWORD)).andExpect(status().isNoContent)

        mvc
            .perform(
                post("/api/v1/session")
                    .with(mvc.xsrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(loginJson("ada", PASSWORD)),
            ).andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(ada.id.toString()))
    }

    @Test
    fun `redeeming a reset link ends all existing sessions of the account`() {
        val ada = activeAccount(accounts, jdbc, encoder, "ada")
        val first = loggedIn("ada")
        val second = loggedIn("ada")
        val token = links.issue(ada.id, null).token

        mvc.perform(redeem(token, "brand new password")).andExpect(status().isNoContent)

        listOf(first, second).forEach {
            mvc
                .perform(get("/api/v1/session").cookie(it))
                .andExpect(status().isUnauthorized)
                .andExpect(jsonPath("$.key").value("auth.required"))
        }
        val rows =
            jdbc
                .sql("SELECT count(*) FROM spring_session WHERE principal_name = :id")
                .param("id", ada.id.toString())
                .query(Long::class.java)
                .single()
        assertThat(rows).isZero()
    }

    @Test
    fun `redeeming a reset link from an own session of the account ends that session too`() {
        val admin = activeAccount(accounts, jdbc, encoder, "root", isAdmin = true)
        val ada = activeAccount(accounts, jdbc, encoder, "ada")
        val adaSession = loggedIn("ada")
        val token = links.issue(ada.id, admin.id).token

        mvc.perform(redeem(token, "brand new password").cookie(adaSession)).andExpect(status().isNoContent)

        val rows =
            jdbc
                .sql("SELECT count(*) FROM spring_session WHERE principal_name = :id")
                .param("id", ada.id.toString())
                .query(Long::class.java)
                .single()
        assertThat(rows).isZero()
        mvc
            .perform(get("/api/v1/session").cookie(adaSession))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.key").value("auth.required"))
    }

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

    @Test
    fun `invalid link is 410 link invalid`() {
        mvc
            .perform(get("/api/v1/password-links/unknown-token"))
            .andExpect(status().isGone)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.key").value("link.invalid"))
            .andExpect(jsonPath("$.status").value(410))
            .andExpect(jsonPath("$.type").value("about:blank"))

        mvc
            .perform(redeem("unknown-token", PASSWORD))
            .andExpect(status().isGone)
            .andExpect(jsonPath("$.key").value("link.invalid"))
    }

    @Test
    fun `used link is 410 on second redeem`() {
        val ada = accounts.create("ada", "Ada", false)
        val token = links.issue(ada.id, null).token
        mvc.perform(redeem(token, PASSWORD)).andExpect(status().isNoContent)

        mvc.perform(redeem(token, "another password 1")).andExpect(status().isGone)
    }

    @Test
    fun `redeem without csrf token is 403`() {
        val ada = accounts.create("ada", "Ada", false)
        val token = links.issue(ada.id, null).token

        mvc
            .perform(
                post("/api/v1/password-links/$token")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"password":"$PASSWORD"}"""),
            ).andExpect(status().isForbidden)
            .andExpect(jsonPath("$.key").value("auth.forbidden"))
    }

    @Test
    fun `redeem with a too short password is 400 and keeps the link`() {
        val ada = accounts.create("ada", "Ada", false)
        val token = links.issue(ada.id, null).token

        mvc
            .perform(redeem(token, "short"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.key").value("password.tooShort"))
        mvc.perform(get("/api/v1/password-links/$token")).andExpect(status().isOk)
    }
}
