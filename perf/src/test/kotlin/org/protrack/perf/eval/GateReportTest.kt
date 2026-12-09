package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.perf.result.Dataset
import org.protrack.perf.result.Gauge
import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.OperationStats
import org.protrack.workflow.RuntimeVariant
import java.time.Instant
import java.time.LocalDate

class GateReportTest {
    // Helpers budgets, good() and equalCases as in RuntimeRuleTest.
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

    private val b = RuntimeVariant.B_ENGINE_ON_DEMAND

    private val kernelOperations =
        listOf(
            "workitem.get",
            "workitem.list",
            "workitem.count",
            "workitem.create",
            "workitem.update_title",
            "board.load",
            "agile.rerank",
            "gantt.load",
        )

    private fun op(
        name: String,
        p95: Double = 10.0,
        p99: Double = p95,
    ) = OperationStats(name, "ms", 1000, 0, 1.0, 5.0, p95, p99, p99)

    private fun result(
        suite: String,
        profile: String,
        state: String,
        run: Int,
        operations: List<OperationStats>,
        gauges: List<Gauge> = emptyList(),
        dataset: Dataset = Dataset("arch-1m", 1, 1_000_000),
    ) = MeasurementResult(
        suite = suite,
        task = "S0-6b",
        gitCommit = "a".repeat(40),
        startedAt = Instant.parse("2026-12-21T10:00:00Z"),
        durationSec = 420.0,
        hardwareProfile = profile,
        state = state,
        run = run,
        dataset = dataset,
        environment = mapOf("host" to "t", "cpuLimit" to "x", "memoryLimit" to "y"),
        operations = operations,
        gauges = gauges,
    )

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
            result(
                suite,
                profile,
                "warm",
                run,
                listOf(op("workflow.transition", transitionP95)),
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

    private val decisionA = RuntimeRule.decide(budgets, good(), equalCases)
    private val decisionB = RuntimeRule.decide(budgets, good(p95S = 100.1), equalCases)

    private fun dbTotal(value: Double = 1.0e9) = Gauge("db.total.bytes", "bytes", value)

    /** Rechenkern runs on both profiles, cold and warm, 1 to 3, for one net size. */
    private fun kernelRuns(
        tasks: Int,
        p95: Double,
        states: List<String> = listOf("cold", "warm"),
    ) = listOf("S", "M").flatMap { profile ->
        states.flatMap { state ->
            (1..3).map { run ->
                result(
                    "rechenkern",
                    profile,
                    state,
                    run,
                    listOf(op("planning.recalculate", p95)),
                    dataset = Dataset("net", 1, 0, tasks),
                ).copy(task = "S0-8")
            }
        }
    }

    /**
     * good() plus runs of the suites baseline and rechenkern that keep every budget. The runs of runtime-a and runtime-b from good()
     * also get workflow.start, workflow.migrate_batch, db.lock_wait and db.total.bytes, because G3 checks them for the chosen variant.
     */
    private val allHeld: List<MeasurementResult> =
        good().map { r ->
            r.copy(
                operations = r.operations + listOf("workflow.start", "workflow.migrate_batch", "db.lock_wait").map { op(it) },
                gauges = r.gauges + dbTotal(),
            )
        } +
            listOf("S", "M").flatMap { profile ->
                (1..3).map { run ->
                    result("baseline", profile, "warm", run, (kernelOperations + "db.lock_wait").map { op(it) }, listOf(dbTotal()))
                        .copy(task = "S0-4")
                }
            } + kernelRuns(5_000, 50.0)

    private fun p99Violated(profile: String) =
        allHeld.map { r ->
            if (r.suite == "baseline" && r.hardwareProfile == profile && r.run == 1) {
                r.copy(operations = r.operations.map { if (it.name == "workitem.get") op("workitem.get", 10.0, 300.1) else it })
            } else {
                r
            }
        }

    private val p99ViolatedOnS = p99Violated("S")
    private val p99ViolatedOnM = p99Violated("M")

    /** Net limit runs of the suite rechenkern: 72 runs whose p95 stays below the budget up to and including [limit]. */
    private fun netRuns(limit: Int) = NetLimitEvaluator.SIZES.flatMap { n -> kernelRuns(n, if (n <= limit) 50.0 else 5_000.0) }

    private fun tooBig(suite: String) =
        allHeld.map { r ->
            if (r.suite == suite && r.hardwareProfile == "S" && r.state == "warm" && r.run == 1) {
                r.copy(gauges = r.gauges.map { if (it.name == "db.total.bytes") dbTotal(21_474_836_481.0) else it })
            } else {
                r
            }
        }

    private val violatedSentence =
        "G3 ist verletzt. Der Auftraggeber entscheidet vor Stufe 1 zwischen Nacharbeit an Schema und Leseviews und geänderten " +
            "Hardware-Richtwerten (Roadmap, Abschnitt 5)."

    @Test
    fun `G1 names the variant, the three conditions with their values and the files they rest on`() {
        val g1 = GateReport.g1(decisionB)
        assertThat(g1.lines().first()).isEqualTo("Ergebnis G1: Variante B")
        assertThat(g1).contains(
            "Bedingung (1)",
            "Bedingung (2)",
            "Bedingung (3)",
            "verletzt",
            "runtime-a-S-warm-2.json",
            "100.1",
            "100.0",
            "A = 2, B = 2",
        )
        assertThat(GateReport.g1(decisionA).lines().first()).isEqualTo("Ergebnis G1: Variante A")
    }

    @Test
    fun `G3 is decided on S, lists M, and covers baseline, chosen variant and rechenkern`() {
        val g3 = GateReport.g3(budgets, allHeld, b)
        assertThat(g3.lines().first()).isEqualTo("Ergebnis G3: gehalten")
        assertThat(g3).contains(
            "workitem.get",
            "board.load",
            "db.lock_wait",
            "workflow.transition",
            "planning.recalculate",
            "runtime-b",
            "| M |",
            "outbox.backlog.max",
            "ab Stufe 1 gemessen",
        )
        assertThat(g3).doesNotContain("runtime-a-").doesNotContain("G3 ist verletzt")
    }

    @Test
    fun `a violated p99 on S fails G3, the same on M does not`() {
        val onS = GateReport.g3(budgets, p99ViolatedOnS, b)
        assertThat(onS.lines().first()).isEqualTo("Ergebnis G3: verletzt")
        assertThat(onS.trimEnd().substringAfterLast("\n\n")).isEqualTo(violatedSentence)
        assertThat(GateReport.g3(budgets, p99ViolatedOnM, b).lines().first()).isEqualTo("Ergebnis G3: gehalten")
    }

    @Test
    fun `database size above its budget on S fails G3 for baseline and for the chosen variant only`() {
        assertThat(GateReport.g3(budgets, tooBig("baseline"), b).lines().first()).isEqualTo("Ergebnis G3: verletzt")
        assertThat(GateReport.g3(budgets, tooBig("runtime-b"), b).lines().first()).isEqualTo("Ergebnis G3: verletzt")
        assertThat(GateReport.g3(budgets, tooBig("runtime-a"), b).lines().first()).isEqualTo("Ergebnis G3: gehalten")
    }

    @Test
    fun `G2 is favourable from a net limit of 5000 tasks`() {
        assertThat(GateReport.g2(netRuns(5_000), 100.0).lines().take(2)).containsExactly("Ergebnis G2: günstig", "Netzlimit: 5000 Aufgaben")
        assertThat(GateReport.g2(netRuns(2_000), 100.0).lines().take(2))
            .containsExactly("Ergebnis G2: ungünstig", "Netzlimit: 2000 Aufgaben")
        assertThat(GateReport.g2(netRuns(0), 100.0).lines().take(2))
            .containsExactly("Ergebnis G2: ungünstig", "Netzlimit: unter 1000 Aufgaben")
    }

    @Test
    fun `rechenkern runs of larger networks do not count for G3`() {
        val larger = kernelRuns(50_000, 9_000.0, listOf("warm")).filter { it.hardwareProfile == "S" && it.run == 1 }
        assertThat(GateReport.g3(budgets, allHeld + larger, b).lines().first()).isEqualTo("Ergebnis G3: gehalten")
    }

    @Test
    fun `a missing rechenkern measurement fails G3 as not measured`() {
        val g3 = GateReport.g3(budgets, allHeld.filter { it.suite != "rechenkern" }, b)
        assertThat(g3.lines().first()).isEqualTo("Ergebnis G3: verletzt")
        assertThat(g3).contains("planning.recalculate", "nicht gemessen")
    }

    @Test
    fun `document holds the three sections in order and the limits of the measurement`() {
        val doc = GateReport.document("Ergebnis G1: Variante B\nx", "Ergebnis G2: günstig\ny", "Ergebnis G3: gehalten\nz")
        val limits =
            "Alle Messungen stammen von einem einzigen Rechner. Die Profile S und M sind Container- und JVM-Grenzen auf diesem " +
                "Rechner, keine getrennte Hardware. Datenträger: siehe ADR 0002, Abschnitt „Folgen\". Die Werte sind auf andere " +
                "Hardware nicht übertragbar. Sie belegen den Vergleich der Varianten und das Einhalten der Budgets auf diesem Rechner."
        assertThat(doc).isEqualTo(
            "# Nachweisbericht Stufe 0\n\n## G1\n\nErgebnis G1: Variante B\nx\n\n## G2\n\nErgebnis G2: günstig\ny\n\n" +
                "## G3\n\nErgebnis G3: gehalten\nz\n\n## Grenzen der Messung\n\n$limits\n",
        )
        val g1 = doc.indexOf("Ergebnis G1: Variante B")
        val g2 = doc.indexOf("Ergebnis G2: günstig")
        val g3 = doc.indexOf("Ergebnis G3: gehalten")
        assertThat(g1).isNotNegative().isLessThan(g2)
        assertThat(g2).isLessThan(g3)
        assertThat(doc).contains("Alle Messungen stammen von einem einzigen Rechner", "Datenträger: siehe ADR 0002")
    }
}
