package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.protrack.perf.result.Dataset
import org.protrack.perf.result.Gauge
import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.OperationStats
import org.protrack.workflow.RuntimeVariant
import java.time.Instant
import java.time.LocalDate

class RuntimeRuleTest {
    private val budgets =
        Budgets(
            1,
            "0002",
            LocalDate.parse("2026-12-20"),
            listOf("S", "M").associateWith {
                ProfileBudgets(
                    Budgets.OPERATIONS.associateWith { OperationBudget(100.0, 300.0) },
                    mapOf(
                        "engine.tables.rows" to GaugeBudget(3_500_000.0),
                        "engine.tables.bytes" to GaugeBudget(2_147_483_648.0),
                        "engine.tables.dead_tuple_ratio" to GaugeBudget(0.2),
                        "db.total.bytes" to GaugeBudget(21_474_836_480.0),
                        "outbox.backlog.max" to GaugeBudget(1000.0),
                    ),
                )
            },
        )
    private val equalCases = MigrationErrorCases(a = listOf("x", "y"), b = listOf("x", "y"))
    private val oneMoreInA = MigrationErrorCases(a = listOf("x", "y", "z"), b = listOf("x", "y"))

    /** Three warm runs of [suite] on [profile] with workflow.transition and the three engine gauges; [bytes] per run 1 to 3. */
    private fun runs(
        suite: String,
        profile: String,
        transitionP95: Double,
        rows: Double,
        bytes: List<Double>,
        deadRatio: Double,
    ): List<MeasurementResult> =
        (1..3).map { run ->
            MeasurementResult(
                suite = suite,
                task = "S0-6b",
                gitCommit = "a".repeat(40),
                startedAt = Instant.parse("2026-12-21T10:00:00Z"),
                durationSec = 420.0,
                hardwareProfile = profile,
                state = "warm",
                run = run,
                dataset = Dataset("arch-1m", 1, 1_000_000),
                environment = mapOf("host" to "t", "cpuLimit" to "x", "memoryLimit" to "y"),
                operations =
                    listOf(
                        OperationStats("workflow.transition", "ms", 1000, 0, 1.0, 10.0, transitionP95, transitionP95, transitionP95),
                    ),
                gauges =
                    listOf(
                        Gauge("engine.tables.rows", "rows", rows),
                        Gauge("engine.tables.bytes", "bytes", bytes[run - 1]),
                        Gauge("engine.tables.dead_tuple_ratio", "ratio", deadRatio),
                    ),
            )
        }

    private fun good(
        p95S: Double = 100.0,
        p95M: Double = 100.0,
        rows: Double = 3_000_000.0,
        bytes: List<Double> = listOf(1.0e9, 1.05e9, 1.10e9),
        dead: Double = 0.2,
    ) = runs("runtime-a", "S", p95S, rows, bytes, dead) + runs("runtime-a", "M", p95M, rows, bytes, dead) +
        runs("runtime-b", "S", 50.0, 0.0, listOf(0.0, 0.0, 0.0), 0.0) + runs("runtime-b", "M", 50.0, 0.0, listOf(0.0, 0.0, 0.0), 0.0)

    private val withoutA = good().filter { it.suite != "runtime-a" }

    @Test
    fun `A holds when all three conditions hold at their limits`() {
        val d = RuntimeRule.decide(budgets, good(), equalCases)
        assertThat(listOf(d.condition1.verdict, d.condition2.verdict, d.condition3.verdict)).containsOnly(Verdict.HELD)
        assertThat(d.variant).isEqualTo(RuntimeVariant.A_ALWAYS_ENGINE)
        assertThat(d.condition3.note).isEqualTo("A = 2, B = 2")
    }

    @Test
    fun `transition p95 above budget on S alone gives B`() {
        val d = RuntimeRule.decide(budgets, good(p95S = 100.1), equalCases)
        assertThat(d.condition1.verdict).isEqualTo(Verdict.VIOLATED)
        assertThat(d.variant).isEqualTo(RuntimeVariant.B_ENGINE_ON_DEMAND)
    }

    @Test
    fun `transition p95 above budget on M alone gives B`() {
        assertThat(RuntimeRule.decide(budgets, good(p95M = 100.1), equalCases).variant).isEqualTo(RuntimeVariant.B_ENGINE_ON_DEMAND)
    }

    @Test
    fun `engine rows above the size budget give B`() {
        val d = RuntimeRule.decide(budgets, good(rows = 3_500_001.0), equalCases)
        assertThat(d.condition2.verdict).isEqualTo(Verdict.VIOLATED)
        assertThat(d.variant).isEqualTo(RuntimeVariant.B_ENGINE_ON_DEMAND)
    }

    @Test
    fun `engine bytes above the size budget give B`() {
        val d = RuntimeRule.decide(budgets, good(bytes = listOf(2.2e9, 2.2e9, 2.2e9)), equalCases)
        assertThat(d.condition2.verdict).isEqualTo(Verdict.VIOLATED)
    }

    @Test
    fun `dead tuples above the autovacuum limit give B`() {
        val d = RuntimeRule.decide(budgets, good(dead = 0.21), equalCases)
        assertThat(d.condition2.verdict).isEqualTo(Verdict.VIOLATED)
    }

    @Test
    fun `growth of more than ten percent between warm run 1 and 3 gives B`() {
        val d = RuntimeRule.decide(budgets, good(bytes = listOf(1.0e9, 1.05e9, 1.11e9)), equalCases)
        assertThat(d.condition2.verdict).isEqualTo(Verdict.VIOLATED)
        assertThat(d.condition2.note).contains("1.11")
    }

    @Test
    fun `one more error case in A than in B gives B`() {
        val d = RuntimeRule.decide(budgets, good(), oneMoreInA)
        assertThat(d.condition3.verdict).isEqualTo(Verdict.VIOLATED)
        assertThat(d.condition3.note).isEqualTo("A = 3, B = 2")
        assertThat(d.condition1.verdict).isEqualTo(Verdict.HELD)
        assertThat(d.condition2.verdict).isEqualTo(Verdict.HELD)
        assertThat(d.variant).isEqualTo(RuntimeVariant.B_ENGINE_ON_DEMAND)
    }

    @Test
    fun `fewer error cases in A than in B still hold`() {
        val d = RuntimeRule.decide(budgets, good(), MigrationErrorCases(a = listOf("x"), b = listOf("x", "y")))
        assertThat(d.condition3.verdict).isEqualTo(Verdict.HELD)
    }

    @Test
    fun `an error in a warm transition run of A gives B`() {
        val results =
            good().map { r ->
                if (r.suite == "runtime-a" && r.hardwareProfile == "S" && r.run == 2) {
                    r.copy(operations = r.operations.map { if (it.name == "workflow.transition") it.copy(errors = 1) else it })
                } else {
                    r
                }
            }
        assertThat(RuntimeRule.decide(budgets, results, equalCases).variant).isEqualTo(RuntimeVariant.B_ENGINE_ON_DEMAND)
    }

    @Test
    fun `no decision without a measurement of A`() {
        assertThatThrownBy { RuntimeRule.decide(budgets, withoutA, equalCases) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("runtime-a")
    }

    @Test
    fun `no decision without a measurement of A, even if condition 3 is violated`() {
        assertThatThrownBy { RuntimeRule.decide(budgets, withoutA, oneMoreInA) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("runtime-a")
    }

    @Test
    fun `no decision with fewer than three warm runs of A on S`() {
        val results = good().filterNot { it.suite == "runtime-a" && it.hardwareProfile == "S" && it.run == 3 }
        assertThatThrownBy { RuntimeRule.decide(budgets, results, equalCases) }.isInstanceOf(IllegalStateException::class.java)
    }
}
