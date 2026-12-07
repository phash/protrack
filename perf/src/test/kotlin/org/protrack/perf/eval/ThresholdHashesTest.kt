package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.protrack.perf.result.FileHash
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path

class ThresholdHashesTest {
    @TempDir
    lateinit var repo: Path

    private lateinit var budgets: Path
    private lateinit var rule: Path
    private lateinit var cases: Path

    private fun write(
        rel: String,
        text: String,
    ): Path {
        val file = repo.resolve(rel)
        Files.createDirectories(file.parent)
        return Files.writeString(file, text)
    }

    @BeforeEach
    fun files() {
        budgets = write(ThresholdHashes.BUDGETS_FILE, "{\"budgets\": 1}")
        rule = write(ThresholdHashes.RULE_FILE, "object RuntimeRule")
        cases = write(ThresholdHashes.ERROR_CASES_FILE, "[\"F1\"]")
    }

    @Test
    fun `baseline and gantt carry no hash`() {
        assertThat(ThresholdHashes.forSuite("baseline", repo)).isEmpty()
        assertThat(ThresholdHashes.forSuite("gantt", repo)).isEmpty()
    }

    @Test
    fun `rechenkern carries the budgets hash only`() {
        val expected = mapOf("budgetsSha256" to FileHash.sha256(budgets))
        assertThat(ThresholdHashes.forSuite("rechenkern", repo)).containsExactlyEntriesOf(expected)
    }

    @Test
    fun `runtime suites carry budgets and rule hash, rule file first`() {
        for (suite in listOf("runtime-a", "runtime-b")) {
            val hashes = ThresholdHashes.forSuite(suite, repo)
            assertThat(hashes.keys).containsExactlyInAnyOrder("budgetsSha256", "ruleSha256")
            assertThat(hashes["budgetsSha256"]).isEqualTo(FileHash.sha256(budgets))
            assertThat(hashes["ruleSha256"]).isEqualTo(FileHash.sha256(rule, cases)).isNotEqualTo(FileHash.sha256(cases, rule))
        }
    }

    @Test
    fun `a missing rule file stops a runtime suite`() {
        Files.delete(cases)
        assertThatThrownBy { ThresholdHashes.forSuite("runtime-a", repo) }.isInstanceOf(NoSuchFileException::class.java)
        assertThatCode { ThresholdHashes.forSuite("rechenkern", repo) }.doesNotThrowAnyException()
    }
}
