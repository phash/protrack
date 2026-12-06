package org.protrack.perf.load

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

private class Counting(
    override val name: String,
    val fail: Boolean = false,
) : Operation {
    val calls = AtomicLong()

    override fun run(user: VirtualUser) {
        calls.incrementAndGet()
        if (fail) error("boom")
    }
}

private class Flaky(
    override val name: String,
) : Operation {
    val calls = AtomicLong()

    override fun run(user: VirtualUser) {
        if (calls.incrementAndGet() % 10 == 0L) error("every tenth call fails")
    }
}

class LoadDriverTest {
    private val users = List(4) { VirtualUser(it, UUID.randomUUID(), UUID.randomUUID(), java.util.SplittableRandom(it.toLong())) }

    private fun profile(mix: Map<String, Int>) = LoadProfile("T", 4, 0.8, 10, 1, 1, mix)

    private fun driver(
        ops: List<Operation>,
        mix: Map<String, Int>,
    ) = LoadDriver(ops, users, profile(mix), 1)

    @Test
    fun `cold run measures from the first operation`() {
        val a = Counting("a")
        val b = Counting("b")
        val stats = driver(listOf(a, b), mapOf("a" to 50, "b" to 50)).run(warm = false)
        assertThat(stats.map { it.name }).containsExactlyInAnyOrder("a", "b")
        assertThat(stats.sumOf { it.samples }.toLong()).isEqualTo(a.calls.get() + b.calls.get())
    }

    @Test
    fun `warm run discards the warm-up samples`() {
        val a = Counting("a")
        val stats = driver(listOf(a), mapOf("a" to 1)).run(warm = true)
        assertThat(stats.single().samples.toLong()).isLessThan(a.calls.get()).isGreaterThan(a.calls.get() / 4)
    }

    @Test
    fun `pacing bounds the rate`() {
        val a = Counting("a")
        driver(listOf(a), mapOf("a" to 1)).run(warm = false)
        assertThat(a.calls.get()).isBetween(200L, 440L)
    }

    @Test
    fun `a failing operation counts as error and does not stop the run`() {
        val a = Counting("a")
        val bad = Counting("bad", fail = true)
        assertThatThrownBy { driver(listOf(a, bad), mapOf("a" to 50, "bad" to 50)).run(warm = false) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("operation bad has errors only")
        assertThat(bad.calls.get()).isGreaterThan(10)
        assertThat(a.calls.get()).isGreaterThan(10)
    }

    @Test
    fun `an operation failing now and then keeps its samples and counts its errors`() {
        val flaky = Flaky("flaky")
        val stats = driver(listOf(flaky), mapOf("flaky" to 1)).run(warm = false).single()
        assertThat(stats.errors).isGreaterThan(0)
        assertThat((stats.samples + stats.errors).toLong()).isEqualTo(flaky.calls.get())
    }

    @Test
    fun `mix naming an unknown operation is rejected before the run`() {
        assertThatThrownBy { driver(listOf(Counting("a")), mapOf("zzz" to 1)) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("zzz")
    }
}
