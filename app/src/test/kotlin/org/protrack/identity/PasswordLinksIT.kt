package org.protrack.identity

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.context.event.ApplicationEvents
import org.springframework.test.context.event.RecordApplicationEvents
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.HexFormat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class MutableClock : Clock() {
    @Volatile var now: Instant = Instant.now()

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId?): Clock = this

    override fun instant(): Instant = now
}

@TestConfiguration(proxyBeanMethods = false)
class TestClockConfig {
    @Bean @Primary
    fun testClock(): MutableClock = MutableClock()
}

@Import(TestClockConfig::class)
@RecordApplicationEvents
class PasswordLinksIT : PostgresTestBase() {
    @Autowired lateinit var links: PasswordLinks

    @Autowired lateinit var accounts: Accounts

    @Autowired lateinit var encoder: PasswordEncoder

    @Autowired lateinit var clock: MutableClock

    @Autowired lateinit var events: ApplicationEvents

    @BeforeEach
    fun resetClock() {
        clock.now = Instant.now().truncatedTo(ChronoUnit.MICROS)
    }

    private fun failure(block: () -> Unit) = catchThrowableOfType(IdentityException::class.java) { block() }

    private fun sha256Hex(s: String) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.toByteArray()))

    private fun invited(login: String = "ada") = accounts.create(login, login, false)

    private fun active(login: String = "bob"): Account {
        val a = accounts.create(login, login, false)
        jdbc
            .sql("UPDATE app_user SET status = 'active', password_hash = :h WHERE id = :id")
            .param("id", a.id)
            .param("h", encoder.encode("old password 123"))
            .update()
        return accounts.find(a.id)!!
    }

    @Test
    fun `issued token is stored only as sha256 hash`() {
        val u = invited()
        val link = links.issue(u.id, null)
        val stored =
            jdbc
                .sql("SELECT token_hash FROM password_link WHERE user_id = :id")
                .param("id", u.id)
                .query(String::class.java)
                .single()
        assertThat(stored).isNotEqualTo(link.token).isEqualTo(sha256Hex(link.token))
        assertThat(link.token).matches("[A-Za-z0-9_-]{43}")
        assertThat(link.expiresAt).isEqualTo(clock.now.plus(Duration.ofDays(7)))
        assertThat(links.inspect(link.token)).isEqualTo(LinkInfo("ada", LinkPurpose.INVITE))
    }

    @Test
    fun `redeem activates invited account and sets password`() {
        val u = invited()
        val link = links.issue(u.id, null)
        val acc = links.redeem(link.token, "correct horse battery")
        assertThat(acc.status).isEqualTo(AccountStatus.ACTIVE)
        assertThat(encoder.matches("correct horse battery", accounts.credentials(u.id)!!.passwordHash)).isTrue()
    }

    @Test
    fun `redeem twice fails with link_invalid`() {
        val link = links.issue(invited().id, null)
        links.redeem(link.token, "correct horse battery")
        val e = failure { links.redeem(link.token, "correct horse battery 2") }
        assertThat(e.key).isEqualTo("link.invalid")
        assertThat(e.status).isEqualTo(410)
        assertThat(failure { links.inspect(link.token) }.key).isEqualTo("link.invalid")
    }

    @Test
    fun `unknown token is invalid`() {
        assertThat(failure { links.inspect("nope") }.key).isEqualTo("link.invalid")
        assertThat(failure { links.redeem("nope", "correct horse battery") }.key).isEqualTo("link.invalid")
    }

    @Test
    fun `concurrent redeem succeeds exactly once`() {
        val link = links.issue(invited().id, null)
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val futures =
                listOf("first password 123", "second password 12").map { pw ->
                    pool.submit<String?> {
                        start.await()
                        try {
                            links.redeem(link.token, pw)
                            null
                        } catch (e: IdentityException) {
                            e.key
                        }
                    }
                }
            start.countDown()
            assertThat(futures.map { it.get() }.filterNotNull()).containsExactly("link.invalid")
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `expired link is invalid`() {
        val link = links.issue(invited().id, null)
        clock.now = clock.now.plus(Duration.ofDays(7)).plusSeconds(1)
        assertThat(failure { links.inspect(link.token) }.key).isEqualTo("link.invalid")
        assertThat(failure { links.redeem(link.token, "correct horse battery") }.key).isEqualTo("link.invalid")
    }

    @Test
    fun `new link invalidates older open link`() {
        val u = invited()
        val old = links.issue(u.id, null)
        val new = links.issue(u.id, null)
        assertThat(failure { links.inspect(old.token) }.key).isEqualTo("link.invalid")
        assertThat(links.inspect(new.token).login).isEqualTo("ada")
    }

    @Test
    fun `reset on active account keeps status and ends sessions`() {
        val u = active()
        val link = links.issue(u.id, null)
        assertThat(links.inspect(link.token).purpose).isEqualTo(LinkPurpose.RESET)
        val acc = links.redeem(link.token, "brand new password")
        assertThat(acc.status).isEqualTo(AccountStatus.ACTIVE)
        assertThat(encoder.matches("brand new password", accounts.credentials(u.id)!!.passwordHash)).isTrue()
        assertThat(events.stream(SessionsRevoked::class.java)).containsExactly(SessionsRevoked(u.id))
    }

    @Test
    fun `link for locked account cannot be issued`() {
        val u = invited()
        accounts.update(u.id, null, AccountStatus.LOCKED, null)
        assertThat(failure { links.issue(u.id, null) }.key).isEqualTo("user.invalidTransition")
    }

    @Test
    fun `open link of account locked afterwards is invalid`() {
        val u = invited()
        val link = links.issue(u.id, null)
        accounts.update(u.id, null, AccountStatus.LOCKED, null)
        assertThat(failure { links.inspect(link.token) }.key).isEqualTo("link.invalid")
        assertThat(failure { links.redeem(link.token, "correct horse battery") }.key).isEqualTo("link.invalid")
        assertThat(accounts.find(u.id)!!.status).isEqualTo(AccountStatus.LOCKED)
    }

    @Test
    fun `redeem enforces password policy and keeps link usable`() {
        val link = links.issue(invited().id, null)
        assertThat(failure { links.redeem(link.token, "elevenchars") }.key).isEqualTo("password.tooShort")
        assertThat(links.inspect(link.token).login).isEqualTo("ada")
        assertThat(links.redeem(link.token, "twelve chars!").status).isEqualTo(AccountStatus.ACTIVE)
    }

    @Test
    fun `issue records creator and unknown user is not found`() {
        val admin = active("root")
        val u = invited()
        links.issue(u.id, admin.id)
        val by =
            jdbc
                .sql("SELECT created_by FROM password_link WHERE user_id = :id")
                .param("id", u.id)
                .query(java.util.UUID::class.java)
                .single()
        assertThat(by).isEqualTo(admin.id)
        assertThat(failure { links.issue(java.util.UUID.randomUUID(), null) }.key).isEqualTo("user.notFound")
    }

    @Test
    fun `link issued before lock stays invalid after unlock`() {
        val u = active()
        val link = links.issue(u.id, null)
        accounts.update(u.id, null, AccountStatus.LOCKED, null)
        accounts.update(u.id, null, AccountStatus.ACTIVE, null)
        assertThat(failure { links.inspect(link.token) }.key).isEqualTo("link.invalid")
        assertThat(failure { links.redeem(link.token, "correct horse battery") }.key).isEqualTo("link.invalid")
    }

    @Test
    fun `own password change invalidates open reset link`() {
        val u = active()
        val link = links.issue(u.id, null)
        accounts.changePassword(u.id, "old password 123", "brand new password")
        assertThat(failure { links.inspect(link.token) }.key).isEqualTo("link.invalid")
    }
}
