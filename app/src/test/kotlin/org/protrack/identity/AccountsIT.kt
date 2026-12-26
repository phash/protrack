package org.protrack.identity

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.context.event.ApplicationEvents
import org.springframework.test.context.event.RecordApplicationEvents
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RecordApplicationEvents
class AccountsIT : PostgresTestBase() {
    @Autowired lateinit var accounts: Accounts

    @Autowired lateinit var encoder: PasswordEncoder

    @Autowired lateinit var events: ApplicationEvents

    @Autowired lateinit var links: PasswordLinks

    private fun activeAdmin(login: String): Account {
        val a = accounts.create(login, login, true)
        jdbc.sql("UPDATE app_user SET status = 'active' WHERE id = :id").param("id", a.id).update()
        return accounts.find(a.id)!!
    }

    private fun activeUser(
        login: String,
        password: String? = null,
    ): Account {
        val a = accounts.create(login, login, false)
        jdbc
            .sql("UPDATE app_user SET status = 'active', password_hash = :h WHERE id = :id")
            .param("id", a.id)
            .param("h", password?.let { encoder.encode(it) })
            .update()
        return accounts.find(a.id)!!
    }

    private fun updatedAt(id: UUID) =
        jdbc
            .sql("SELECT updated_at FROM app_user WHERE id = :id")
            .param("id", id)
            .query(java.sql.Timestamp::class.java)
            .single()

    private fun failure(block: () -> Unit) = catchThrowableOfType(IdentityException::class.java) { block() }

    @Test
    fun `create returns an invited account`() {
        val a = accounts.create("ada", "Ada L.", false)
        assertThat(a.status).isEqualTo(AccountStatus.INVITED)
        assertThat(a.isAdmin).isFalse()
        assertThat(accounts.find(a.id)).isEqualTo(a)
        assertThat(accounts.credentials(a.id)!!.passwordHash).isNull()
    }

    @Test
    fun `create rejects login differing only in case`() {
        accounts.create("ada", "Ada", false)
        val e = failure { accounts.create("Ada", "Ada 2", false) }
        assertThat(e.key).isEqualTo("user.loginTaken")
        assertThat(e.status).isEqualTo(409)
    }

    @Test
    fun `findByLogin ignores case`() {
        val a = accounts.create("Ada", "Ada", false)
        assertThat(accounts.findByLogin("ADA")?.id).isEqualTo(a.id)
        assertThat(accounts.findByLogin("nobody")).isNull()
    }

    @Test
    fun `list is sorted by lower login`() {
        accounts.create("bob", "Bob", false)
        accounts.create("Ada", "Ada", false)
        accounts.create("carl", "Carl", false)
        assertThat(accounts.list().map { it.login }).containsExactly("Ada", "bob", "carl")
    }

    @Test
    fun `update of unknown account is 404`() {
        val e = failure { accounts.update(UUID.randomUUID(), "x", null, null) }
        assertThat(e.key).isEqualTo("user.notFound")
        assertThat(e.status).isEqualTo(404)
    }

    @Test
    fun `update changes display name and sets updated_at`() {
        val a = accounts.create("ada", "Ada", false)
        val before = updatedAt(a.id)
        Thread.sleep(5)
        val updated = accounts.update(a.id, "Ada Lovelace", null, null)
        assertThat(updated.displayName).isEqualTo("Ada Lovelace")
        val after = updatedAt(a.id)
        assertThat(after).isAfter(before)
    }

    @Test
    fun `last active admin cannot be locked or demoted`() {
        val admin = activeAdmin("root")
        val locked = failure { accounts.update(admin.id, null, AccountStatus.LOCKED, null) }
        assertThat(locked.key).isEqualTo("user.lastAdmin")
        assertThat(locked.status).isEqualTo(409)
        val demoted = failure { accounts.update(admin.id, null, null, false) }
        assertThat(demoted.key).isEqualTo("user.lastAdmin")
        assertThat(accounts.find(admin.id)).isEqualTo(admin)
    }

    @Test
    fun `an admin can be demoted while another active admin exists`() {
        val a = activeAdmin("a")
        activeAdmin("b")
        assertThat(accounts.update(a.id, null, null, false).isAdmin).isFalse()
    }

    @Test
    fun `two concurrent demotions of the only two admins leave one admin`() {
        val a = activeAdmin("a")
        val b = activeAdmin("b")
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val futures =
                listOf(a, b).map { target ->
                    pool.submit<String?> {
                        start.await()
                        try {
                            accounts.update(target.id, null, null, false)
                            null
                        } catch (e: IdentityException) {
                            e.key
                        }
                    }
                }
            start.countDown()
            val results = futures.map { it.get() }
            assertThat(results.filterNotNull()).containsExactly("user.lastAdmin")
        } finally {
            pool.shutdownNow()
        }
        val remaining = jdbc.sql("SELECT count(*) FROM app_user WHERE is_admin AND status = 'active'").query(Long::class.java).single()
        assertThat(remaining).isEqualTo(1L)
    }

    /**
     * Jeder Eintrag in der Historie sperrt über seinen Fremdschlüssel das Konto des Handelnden (`FOR KEY SHARE`). Warteten
     * Änderungen an Konten darauf, entstünde mit zwei Tickets und einem weiteren Administrator ein Sperrkreis.
     */
    @Test
    fun `account changes do not wait for a transaction that only references the account`() {
        val admin = activeAdmin("a")
        val user = activeUser("ada", "correct horse battery")
        val pool = Executors.newSingleThreadExecutor()
        try {
            dataSource.connection.use { other ->
                other.autoCommit = false
                other.createStatement().use { it.execute("SELECT id FROM app_user FOR KEY SHARE") }
                val done =
                    pool.submit {
                        accounts.update(user.id, "Ada L.", null, null)
                        accounts.changePassword(user.id, "correct horse battery", "another horse battery")
                        links.issue(user.id, admin.id)
                    }
                try {
                    done.get(5, TimeUnit.SECONDS)
                } finally {
                    other.rollback()
                }
            }
        } finally {
            pool.shutdownNow()
        }
        assertThat(accounts.find(user.id)!!.displayName).isEqualTo("Ada L.")
    }

    @Test
    fun `locking publishes SessionsRevoked`() {
        activeAdmin("root")
        val u = activeUser("ada")
        accounts.update(u.id, null, AccountStatus.LOCKED, null)
        assertThat(accounts.find(u.id)!!.status).isEqualTo(AccountStatus.LOCKED)
        assertThat(events.stream(SessionsRevoked::class.java)).containsExactly(SessionsRevoked(u.id))
    }

    @Test
    fun `unlocking does not publish SessionsRevoked`() {
        val u = activeUser("ada", "correct horse battery")
        accounts.update(u.id, null, AccountStatus.LOCKED, null)
        assertThat(accounts.update(u.id, null, AccountStatus.ACTIVE, null).status).isEqualTo(AccountStatus.ACTIVE)
        assertThat(events.stream(SessionsRevoked::class.java).count()).isEqualTo(1L)
    }

    @Test
    fun `locked without password goes back to invited and not to active`() {
        val u = accounts.create("ada", "Ada", false)
        accounts.update(u.id, null, AccountStatus.LOCKED, null)
        assertThat(failure { accounts.update(u.id, null, AccountStatus.ACTIVE, null) }.key).isEqualTo("user.invalidTransition")
        assertThat(accounts.update(u.id, null, AccountStatus.INVITED, null).status).isEqualTo(AccountStatus.INVITED)
    }

    @Test
    fun `locked with password cannot go to invited`() {
        val u = activeUser("ada", "correct horse battery")
        accounts.update(u.id, null, AccountStatus.LOCKED, null)
        assertThat(failure { accounts.update(u.id, null, AccountStatus.INVITED, null) }.key).isEqualTo("user.invalidTransition")
    }

    @Test
    fun `invited cannot be set active by update`() {
        val u = accounts.create("ada", "Ada", false)
        val e = failure { accounts.update(u.id, null, AccountStatus.ACTIVE, null) }
        assertThat(e.key).isEqualTo("user.invalidTransition")
        assertThat(e.status).isEqualTo(409)
    }

    @Test
    fun `invited can be locked`() {
        val u = accounts.create("ada", "Ada", false)
        assertThat(accounts.update(u.id, null, AccountStatus.LOCKED, null).status).isEqualTo(AccountStatus.LOCKED)
    }

    @Test
    fun `changePassword stores a hash, ends other sessions and checks the old password`() {
        val u = activeUser("ada", "old password 123")
        accounts.changePassword(u.id, "old password 123", "new password 4567")
        assertThat(encoder.matches("new password 4567", accounts.credentials(u.id)!!.passwordHash)).isTrue()
        assertThat(accounts.credentials(u.id)!!.passwordHash).startsWith("{bcrypt}")
        assertThat(events.stream(SessionsRevoked::class.java)).containsExactly(SessionsRevoked(u.id, keepCurrentSession = true))
    }

    @Test
    fun `changePassword rejects wrong old password`() {
        val u = activeUser("ada", "old password 123")
        val e = failure { accounts.changePassword(u.id, "not the password", "new password 4567") }
        assertThat(e.key).isEqualTo("password.wrongOld")
        assertThat(e.status).isEqualTo(400)
        assertThat(encoder.matches("old password 123", accounts.credentials(u.id)!!.passwordHash)).isTrue()
        assertThat(events.stream(SessionsRevoked::class.java).count()).isZero()
    }

    @Test
    fun `changePassword applies the password policy`() {
        val u = activeUser("ada", "old password 123")
        assertThat(failure { accounts.changePassword(u.id, "old password 123", "short") }.key).isEqualTo("password.tooShort")
        assertThat(failure { accounts.changePassword(u.id, "old password 123", "ä".repeat(37)) }.key).isEqualTo("password.tooLong")
    }
}
