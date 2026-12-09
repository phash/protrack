package org.protrack.perf.eval

import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.OperationStats
import org.protrack.perf.result.ResultJson
import java.nio.file.Files
import java.nio.file.Path

/** Evaluation of the net limit (plan, task 31; ADR 0004) over the result files of the suite rechenkern. */
object NetLimitEvaluator {
    val SIZES = listOf(1_000, 2_000, 5_000, 10_000, 20_000, 50_000)
    private const val SUITE = "rechenkern"
    private const val OPERATION = "planning.recalculate"
    private val PROFILES = listOf("S", "M")
    private val STATES = listOf("cold", "warm")
    private val RUNS = 1..3

    /** Größtes N aus SIZES, bei dem jede Datei mit hardwareProfile S und networkTasks <= N das Budget im p95 hält. null, wenn schon 1 000 es verletzt.
     *  Eine Größe ohne alle sechs Läufe auf S (kalt und warm, 1 bis 3) beendet das Limit ebenfalls. */
    fun netLimit(
        results: List<MeasurementResult>,
        budgetP95Ms: Double,
    ): Int? {
        val s = kernelResults(results).filter { it.hardwareProfile == "S" }
        // A size whose S runs are not all measured ends the limit: a missing run is no kept budget.
        val required = STATES.flatMap { state -> RUNS.map { run -> state to run } }.toSet()
        return SIZES
            .takeWhile { n ->
                val runs = s.filter { it.dataset.networkTasks == n }
                runs.map { it.state to it.run }.toSet().containsAll(required) && runs.all { stats(it).p95 <= budgetP95Ms }
            }.lastOrNull()
    }

    /** Leere Liste, wenn jede Größe aus SIZES für beide Profile, beide Zustände und die Läufe 1 bis 3 genau eine Datei hat; sonst je Lücke ein Text. */
    fun completeness(results: List<MeasurementResult>): List<String> {
        val counts = kernelResults(results).groupingBy { Key(it.dataset.networkTasks, it.hardwareProfile, it.state, it.run) }.eachCount()
        return keys().mapNotNull { key ->
            when (counts[key] ?: 0) {
                0 -> "missing: $key"
                1 -> null
                else -> "duplicate: $key"
            }
        }
    }

    /** Tabelle je N, Profil und Zustand; letzte Zeile "Netzlimit: <N> Aufgaben" oder "Netzlimit: unter 1000 Aufgaben". */
    fun report(
        results: List<MeasurementResult>,
        budgetP95Ms: Double,
    ): String {
        val kernel = kernelResults(results)
        val rows =
            SIZES.flatMap { n ->
                PROFILES.flatMap { profile ->
                    STATES.mapNotNull { state ->
                        val runs = kernel.filter { it.dataset.networkTasks == n && it.hardwareProfile == profile && it.state == state }
                        if (runs.isEmpty()) return@mapNotNull null
                        val p95 = runs.maxOf { stats(it).p95 }
                        val p99 = runs.maxOf { stats(it).p99 }
                        val holds = if (p95 <= budgetP95Ms) "ja" else "nein"
                        "| $n | $profile | $state | $p95 | $p99 | $budgetP95Ms | $holds |"
                    }
                }
            }
        val limit = netLimit(results, budgetP95Ms)
        return buildString {
            appendLine("| N | Profil | Zustand | p95 max | p99 max | Budget p95 | hält |")
            appendLine("|---|---|---|---|---|---|---|")
            rows.forEach(::appendLine)
            appendLine()
            append(if (limit == null) "Netzlimit: unter 1000 Aufgaben" else "Netzlimit: $limit Aufgaben")
        }
    }

    /** All results of the suite rechenkern below resultsRoot; folders holding FEHLVERSUCH.md count for no evaluation. */
    fun readResults(resultsRoot: Path): List<MeasurementResult> =
        Files.walk(resultsRoot).use { paths ->
            paths
                .filter { it.toString().endsWith(".json") }
                .filter { file -> generateSequence(file.parent) { it.parent }.none { Files.exists(it.resolve("FEHLVERSUCH.md")) } }
                .map(ResultJson::read)
                .filter { it.suite == SUITE }
                .toList()
        }

    /** profiles.S.operations["planning.recalculate"].p95Ms from perf/budgets.json. */
    fun budgetP95Ms(budgets: Path): Double =
        Budgets
            .load(budgets)
            .profiles["S"]
            ?.operations
            ?.get(OPERATION)
            ?.p95Ms
            ?: error("$budgets has no p95Ms for $OPERATION in profile S")

    private data class Key(
        val tasks: Int?,
        val profile: String,
        val state: String,
        val run: Int,
    ) {
        override fun toString() = "tasks=$tasks profile=$profile state=$state run=$run"
    }

    private fun keys() = SIZES.flatMap { n -> PROFILES.flatMap { p -> STATES.flatMap { s -> RUNS.map { r -> Key(n, p, s, r) } } } }

    private fun kernelResults(results: List<MeasurementResult>) = results.filter { it.suite == SUITE }

    private fun stats(result: MeasurementResult): OperationStats =
        result.operations.singleOrNull { it.name == OPERATION }
            ?: error(
                "result tasks=${result.dataset.networkTasks} profile=${result.hardwareProfile} state=${result.state} " +
                    "run=${result.run} has no single $OPERATION",
            )
}

/**
 * Entry of the Gradle task evaluateNetLimit: reads every result of the suite rechenkern under perf/results (folders with
 * FEHLVERSUCH.md excluded) and the S budget of planning.recalculate from perf/budgets.json, prints the report to standard output
 * and the gaps of [NetLimitEvaluator.completeness] to standard error.
 */
fun main() {
    val repo = Path.of(System.getProperty("protrack.repo.root") ?: error("protrack.repo.root is not set"))
    val results = NetLimitEvaluator.readResults(repo.resolve("perf/results"))
    val budget = NetLimitEvaluator.budgetP95Ms(repo.resolve("perf/budgets.json"))
    NetLimitEvaluator.completeness(results).forEach(System.err::println)
    println(NetLimitEvaluator.report(results, budget))
}
