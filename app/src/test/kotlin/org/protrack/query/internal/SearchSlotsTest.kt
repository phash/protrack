package org.protrack.query.internal

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.query.QueryException
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SearchSlotsTest {
    private val anna = UUID.randomUUID()
    private val ben = UUID.randomUUID()

    private fun slots(
        perServer: Int,
        wait: Duration = Duration.ofMillis(50),
    ) = SearchSlots(SearchLimits(perServer, wait = wait))

    /** Hält je Konto in [accounts] einen Platz, während [block] läuft; danach sind alle wieder frei. */
    private fun SearchSlots.whileHeld(
        vararg accounts: UUID,
        block: () -> Unit,
    ) {
        val held = CountDownLatch(accounts.size)
        val release = CountDownLatch(1)
        Executors.newVirtualThreadPerTaskExecutor().use { pool ->
            val holders =
                accounts.map { account ->
                    pool.submit(
                        Callable {
                            use(account) {
                                held.countDown()
                                check(release.await(20, TimeUnit.SECONDS))
                            }
                        },
                    )
                }
            try {
                assertThat(held.await(10, TimeUnit.SECONDS)).isTrue()
                block()
            } finally {
                release.countDown()
            }
            holders.forEach { it.get(10, TimeUnit.SECONDS) }
        }
    }

    private fun SearchSlots.refuses(account: UUID) {
        val e = catchThrowableOfType(QueryException::class.java) { use(account) { error("ran") } }
        assertThat(listOf(e.key, e.status)).containsExactly("query.tooMany", 429)
    }

    @Test
    fun `an account runs three queries at once, others are not affected`() {
        val slots = slots(perServer = 10)
        slots.whileHeld(anna, anna, anna) {
            slots.refuses(anna)
            assertThat(slots.use(ben) { "ok" }).isEqualTo("ok")
        }
        slots.whileHeld(anna, anna, anna) {}
    }

    /** Alle Tokens eines Kontos teilen sich zwei Plätze; die drei der Oberfläche bleiben davon frei, und umgekehrt (Spec S1-7 4.4). */
    @Test
    fun `the tokens of an account share two places of their own`() {
        val slots = slots(perServer = 10)

        fun refusesTokens(account: UUID) =
            assertThat(catchThrowableOfType(QueryException::class.java) { slots.use(account, byToken = true) { error("ran") } }.key)
                .isEqualTo("query.tooMany")
        slots.use(anna, byToken = true) {
            slots.use(anna, byToken = true) {
                refusesTokens(anna)
                assertThat(slots.use(ben, byToken = true) { "ok" }).isEqualTo("ok")
                slots.whileHeld(anna, anna, anna) {
                    slots.refuses(anna)
                    refusesTokens(anna)
                }
            }
            assertThat(slots.use(anna, byToken = true) { "ok" }).isEqualTo("ok")
        }
        assertThat(slots.knownAccounts).isZero()
    }

    @Test
    fun `tokens count towards the places of the server`() {
        val slots = slots(perServer = 2)
        slots.use(anna, byToken = true) {
            slots.use(ben) { slots.refuses(UUID.randomUUID()) }
        }
    }

    @Test
    fun `the server runs at most its number of queries, whoever asks`() {
        val slots = slots(perServer = 2)
        slots.whileHeld(anna, ben) {
            slots.refuses(UUID.randomUUID())
            // Wer am Server scheitert, gibt den Platz des Kontos zurück.
            repeat(5) { slots.refuses(anna) }
        }
        slots.whileHeld(anna, anna) {}
    }

    @Test
    fun `an account that waits takes no place from the others`() {
        val slots = slots(perServer = 4, wait = Duration.ofSeconds(10))
        Executors.newVirtualThreadPerTaskExecutor().use { pool ->
            lateinit var fourth: java.util.concurrent.Future<String>
            slots.whileHeld(anna, anna, anna) {
                val started = CountDownLatch(1)
                fourth =
                    pool.submit(
                        Callable {
                            started.countDown()
                            slots.use(anna) { "later" }
                        },
                    )
                started.await()
                repeat(20) { assertThat(slots.use(ben) { "ok" }).isEqualTo("ok") }
                assertThat(fourth.isDone).isFalse()
            }
            assertThat(fourth.get(10, TimeUnit.SECONDS)).isEqualTo("later")
        }
    }

    @Test
    fun `an error and an interrupt free both places`() {
        val slots = slots(perServer = 1)
        repeat(5) { assertThatThrownBy { slots.use(anna) { error("broken") } }.hasMessage("broken") }
        repeat(5) { assertThatThrownBy { slots.use(anna) { throw StackOverflowError() } }.isInstanceOf(StackOverflowError::class.java) }
        slots.whileHeld(anna) {
            Thread.currentThread().interrupt()
            slots.refuses(anna)
            assertThat(Thread.interrupted()).isTrue()
        }
        assertThat(slots.use(anna) { "ok" }).isEqualTo("ok")
    }

    @Test
    fun `no account is remembered once its queries are done`() {
        val slots = slots(perServer = 2)
        repeat(100) { slots.use(UUID.randomUUID()) { } }
        slots.whileHeld(anna, ben) { assertThat(slots.knownAccounts).isEqualTo(2) }
        assertThat(slots.knownAccounts).isZero()
    }
}
