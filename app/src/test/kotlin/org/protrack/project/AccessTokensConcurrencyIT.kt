package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.identity.AccountStatus
import org.protrack.testsupport.whileOpen
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** [whileOpen] schreibt die erste Transaktion erst fest, wenn die zweite nachweislich auf sie wartet. */
class AccessTokensConcurrencyIT : AccessTokensTestBase() {
    @Autowired lateinit var transactions: PlatformTransactionManager

    private val ended = "auth.required" to 401

    private fun <T> whileOpen(
        first: () -> Unit,
        second: () -> T,
    ): T = whileOpen(transactions, jdbc, first, second)

    private fun validTokens() =
        jdbc.sql("SELECT count(*) FROM access_token WHERE revoked_at IS NULL AND expires_at > now()").query(Int::class.java).single()

    private fun lock() = accounts.update(anna.id, null, AccountStatus.LOCKED, null)

    @Test
    fun `the last free place goes to one of two`() {
        repeat(49) { data.token(anna.id) }

        val second = whileOpen({ tokens.create(anna, everything) }) { failure { tokens.create(anna, everything) } }

        assertThat(second).isEqualTo("token.limitReached" to 409)
        assertThat(validTokens()).isEqualTo(50)
    }

    @Test
    fun `many at once never exceed the limit`() {
        repeat(45) { data.token(anna.id) }
        val start = CountDownLatch(1)

        val results =
            Executors.newFixedThreadPool(8).use { pool ->
                val calls =
                    List(12) {
                        pool.submit(
                            Callable {
                                start.await()
                                failure { tokens.create(anna, everything) }
                            },
                        )
                    }
                start.countDown()
                calls.map { it.get(60, TimeUnit.SECONDS) }
            }

        assertThat(results.count { it == null }).isEqualTo(5)
        assertThat(results.filterNotNull()).hasSize(7).containsOnly("token.limitReached" to 409)
        assertThat(validTokens()).isEqualTo(50)
    }

    @Test
    fun `a token does not survive a lock of the account at the same moment`() {
        whileOpen({ tokens.create(anna, everything) }) { lock() }
        assertThat(tokenCount()).isEqualTo(1)
        assertThat(validTokens()).isZero()

        accounts.update(anna.id, null, AccountStatus.ACTIVE, null)
        val refused = whileOpen({ lock() }) { failure { tokens.create(anna, everything) } }
        assertThat(refused).isEqualTo(ended)
        assertThat(validTokens()).isZero()
    }

    /** Nach dem Link ist das Konto weiter `ACTIVE`; der wartende Aufruf stammt aber noch aus einer Sitzung von vorher. */
    @Test
    fun `a token does not survive a redeemed link at the same moment`() {
        val link = links.issue(anna.id, null)
        whileOpen({ tokens.create(anna, everything) }) { links.redeem(link.token, "correct horse battery") }
        assertThat(tokenCount()).isEqualTo(1)
        assertThat(validTokens()).isZero()

        val next = links.issue(anna.id, null)
        val refused =
            whileOpen({ links.redeem(next.token, "correct horse battery 2") }) { failure { tokens.create(anna, everything) } }
        assertThat(refused).isEqualTo(ended)
        assertThat(validTokens()).isZero()
        assertThat(failure { tokens.create(anna, everything) }).isNull()
    }

    @Test
    fun `if the lock fails, the tokens stay`() {
        val token = tokens.create(anna, everything).token
        TransactionTemplate(transactions).execute {
            lock()
            assertThat(token.canView()).isFalse()
            it.setRollbackOnly()
        }
        assertThat(token.canView()).isTrue()
    }

    /** Review Focus 2: Die nächste Rechteprüfung desselben Aufrufs sieht Widerruf, Projektsperre, Grenze und verlorenes Recht. */
    @Test
    fun `a running call loses its rights at the next check`() {
        val endings =
            mapOf<String, (AccessToken) -> Unit>(
                "revoked" to { tokens.revoke(caller(anna), it.id) },
                "blocked" to { tokens.block(bert, project.id, it.id) },
                "limit" to { data.agentLimit(project.id, AgentLimitMode.OFF) },
                "membership" to { jdbc.sql("DELETE FROM group_member").update() },
            )
        for ((name, end) in endings) {
            val token = tokens.create(anna, everything).token
            data.tokenUse(project.id, token.id)
            val seen =
                TransactionTemplate(transactions).execute {
                    val before = token.canView()
                    Executors.newSingleThreadExecutor().use { it.submit { end(token) }.get(20, TimeUnit.SECONDS) }
                    before to token.canView()
                }
            assertThat(seen).describedAs(name).isEqualTo(true to false)
            data.agentLimit(project.id)
        }
    }
}
