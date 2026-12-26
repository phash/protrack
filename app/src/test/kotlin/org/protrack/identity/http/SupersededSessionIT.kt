package org.protrack.identity.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.identity.Account
import org.protrack.identity.Accounts
import org.protrack.identity.SessionsRevoked
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.MediaType
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Sitzungen, deren Anmeldedaten überholt sind (Spec S1-7 4.1). Eine Anmeldung, die gleichzeitig mit einem Zurücksetzen läuft, speichert ihre
 * Sitzung erst, nachdem die anderen gelöscht sind; nur der Stand der Anmeldedaten verrät sie.
 */
@AutoConfigureMockMvc
@Import(SupersededSessionIT.AfterCommit::class, SupersededSessionIT.Slow::class)
class SupersededSessionIT : PostgresTestBase() {
    /** Läuft nach dem Commit einer Änderung und vor dem Löschen der Sitzungen. */
    class AfterCommit {
        var action: () -> Unit = {}

        @Order(Ordered.HIGHEST_PRECEDENCE)
        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
        fun on(
            @Suppress("UNUSED_PARAMETER") event: SessionsRevoked,
        ) = action()
    }

    @RestController
    class Slow {
        val entered = CountDownLatch(1)
        val goOn = CountDownLatch(1)

        @GetMapping("/api/v1/probe/slow")
        fun slow(): String {
            entered.countDown()
            check(goOn.await(20, TimeUnit.SECONDS))
            return "slow"
        }
    }

    @Autowired lateinit var mvc: MockMvc

    @Autowired lateinit var accounts: Accounts

    @Autowired lateinit var encoder: PasswordEncoder

    @Autowired lateinit var afterCommit: AfterCommit

    @Autowired lateinit var slow: Slow

    private fun ada() = activeAccount(accounts, jdbc, encoder, "ada")

    private fun login(
        login: String = "ada",
        session: Cookie? = null,
    ): MvcResult {
        val request = post("/api/v1/session").with(mvc.xsrf()).contentType(MediaType.APPLICATION_JSON).content(loginJson(login, PASSWORD))
        session?.let { request.cookie(it) }
        return mvc.perform(request).andReturn().also { assertThat(it.response.status).isEqualTo(200) }
    }

    private fun request(
        path: String,
        cookie: Cookie,
    ) = mvc.perform(get(path).cookie(cookie)).andReturn().response

    private fun changePassword(cookie: Cookie): MvcResult {
        val body = """{"oldPassword":${jsonString(PASSWORD)},"newPassword":"brand new password"}"""
        val request =
            put("/api/v1/session/password")
                .with(mvc.xsrf())
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
        return mvc.perform(request).andReturn().also { assertThat(it.response.status).isEqualTo(204) }
    }

    /** Was ein Zurücksetzen neben der Anmeldung hinterlässt: ein neuer Stand und eine Sitzung mit dem alten. */
    private fun supersede(account: Account) =
        jdbc.sql("UPDATE app_user SET credential_version = credential_version + 1 WHERE id = :id").param("id", account.id).update()

    private fun sessions() = jdbc.sql("SELECT count(*) FROM spring_session").query(Int::class.java).single()

    private fun <T> elsewhere(block: () -> T): T =
        Executors.newSingleThreadExecutor().use { it.submit(Callable { block() }).get(20, TimeUnit.SECONDS) }

    @Test
    fun `a session with superseded credentials ends on the next request`() {
        val ada = ada()
        for (path in listOf("/api/v1/session", "/api/v1/projects")) {
            val cookie = login().sessionCookie()!!
            supersede(ada)

            val answer = request(path, cookie)

            assertThat(answer.status).describedAs(path).isEqualTo(401)
            assertThat(answer.contentAsString).describedAs(path).contains("\"key\":\"auth.required\"")
            assertThat(sessions()).describedAs(path).isZero()
        }
    }

    @Test
    fun `it does not block a new login`() {
        val old = login(ada().login).sessionCookie()!!
        supersede(accounts.findByLogin("ada")!!)

        val renewed = login(session = old).sessionCookie()!!

        assertThat(request("/api/v1/session", renewed).status).isEqualTo(200)
        assertThat(sessions()).isEqualTo(1)
    }

    /** Anfrage zwischen dem Commit des neuen Passworts und der neuen Sitzung: Sie darf der Sitzung nichts nehmen, auch nicht das Cookie. */
    @Test
    fun `a request during the own password change does not end the session`() {
        ada()
        val cookie = login().sessionCookie()!!
        var during: Pair<Int, Cookie?>? = null
        afterCommit.action =
            { during = elsewhere { request("/api/v1/projects", cookie).let { it.status to it.getCookie(SESSION_COOKIE) } } }
        val renewed =
            try {
                changePassword(cookie).sessionCookie()!!
            } finally {
                afterCommit.action = {}
            }

        // Abgelehnt wird sie trotzdem; die Oberfläche fragt dann nach, statt die Person abzumelden (`SessionContext.tsx`).
        assertThat(during).isEqualTo(401 to null)
        assertThat(request("/api/v1/session", renewed).status).isEqualTo(200)
        assertThat(sessions()).isEqualTo(1)
    }

    /** Sie speichert am Ende ihre Sitzung noch einmal; Spring Session schreibt dabei auch die Sitzungs-ID, mit der sie begann. */
    @Test
    fun `a request that began before the own password change and ends after it does not end the session`() {
        ada()
        val cookie = login().sessionCookie()!!
        Executors.newSingleThreadExecutor().use { executor ->
            val running = executor.submit(Callable { request("/api/v1/probe/slow", cookie).status })
            assertThat(slow.entered.await(20, TimeUnit.SECONDS)).isTrue()

            val renewed = changePassword(cookie).sessionCookie()!!
            slow.goOn.countDown()
            assertThat(running.get(20, TimeUnit.SECONDS)).isEqualTo(200)

            assertThat(request("/api/v1/session", renewed).status).isEqualTo(200)
            assertThat(request("/api/v1/session", cookie).status).isEqualTo(401)
        }
    }
}
