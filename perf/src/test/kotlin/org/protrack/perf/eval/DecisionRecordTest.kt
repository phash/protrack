package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.perf.result.ResultJson
import org.protrack.workflow.RuntimeVariant
import java.nio.file.Files
import java.nio.file.Path
import java.time.ZoneOffset

class DecisionRecordTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private val budgets = Budgets.load(repo.resolve("perf/budgets.json"))

    // Folders holding FEHLVERSUCH.md count for no evaluation (plan, task 17, "evaluate"; Nachtrag 2026-12-07).
    private val results =
        Files
            .walk(repo.resolve("perf/results"))
            .filter { it.toString().endsWith(".json") }
            .filter { file -> generateSequence(file.parent) { it.parent }.none { Files.exists(it.resolve("FEHLVERSUCH.md")) } }
            .map(ResultJson::read)
            .toList()
    private val cases = MigrationErrorCases.load(repo.resolve("perf/migration-error-cases.json"))
    private val decision = RuntimeRule.decide(budgets, results, cases)
    private val adrFile = repo.resolve("docs/adr/0003-workflow-laufzeit.md")
    private val adr = Files.readString(adrFile)

    @Test
    fun `ADR 0003 is accepted and states the variant the rule yields with all three conditions and their values`() {
        val word = if (decision.variant == RuntimeVariant.A_ALWAYS_ENGINE) "Variante A" else "Variante B"
        assertThat(adr).contains(
            "# ADR 0003:",
            "- Aufgabe: S0-6b",
            "Entscheidung: $word",
            GateReport.g1(decision),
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
            results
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
}
