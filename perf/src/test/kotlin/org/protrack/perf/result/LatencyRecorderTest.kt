package org.protrack.perf.result

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.Random
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class LatencyRecorderTest {
    private fun ms(v: Long) = v * 1_000_000

    @Test
    fun `nearest rank over 1 to 100 ms`() {
        val recorder = LatencyRecorder("workitem.get")
        (1L..100L).shuffled(Random(1)).forEach { recorder.record(ms(it)) }

        val s = recorder.stats()

        assertThat(s.name).isEqualTo("workitem.get")
        assertThat(s.unit).isEqualTo("ms")
        assertThat(s.samples).isEqualTo(100)
        assertThat(s.errors).isEqualTo(0)
        assertThat(listOf(s.min, s.p50, s.p95, s.p99, s.max)).containsExactly(1.0, 50.0, 95.0, 99.0, 100.0)
    }

    @Test
    fun `three samples round up to the next rank`() {
        val recorder = LatencyRecorder("workitem.get")
        listOf(10L, 20L, 30L).forEach { recorder.record(ms(it)) }

        val s = recorder.stats()

        assertThat(listOf(s.p50, s.p95, s.p99)).containsExactly(20.0, 30.0, 30.0)
    }

    @Test
    fun `single sample fills every percentile and keeps sub-millisecond precision`() {
        val recorder = LatencyRecorder("workitem.get")
        recorder.record(1_500_000)

        val s = recorder.stats()

        assertThat(listOf(s.min, s.p50, s.p95, s.p99, s.max)).containsExactly(1.5, 1.5, 1.5, 1.5, 1.5)
    }

    @Test
    fun `errors are counted without a sample`() {
        val recorder = LatencyRecorder("workitem.get")
        recorder.record(ms(1))
        recorder.recordError()
        recorder.recordError()

        val s = recorder.stats()

        assertThat(s.samples).isEqualTo(1)
        assertThat(s.errors).isEqualTo(2)
    }

    @Test
    fun `no samples is an error`() {
        assertThatThrownBy { LatencyRecorder("workitem.get").stats() }
            .isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `concurrent recording loses nothing`() {
        val recorder = LatencyRecorder("workitem.get")
        val pool = Executors.newFixedThreadPool(8)
        repeat(8) { t ->
            pool.execute { repeat(10_000) { i -> recorder.record(ms((t * 10_000L + i) % 100 + 1)) } }
        }
        pool.shutdown()
        assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue()

        assertThat(recorder.stats().samples).isEqualTo(80_000)
    }
}
