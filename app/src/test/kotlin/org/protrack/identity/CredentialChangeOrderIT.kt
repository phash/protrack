package org.protrack.identity

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.identity.internal.JdbcAccounts
import org.protrack.identity.internal.JdbcPasswordLinks
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationEventPublisher
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Während bcrypt rechnet, hält niemand eine Sperre: Eine Kontosperre kommt sofort durch und gewinnt, ohne Sperrkreis. */
class CredentialChangeOrderIT : PostgresTestBase() {
    @Autowired lateinit var accounts: Accounts

    @Autowired lateinit var links: PasswordLinks

    @Autowired lateinit var encoder: PasswordEncoder

    @Autowired lateinit var events: ApplicationEventPublisher

    @Autowired lateinit var transactions: PlatformTransactionManager

    /** Führt [change] in einer anderen Transaktion aus, sobald das neue Passwort gerechnet wird. */
    private inner class InterruptedEncoder(
        private val change: () -> Unit,
    ) : PasswordEncoder by encoder {
        /** false: [change] wartete auf eine Sperre dessen, der hier rechnet. */
        var gotThrough = false

        override fun encode(rawPassword: CharSequence?): String? {
            // Kein `use`: Es wartete auf [change], auch wenn das erst nach dieser Transaktion weiterkommt.
            val pool = Executors.newSingleThreadExecutor()
            val done = pool.submit { change() }
            pool.shutdown()
            gotThrough = runCatching { done.get(5, TimeUnit.SECONDS) }.isSuccess
            return encoder.encode(rawPassword)
        }
    }

    private fun lockingEncoder(userId: UUID) = InterruptedEncoder { accounts.update(userId, null, AccountStatus.LOCKED, null) }

    private fun active(): UUID {
        val id = accounts.create("ada", "Ada", false).id
        jdbc
            .sql("UPDATE app_user SET status = 'active', password_hash = :hash WHERE id = :id")
            .param("hash", encoder.encode(OLD))
            .param("id", id)
            .update()
        return id
    }

    private fun refusal(block: () -> Unit) =
        runCatching { TransactionTemplate(transactions).executeWithoutResult { block() } }
            .exceptionOrNull()
            .let { (it as? IdentityException)?.key ?: it }

    private fun assertLockedWithOldPassword(id: UUID) {
        val now = accounts.credentials(id)!!
        assertThat(now.status).isEqualTo(AccountStatus.LOCKED)
        assertThat(encoder.matches(OLD, now.passwordHash)).isTrue()
    }

    @Test
    fun `a lock gets through while a link is being redeemed`() {
        val id = active()
        val link = links.issue(id, null)
        val locking = lockingEncoder(id)
        val slow = JdbcPasswordLinks(jdbc, accounts, locking, events, Clock.systemUTC())

        assertThat(refusal { slow.redeem(link.token, "correct horse battery") }).isEqualTo("link.invalid")

        assertThat(locking.gotThrough).isTrue()
        assertLockedWithOldPassword(id)
    }

    @Test
    fun `a lock gets through while the own password is being changed`() {
        val id = active()
        val locking = lockingEncoder(id)
        val slow = JdbcAccounts(jdbc, locking, events)

        assertThat(refusal { slow.changePassword(id, OLD, "correct horse battery") }).isEqualTo("auth.required")

        assertThat(locking.gotThrough).isTrue()
        assertLockedWithOldPassword(id)
    }

    @Test
    fun `only one of two changes from the same old password counts`() {
        val id = active()
        val other = InterruptedEncoder { accounts.changePassword(id, OLD, "the other password") }
        val slow = JdbcAccounts(jdbc, other, events)

        assertThat(refusal { slow.changePassword(id, OLD, "correct horse battery") }).isEqualTo("password.wrongOld")

        assertThat(other.gotThrough).isTrue()
        assertThat(encoder.matches("the other password", accounts.credentials(id)!!.passwordHash)).isTrue()
    }

    private companion object {
        const val OLD = "old password 123"
    }
}
