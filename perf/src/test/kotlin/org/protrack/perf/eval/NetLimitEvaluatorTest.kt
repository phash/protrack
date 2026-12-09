package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.perf.result.Dataset
import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.OperationStats
import java.time.Instant

class NetLimitEvaluatorTest {
    private val budget = 100.0

    private fun r(
        n: Int,
        profile: String,
        state: String,
        run: Int,
        p95: Double,
    ) = MeasurementResult(
        suite = "rechenkern",
        task = "S0-8",
        gitCommit = "0".repeat(40),
        startedAt = Instant.parse("2026-12-09T10:00:00Z"),
        durationSec = 1.0,
        hardwareProfile = profile,
        state = state,
        run = run,
        dataset = Dataset("net", 1, 0, n),
        environment = mapOf("host" to "testbox", "cpuLimit" to "1", "memoryLimit" to "1536m", "budgetsSha256" to "a".repeat(64)),
        operations = listOf(OperationStats("planning.recalculate", "ms", 30, 0, p95, p95, p95, p95, p95)),
        gauges = emptyList(),
    )

    private fun all(p95: (Int) -> Double): List<MeasurementResult> =
        NetLimitEvaluator.SIZES.flatMap { n ->
            listOf("S", "M").flatMap { profile ->
                listOf("cold", "warm").flatMap { state -> (1..3).map { run -> r(n, profile, state, run, p95(n)) } }
            }
        }

    private fun List<MeasurementResult>.replace(
        n: Int,
        profile: String,
        state: String,
        run: Int,
        p95: Double,
    ) = map {
        if (it.dataset.networkTasks == n && it.hardwareProfile == profile && it.state == state && it.run == run) {
            r(n, profile, state, run, p95)
        } else {
            it
        }
    }

    @Test
    fun `the limit is the largest size whose every S run keeps the budget`() {
        assertThat(all { n -> n / 100.0 }).hasSize(72)
        assertThat(NetLimitEvaluator.netLimit(all { n -> n / 100.0 }, budget)).isEqualTo(10_000)
    }

    @Test
    fun `a single slow S run of a size ends the limit below it`() {
        assertThat(NetLimitEvaluator.netLimit(all { 10.0 }.replace(5_000, "S", "cold", 2, 500.0), budget)).isEqualTo(2_000)
    }

    @Test
    fun `a larger size that holds does not rescue a smaller one that fails`() {
        assertThat(NetLimitEvaluator.netLimit(all { n -> if (n == 2_000) 500.0 else 10.0 }, budget)).isEqualTo(1_000)
    }

    @Test
    fun `M runs do not decide the limit`() {
        val results = all { 10.0 }.map { if (it.hardwareProfile == "M") r(it.dataset.networkTasks!!, "M", it.state, it.run, 900.0) else it }
        assertThat(NetLimitEvaluator.netLimit(results, budget)).isEqualTo(50_000)
    }

    /** Independent review of task 31: a missing measurement must not count as a kept budget (like G3, "nicht gemessen"). */
    @Test
    fun `a size without all six S runs ends the limit below it`() {
        val gap =
            all { 10.0 }.filterNot {
                it.dataset.networkTasks == 10_000 && it.hardwareProfile == "S" && it.state == "warm" && it.run == 3
            }
        assertThat(NetLimitEvaluator.netLimit(gap, budget)).isEqualTo(5_000)
        assertThat(NetLimitEvaluator.netLimit(all { 10.0 }.filter { it.dataset.networkTasks!! <= 5_000 }, budget)).isEqualTo(5_000)
        assertThat(NetLimitEvaluator.netLimit(emptyList(), budget)).isNull()
    }

    @Test
    fun `no limit if the smallest size fails`() {
        assertThat(NetLimitEvaluator.netLimit(all { 500.0 }, budget)).isNull()
    }

    @Test
    fun `completeness names every missing or duplicate run`() {
        assertThat(NetLimitEvaluator.completeness(all { 10.0 })).isEmpty()
        val missing =
            all { 10.0 }.filterNot {
                it.dataset.networkTasks == 20_000 && it.hardwareProfile == "M" && it.state == "warm" && it.run == 3
            }
        assertThat(NetLimitEvaluator.completeness(missing)).containsExactly("missing: tasks=20000 profile=M state=warm run=3")
        val duplicate = all { 10.0 } + r(1_000, "S", "cold", 1, 10.0)
        assertThat(NetLimitEvaluator.completeness(duplicate)).containsExactly("duplicate: tasks=1000 profile=S state=cold run=1")
    }

    @Test
    fun `the report lists the worst run per size and ends with the limit`() {
        val report = NetLimitEvaluator.report(all { n -> n / 100.0 }, budget)
        assertThat(report.lines()).contains("| 20000 | S | cold | 200.0 | 200.0 | 100.0 | nein |")
        assertThat(report.lines().last { it.isNotBlank() }).isEqualTo("Netzlimit: 10000 Aufgaben")
        assertThat(NetLimitEvaluator.report(all { 500.0 }, budget).lines().last { it.isNotBlank() })
            .isEqualTo("Netzlimit: unter 1000 Aufgaben")
    }
}
