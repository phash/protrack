package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class MigrationErrorCaseListTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private val cases = MigrationErrorCases.load(repo.resolve(ThresholdHashes.ERROR_CASES_FILE))
    private val testFile = Files.readString(repo.resolve("app/src/test/kotlin/org/protrack/workflow/MigrationErrorCasesTest.kt"))
    private val testNames = Regex("fun `([^`]+)`").findAll(testFile).map { it.groupValues[1] }.toList()
    private val answer =
        Regex("Antwort des Auftraggebers zu E2: \\((\\w)\\)")
            .find(Files.readString(repo.resolve("docs/adr/0002-schwellen-und-lastbudgets.md")))
            ?.groupValues
            ?.get(1)
            ?: error("ADR 0002 has no line 'Antwort des Auftraggebers zu E2: (…)'")
    private val outcomes = listOf("BLOCKED_STATUS_MISSING", "BLOCKED_END_STATUS", "BLOCKED_ACTIVE_JOBS", "FAILED")

    @Test
    fun `counting follows the answer to E2`() {
        assertThat(answer).isIn("a", "b")
        assertThat(cases.counting).isEqualTo(if (answer == "a") "tests" else "outcomes")
    }

    @Test
    fun `every listed entry is backed by the test file`() {
        if (cases.counting == "tests") {
            assertThat(cases.a + cases.b + cases.notCounted).isSubsetOf(testNames)
        } else {
            (cases.a + cases.b).forEach { entry ->
                assertThat(entry).isIn(outcomes)
                assertThat(testFile).contains("MigrationOutcome.$entry")
            }
            assertThat(cases.notCounted).isEmpty()
        }
    }

    @Test
    fun `every test of the file is counted or named as not counted`() {
        assumeTrue(cases.counting == "tests", "only under answer (a)")
        assertThat(cases.a + cases.b + cases.notCounted).containsAll(testNames)
        assertThat(cases.notCounted).doesNotContainAnyElementsOf(cases.a + cases.b)
    }

    @Test
    fun `lists hold no duplicates and are not empty`() {
        assertThat(cases.a).doesNotHaveDuplicates()
        assertThat(cases.b).doesNotHaveDuplicates().isNotEmpty()
    }

    /** Nachtrag 2026-12-07 (F6): under answer (a) the count is A = 6, B = 5; the plan text still says five and four. */
    @Test
    fun `today's count under answer (a) is six for A and five for B`() {
        assumeTrue(cases.counting == "tests", "only under answer (a)")
        assertThat(cases.a).hasSize(6)
        assertThat(cases.b).hasSize(5)
        assertThat(cases.a - cases.b.toSet()).hasSize(1)
    }
}
