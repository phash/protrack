package org.protrack.project

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.identity.AccountStatus
import org.protrack.identity.http.jsonString
import org.protrack.identity.http.loginJson
import org.protrack.identity.http.sessionCookie
import org.protrack.identity.http.xsrf
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.core.Ordered
import org.springframework.http.MediaType
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContext
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.context.SecurityContextImpl
import org.springframework.security.core.userdetails.User
import org.springframework.session.FindByIndexNameSessionRepository
import org.springframework.session.Session
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.Base64
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Anlegen mit echten Sitzungen: Was die Anmeldung in der Sitzung ablegt, kommt über [CurrentActor] beim Dienst an (Spec S1-7 4.1). */
@AutoConfigureMockMvc
class AccessTokenSessionIT : AccessTokensTestBase() {
    @Autowired lateinit var mvc: MockMvc

    @Autowired lateinit var sessions: FindByIndexNameSessionRepository<out Session>

    @Autowired lateinit var currentActor: CurrentActor

    @Autowired lateinit var transactions: PlatformTransactionManager

    private val ended = "auth.required" to 401

    private fun login(password: String = PASSWORD): Cookie {
        val body = loginJson("anna", password)
        val result = mvc.perform(post("/api/v1/session").with(mvc.xsrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn()
        assertThat(result.response.status).isEqualTo(200)
        return result.sessionCookie()!!
    }

    private fun changePassword(
        cookie: Cookie,
        new: String,
    ): MvcResult =
        mvc
            .perform(
                put("/api/v1/session/password")
                    .with(mvc.xsrf())
                    .cookie(cookie)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"oldPassword":${jsonString(PASSWORD)},"newPassword":${jsonString(new)}}"""),
            ).andReturn()

    private fun load(cookie: Cookie): Session? = sessions.findById(String(Base64.getDecoder().decode(cookie.value)))

    /** Der Handelnde einer Anfrage mit dieser Sitzung, ermittelt in einem eigenen Thread wie bei einer echten Anfrage. */
    private fun callerOf(cookie: Cookie): CurrentActor.Caller =
        elsewhere {
            SecurityContextHolder.setContext(load(cookie)!!.getAttribute<SecurityContext>(CONTEXT)!!)
            try {
                currentActor.caller()
            } finally {
                SecurityContextHolder.clearContext()
            }
        }

    private fun <T> elsewhere(block: () -> T): T =
        Executors.newSingleThreadExecutor().use { it.submit(Callable { block() }).get(20, TimeUnit.SECONDS) }

    private fun create(cookie: Cookie) = failure { tokens.create(callerOf(cookie), everything) }

    private fun answers(cookie: Cookie) =
        mvc
            .perform(get("/api/v1/session").cookie(cookie))
            .andReturn()
            .response.status

    @Test
    fun `a fresh session creates tokens`() {
        assertThat(create(login())).isNull()
    }

    /** Nach dem Commit und vor dem Löschen der Sitzungen ist die alte Sitzung noch da und das Konto (wieder) `ACTIVE`. */
    @Test
    fun `between the commit and the deletion of the sessions no token is created`() {
        val link = links.issue(anna.id, null)
        val changes =
            mapOf(
                "redeemed link" to { links.redeem(link.token, PASSWORD) },
                "own password change" to { accounts.changePassword(anna.id, PASSWORD, PASSWORD) },
                "lock and unlock" to {
                    accounts.update(anna.id, null, AccountStatus.LOCKED, null)
                    accounts.update(anna.id, null, AccountStatus.ACTIVE, null)
                },
            )
        for ((name, change) in changes) {
            val cookie = login()
            var inBetween: Pair<String, Int>? = null
            TransactionTemplate(transactions).executeWithoutResult {
                TransactionSynchronizationManager.registerSynchronization(
                    object : TransactionSynchronization {
                        override fun getOrder() = Ordered.HIGHEST_PRECEDENCE

                        override fun afterCommit() {
                            inBetween = elsewhere { create(cookie) }
                        }
                    },
                )
                change()
            }
            assertThat(inBetween).describedAs(name).isEqualTo(ended)
            assertThat(tokenCount()).describedAs(name).isZero()
            assertThat(load(cookie)).describedAs(name).isNull()
        }
    }

    @Test
    fun `the session that changed the password goes on creating tokens`() {
        val caller = login()
        val other = callerOf(login())

        val renewed = changePassword(caller, "brand new password").sessionCookie()!!

        assertThat(answers(renewed)).isEqualTo(200)
        assertThat(create(renewed)).isNull()
        assertThat(failure { tokens.create(other, everything) }).isEqualTo(ended)
    }

    /** Sitzungen von vor V0031 tragen einen einfachen [User] ohne Stand der Anmeldedaten. */
    @Test
    fun `a session from before the update works, but creates tokens only after a new login or password change`() {
        val cookie = login()
        downgrade(sessions, cookie)

        assertThat(answers(cookie)).isEqualTo(200)
        assertThat(callerOf(cookie).credentialVersion).isNull()
        assertThat(create(cookie)).isEqualTo("token.loginOutdated" to 409)
        assertThat(tokenCount()).isZero()

        val renewed = changePassword(cookie, "brand new password").sessionCookie()!!
        assertThat(create(renewed)).isNull()
        assertThat(create(login("brand new password"))).isNull()
    }

    private fun <S : Session> downgrade(
        repository: FindByIndexNameSessionRepository<S>,
        cookie: Cookie,
    ) {
        val session = repository.findById(String(Base64.getDecoder().decode(cookie.value)))!!
        val user = User(anna.id.toString(), "", emptyList())
        session.setAttribute(CONTEXT, SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(user, null, emptyList())))
        repository.save(session)
    }

    private companion object {
        const val CONTEXT = "SPRING_SECURITY_CONTEXT"
    }
}
