package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.protrack.perf.PerfMain
import org.protrack.perf.result.ResultJson
import org.protrack.workflow.RuntimeVariant
import java.nio.file.Files
import java.nio.file.Path
import java.time.ZoneOffset

class DecisionRecordTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private val budgets = Budgets.load(repo.resolve("perf/budgets.json"))

    // Same reader as :perf:evaluate, so folders holding FEHLVERSUCH.md or ABGELOEST.md count for no evaluation here either.
    private val results = PerfMain.readResults(repo.resolve("perf/results"))
    private val cases = MigrationErrorCases.load(repo.resolve("perf/migration-error-cases.json"))
    private val decision = RuntimeRule.decide(budgets, results, cases)

    // ADR 0003 rests on the series 2026-12-07 and 2026-12-08 and keeps reading exactly them once they are superseded (task 42).
    private val adr0003Results = PerfMain.readFolders(repo.resolve("perf/results"), ADR_0003_SERIES)
    private val adr0003Decision = RuntimeRule.decide(budgets, adr0003Results, cases)
    private val adrFile = repo.resolve("docs/adr/0003-workflow-laufzeit.md")
    private val adr = Files.readString(adrFile)

    @Test
    fun `ADR 0003 is accepted and states the variant the rule yields with all three conditions and their values`() {
        val word = if (adr0003Decision.variant == RuntimeVariant.A_ALWAYS_ENGINE) "Variante A" else "Variante B"
        assertThat(adr).contains(
            "# ADR 0003:",
            "- Aufgabe: S0-6b",
            "Entscheidung: $word",
            GateReport.g1(adr0003Decision),
            "ADR 0002",
            "Antwort des Auftraggebers zu E2",
            "Erzeugungsdauer",
            "Alle Messungen stammen von einem einzigen Rechner",
            "Datenträger:",
        )
        (cases.a + cases.b).forEach { assertThat(adr).contains(it) }
        val head = readAdrHead(adrFile)
        assertThat(head.status).isEqualTo("angenommen")
        assertThat(head.reviewer).isNotBlank().doesNotStartWith("(")
    }

    @Test
    fun `ADR 0003 is dated after every run it rests on and after ADR 0002`() {
        val lastRun =
            adr0003Results
                .filter { it.suite.startsWith("runtime-") }
                .maxOf { it.startedAt }
                .atZone(ZoneOffset.UTC)
                .toLocalDate()
        assertThat(readAdrHead(adrFile).date).isAfterOrEqualTo(lastRun).isAfterOrEqualTo(budgets.decidedAt)
    }

    @Test
    fun `the report equals the output of the evaluation`() {
        val g2 =
            GateReport.g2(
                results,
                budgets.profiles
                    .getValue("S")
                    .operations
                    .getValue("planning.recalculate")
                    .p95Ms,
            )
        assertThat(Files.readString(repo.resolve("docs/nachweise/stufe-0-nachweisbericht.md")))
            .isEqualTo(GateReport.document(GateReport.g1(decision), g2, GateReport.g3(budgets, results, decision.variant)))
        assertThat(Files.readString(repo.resolve("docs/adr/0004-netzlimit.md"))).contains(g2.lines()[1])
    }

    @Test
    fun `a further series next to 2026-12-08 leaves the ADR 0003 decision unchanged`(
        @TempDir root: Path,
    ) {
        ADR_0003_SERIES.forEach { folder ->
            val source = repo.resolve("perf/results").resolve(folder)
            Files
                .walk(source)
                .use { paths ->
                    paths.filter { Files.isRegularFile(it) && it.toString().endsWith(".json") }.toList()
                }.forEach { file ->
                    val copy = root.resolve(folder).resolve(source.relativize(file).toString())
                    Files.createDirectories(copy.parent)
                    Files.copy(file, copy)
                }
        }
        val further = Files.createDirectories(root.resolve("2026-12-20"))
        adr0003Results.filter { it.suite == "runtime-a" && it.state == "warm" }.forEach { r ->
            val faster = r.copy(operations = r.operations.map { it.copy(p95 = 1.0, p99 = 1.0) })
            Files.writeString(
                further.resolve("${r.suite}-${r.hardwareProfile}-${r.state}-${r.run}.json"),
                ResultJson.mapper.writeValueAsString(faster),
            )
        }

        assertThat(RuntimeRule.decide(budgets, PerfMain.readFolders(root, ADR_0003_SERIES), cases)).isEqualTo(adr0003Decision)
        // Counter-check: read without the folder list, the further series does take part and the rule sees six warm runs per profile.
        assertThatThrownBy { RuntimeRule.decide(budgets, PerfMain.readResults(root), cases) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("exactly the warm runs 1, 2 and 3")
    }

    private companion object {
        val ADR_0003_SERIES = listOf("2026-12-07", "2026-12-08")
    }
}
