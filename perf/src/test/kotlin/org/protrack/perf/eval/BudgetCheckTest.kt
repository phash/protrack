package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.perf.result.Dataset
import org.protrack.perf.result.Gauge
import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.OperationStats
import java.time.Instant
import java.time.LocalDate

class BudgetCheckTest {
    private val budgets =
        Budgets(
            1,
            "0002",
            LocalDate.parse("2026-12-20"),
            listOf("S", "M").associateWith {
                ProfileBudgets(
                    Budgets.OPERATIONS.associateWith { OperationBudget(100.0, 300.0) },
                    Budgets.GAUGES.associateWith { GaugeBudget(1000.0) },
                )
            },
        )

    private fun result(
        run: Int,
        p95: Double,
        p99: Double = 200.0,
        state: String = "warm",
        errors: Int = 0,
        suite: String = "baseline",
        profile: String = "S",
        gauge: Double = 10.0,
    ) = MeasurementResult(
        suite = suite,
        task = "S0-4",
        gitCommit = "0".repeat(40),
        startedAt = Instant.parse("2026-12-18T10:00:00Z"),
        durationSec = 300.0,
        hardwareProfile = profile,
        state = state,
        run = run,
        dataset = Dataset("arch-1m", 1, 1_000_000),
        environment = mapOf("host" to "h", "cpuLimit" to "c", "memoryLimit" to "m"),
        operations = listOf(OperationStats("workitem.get", "ms", 1000, errors, 1.0, 10.0, p95, p99, 400.0)),
        gauges = listOf(Gauge("db.total.bytes", "bytes", gauge)),
    )

    private fun check(vararg r: MeasurementResult) = BudgetCheck.check(budgets, r.toList(), setOf("baseline"), "S")

    private fun line(
        lines: List<BudgetLine>,
        name: String,
        kind: String,
    ) = lines.single { it.name == name && it.kind == kind }

    @Test
    fun `value at the budget holds, just above violates, the worst warm run counts`() {
        val held = line(check(result(1, 80.0), result(2, 100.0), result(3, 90.0)), "workitem.get", "p95")
        assertThat(held.measured).isEqualTo(100.0)
        assertThat(held.verdict).isEqualTo(Verdict.HELD)
        val violated = line(check(result(1, 80.0), result(2, 100.1), result(3, 90.0)), "workitem.get", "p95")
        assertThat(violated.verdict).isEqualTo(Verdict.VIOLATED)
        assertThat(violated.source).containsExactly("baseline-S-warm-1.json", "baseline-S-warm-2.json", "baseline-S-warm-3.json")
    }

    @Test
    fun `p99 is checked on its own`() {
        val lines = check(result(1, 50.0, p99 = 301.0))
        assertThat(line(lines, "workitem.get", "p95").verdict).isEqualTo(Verdict.HELD)
        assertThat(line(lines, "workitem.get", "p99").verdict).isEqualTo(Verdict.VIOLATED)
    }

    @Test
    fun `cold runs, other profiles and other suites are ignored`() {
        val l =
            line(
                check(
                    result(1, 50.0),
                    result(1, 999.0, state = "cold"),
                    result(2, 999.0, profile = "M"),
                    result(3, 999.0, suite = "runtime-a"),
                ),
                "workitem.get",
                "p95",
            )
        assertThat(l.measured).isEqualTo(50.0)
        assertThat(l.verdict).isEqualTo(Verdict.HELD)
    }

    @Test
    fun `an error in any warm run violates the operation`() {
        assertThat(line(check(result(1, 50.0), result(2, 50.0, errors = 1)), "workitem.get", "p95").verdict).isEqualTo(Verdict.VIOLATED)
    }

    @Test
    fun `unmeasured operations and gauges are reported, not passed`() {
        val lines = check(result(1, 50.0))
        val transition = line(lines, "workflow.transition", "p95")
        assertThat(transition.measured).isNull()
        assertThat(transition.verdict).isEqualTo(Verdict.NOT_MEASURED)
        assertThat(line(lines, "outbox.backlog.max", "gauge").verdict).isEqualTo(Verdict.NOT_MEASURED)
        assertThat(line(lines, "db.total.bytes", "gauge").verdict).isEqualTo(Verdict.HELD)
        assertThat(lines).hasSize(13 * 2 + 5)
    }

    @Test
    fun `gauge above its maximum violates`() {
        assertThat(line(check(result(1, 50.0, gauge = 1000.5)), "db.total.bytes", "gauge").verdict).isEqualTo(Verdict.VIOLATED)
    }
}
