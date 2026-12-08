package org.protrack.perf

import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class MeasureGuardTest {
    @TempDir lateinit var repo: Path

    private fun git(
        repo: Path,
        vararg args: String,
    ) {
        val p = ProcessBuilder(listOf("git") + args).directory(repo.toFile()).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "git ${args.joinToString(" ")} failed: $out" }
    }

    /** Throwaway repository with ADR 0002 in the given status and perf/budgets.json, everything committed. */
    private fun fixture(
        repo: Path,
        status: String,
    ): Path {
        val adr = repo.resolve("docs/adr/0002-schwellen-und-lastbudgets.md")
        Files.createDirectories(adr.parent)
        Files.writeString(
            adr,
            "# ADR 0002: Schwellen zu 5.5 und Lastbudgets\n\n- Status: $status\n- Datum: 2026-12-08\n- Aufgabe: S0-5\n- Geprüft von: T\n",
        )
        val budgets = repo.resolve("perf/budgets.json")
        Files.createDirectories(budgets.parent)
        Files.writeString(budgets, "{\"schemaVersion\": 1}\n")
        git(repo, "init", "-q", "-b", "main")
        git(repo, "add", ".")
        git(repo, "-c", "user.name=t", "-c", "user.email=t@example.invalid", "commit", "-q", "-m", "fixture")
        return repo
    }

    @Test
    fun `comparison is refused while ADR 0002 is not accepted`() {
        fixture(repo, "vorgeschlagen")
        assertThatThrownBy { MeasureGuard.requireFrozenBudgets(repo) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("Status")
    }

    @Test
    fun `comparison is refused while the working tree carries changes`() {
        fixture(repo, "angenommen")
        Files.writeString(repo.resolve("perf/budgets.json"), "{\"schemaVersion\": 2}\n")
        assertThatThrownBy { MeasureGuard.requireFrozenBudgets(repo) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("working tree")
    }

    @Test
    fun `files under perf results do not count as changes`() {
        fixture(repo, "angenommen")
        val log = repo.resolve("perf/results/2026-12-21/logs/x.txt")
        Files.createDirectories(log.parent)
        Files.writeString(log, "log\n")
        assertThatCode { MeasureGuard.requireFrozenBudgets(repo) }.doesNotThrowAnyException()
    }

    @Test
    fun `comparison is allowed once ADR 0002 is accepted and everything is committed`() {
        fixture(repo, "angenommen")
        assertThatCode { MeasureGuard.requireFrozenBudgets(repo) }.doesNotThrowAnyException()
    }

    @Test
    fun `PerfMain refuses generate and measure of a comparison suite before anything else`() {
        fixture(repo, "vorgeschlagen")
        listOf(
            listOf("measure", "--suite=runtime-a", "--dataset=ci-small", "--profile=S", "--state=cold", "--run=1"),
            listOf("generate", "--suite=runtime-b", "--dataset=ci-small"),
        ).forEach { args ->
            assertThatThrownBy { PerfMain.run(args, repo) }
                .isInstanceOf(IllegalStateException::class.java)
                .hasMessageContaining("Status")
        }
    }
}
