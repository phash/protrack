package org.protrack.perf.eval

import org.protrack.perf.result.MeasurementResult

enum class Verdict { HELD, VIOLATED, NOT_MEASURED }

data class BudgetLine(
    val profile: String,
    val name: String,
    // p95 | p99 | gauge
    val kind: String,
    val budget: Double,
    val measured: Double?,
    val verdict: Verdict,
    // file names of the runs taken into account
    val source: List<String>,
)

object BudgetCheck {
    /** Takes only warm runs of the given suites. measured = maximum over the runs. errors > 0 gives VIOLATED. */
    fun check(
        budgets: Budgets,
        results: List<MeasurementResult>,
        suites: Set<String>,
        profile: String,
    ): List<BudgetLine> {
        val p = requireNotNull(budgets.profiles[profile]) { "budgets have no profile $profile" }
        val runs = results.filter { it.suite in suites && it.hardwareProfile == profile && it.state == "warm" }.sortedBy(::fileName)
        val operationLines =
            p.operations.flatMap { (name, budget) ->
                val stats = runs.mapNotNull { r -> r.operations.singleOrNull { it.name == name }?.let { r to it } }
                val source = stats.map { fileName(it.first) }
                val failed = stats.any { it.second.errors > 0 }
                listOf(
                    line(profile, name, "p95", budget.p95Ms, stats.maxOfOrNull { it.second.p95 }, failed, source),
                    line(profile, name, "p99", budget.p99Ms, stats.maxOfOrNull { it.second.p99 }, failed, source),
                )
            }
        val gaugeLines =
            p.gauges.map { (name, budget) ->
                val values = runs.mapNotNull { r -> r.gauges.singleOrNull { it.name == name }?.let { r to it.value } }
                line(profile, name, "gauge", budget.max, values.maxOfOrNull { it.second }, false, values.map { fileName(it.first) })
            }
        return operationLines + gaugeLines
    }

    private fun line(
        profile: String,
        name: String,
        kind: String,
        budget: Double,
        measured: Double?,
        failed: Boolean,
        source: List<String>,
    ): BudgetLine {
        val verdict =
            when {
                measured == null -> Verdict.NOT_MEASURED
                failed || measured > budget -> Verdict.VIOLATED
                else -> Verdict.HELD
            }
        return BudgetLine(profile, name, kind, budget, measured, verdict, source)
    }

    private fun fileName(r: MeasurementResult) = "${r.suite}-${r.hardwareProfile}-${r.state}-${r.run}.json"
}
