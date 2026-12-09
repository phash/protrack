package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/** Checks the raw results of the net limit measurement (plan, task 31) and ADR 0004 against each other. */
class NetLimitResultsTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private val results = NetLimitEvaluator.readResults(repo.resolve("perf/results"))
    private val budgetP95Ms = NetLimitEvaluator.budgetP95Ms(repo.resolve("perf/budgets.json"))
    private val adr by lazy { Files.readString(repo.resolve("docs/adr/0004-netzlimit.md")) }

    @Test fun `all 72 runs exist exactly once`() = assertThat(NetLimitEvaluator.completeness(results)).isEmpty()

    // Block body: isEqualTo returns the assert object, and JUnit does not run test methods that return a value.
    @Test fun `no run has errors`() {
        assertThat(results.flatMap { it.operations }.sumOf { it.errors }).isEqualTo(0)
    }

    @Test fun `ADR 0004 states the limit the evaluator computes and the limits of the measurement`() {
        val limit = NetLimitEvaluator.netLimit(results, budgetP95Ms)
        assertThat(adr).contains("Netzlimit: ${limit ?: "unter 1000"} Aufgaben")
        assertThat(adr).contains("Alle Messungen stammen von einem einzigen Rechner.")
    }
}
