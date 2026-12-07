package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.perf.result.FileHash
import org.protrack.perf.result.ResultJson
import java.nio.file.Files
import java.nio.file.Path

class BudgetsFrozenTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private val adrFile = repo.resolve("docs/adr/0002-schwellen-und-lastbudgets.md")

    @Test
    fun `budgets and rule are frozen by hash for every dependent run`() {
        val adr = readAdrHead(adrFile)
        val budgets = repo.resolve(ThresholdHashes.BUDGETS_FILE)
        val rule = listOf(ThresholdHashes.RULE_FILE, ThresholdHashes.ERROR_CASES_FILE).map(repo::resolve)
        val runs =
            Files
                .walk(repo.resolve("perf/results"))
                .filter { it.toString().endsWith(".json") }
                .map { f ->
                    val r = ResultJson.read(f)
                    RunStamp(f.fileName.toString(), r.suite, r.startedAt, r.environment["budgetsSha256"], r.environment["ruleSha256"])
                }.toList()
        assertThat(
            BudgetFreeze.violations(
                adr,
                Budgets.load(budgets).decidedAt,
                FileHash.sha256(budgets),
                if (rule.all(Files::exists)) FileHash.sha256(*rule.toTypedArray()) else null,
                runs,
            ),
        ).isEmpty()
    }

    @Test
    fun `ADR 0002 carries the counting rule, the answer to E2 and the limits of the measurement`() {
        assertThat(Files.readString(adrFile))
            .contains(
                "Bedingung (3)",
                "Diese Bedingung hängt nicht an einer Messung; die Messung von A findet trotzdem statt",
                "Alle Messungen stammen von einem einzigen Rechner",
                "Datenträger:",
            ).containsPattern("Antwort des Auftraggebers zu E2: \\((a|b)\\)")
    }
}
