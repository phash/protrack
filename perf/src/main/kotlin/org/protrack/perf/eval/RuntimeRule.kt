package org.protrack.perf.eval

import org.protrack.perf.result.MeasurementResult
import org.protrack.workflow.RuntimeVariant
import java.util.Locale

data class ConditionResult(
    val verdict: Verdict,
    val lines: List<BudgetLine>,
    val note: String,
)

data class RuntimeDecision(
    val condition1: ConditionResult,
    val condition2: ConditionResult,
    val condition3: ConditionResult,
    val variant: RuntimeVariant,
)

/**
 * The rule of concept 5.5 in executable form, literally from ADR 0002 (plan, task 16). Variant A holds only if all three conditions
 * hold; otherwise variant B.
 *  (1) BudgetCheck over the warm runs of runtime-a on S and on M: the line workflow.transition p95 is HELD on both.
 *  (2) On S the lines engine.tables.rows, engine.tables.bytes and engine.tables.dead_tuple_ratio of runtime-a are HELD, and
 *      engine.tables.bytes of warm run 3 is at most 1.10 times that of warm run 1.
 *  (3) errorCases.a.size <= errorCases.b.size; the rule is the same under answer (a) and (b) to E2.
 */
object RuntimeRule {
    private const val SUITE = "runtime-a"
    private const val MAX_GROWTH = 1.10
    private val PROFILES = listOf("S", "M")
    private val SIZE_GAUGES = listOf("engine.tables.rows", "engine.tables.bytes", "engine.tables.dead_tuple_ratio")

    /** A gilt nur, wenn alle drei Bedingungen HELD sind. IllegalStateException, wenn (1) oder (2) NOT_MEASURED ist, auch wenn (3) verletzt ist. */
    fun decide(
        budgets: Budgets,
        results: List<MeasurementResult>,
        errorCases: MigrationErrorCases,
    ): RuntimeDecision {
        PROFILES.forEach { profile ->
            val runs = warmRuns(results, profile).map { it.run }.sorted()
            check(runs == listOf(1, 2, 3)) { "$SUITE needs exactly the warm runs 1, 2 and 3 on profile $profile, found $runs" }
        }
        val c1 = condition1(budgets, results)
        val c2 = condition2(budgets, results)
        val c3 = condition3(errorCases)
        val variant =
            if (listOf(c1, c2, c3).all { it.verdict == Verdict.HELD }) RuntimeVariant.A_ALWAYS_ENGINE else RuntimeVariant.B_ENGINE_ON_DEMAND
        return RuntimeDecision(c1, c2, c3, variant)
    }

    private fun condition1(
        budgets: Budgets,
        results: List<MeasurementResult>,
    ): ConditionResult {
        val lines =
            PROFILES.map { profile ->
                BudgetCheck
                    .check(budgets, results, setOf(SUITE), profile)
                    .single { it.name == "workflow.transition" && it.kind == "p95" }
            }
        requireMeasured(lines, "condition (1)")
        val note = lines.joinToString("; ") { "${it.profile} workflow.transition p95 ${it.measured} ms, budget ${it.budget} ms" }
        return ConditionResult(verdictOf(lines), lines, note)
    }

    private fun condition2(
        budgets: Budgets,
        results: List<MeasurementResult>,
    ): ConditionResult {
        val lines = BudgetCheck.check(budgets, results, setOf(SUITE), "S").filter { it.kind == "gauge" && it.name in SIZE_GAUGES }
        check(lines.size == SIZE_GAUGES.size) { "budgets of profile S lack one of $SIZE_GAUGES" }
        requireMeasured(lines, "condition (2)")
        val runs = warmRuns(results, "S").associateBy { it.run }

        fun bytes(run: Int): Double =
            runs
                .getValue(run)
                .gauges
                .singleOrNull { it.name == "engine.tables.bytes" }
                ?.value
                ?: throw IllegalStateException("$SUITE warm run $run on S has no gauge engine.tables.bytes")
        val first = bytes(1)
        val growth = if (first > 0) bytes(3) / first else Double.POSITIVE_INFINITY
        val grew = growth > MAX_GROWTH
        val verdict = if (grew) Verdict.VIOLATED else verdictOf(lines)
        val note =
            "engine.tables.bytes warm run 3 / warm run 1 on S = ${String.format(Locale.ROOT, "%.4f", growth)} (at most $MAX_GROWTH); " +
                lines.joinToString("; ") { "${it.name} ${it.measured} (budget ${it.budget}) ${it.verdict}" }
        return ConditionResult(verdict, lines, note)
    }

    private fun condition3(errorCases: MigrationErrorCases): ConditionResult {
        val verdict = if (errorCases.a.size <= errorCases.b.size) Verdict.HELD else Verdict.VIOLATED
        return ConditionResult(verdict, emptyList(), "A = ${errorCases.a.size}, B = ${errorCases.b.size}")
    }

    private fun warmRuns(
        results: List<MeasurementResult>,
        profile: String,
    ) = results.filter { it.suite == SUITE && it.hardwareProfile == profile && it.state == "warm" }

    private fun requireMeasured(
        lines: List<BudgetLine>,
        condition: String,
    ) {
        lines.firstOrNull { it.verdict == Verdict.NOT_MEASURED }?.let {
            throw IllegalStateException("$condition cannot be decided: ${it.profile} ${it.name} ${it.kind} of $SUITE is not measured")
        }
    }

    private fun verdictOf(lines: List<BudgetLine>) = if (lines.all { it.verdict == Verdict.HELD }) Verdict.HELD else Verdict.VIOLATED
}
