package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.protrack.perf.eval.BudgetCheck
import org.protrack.perf.eval.Budgets
import org.protrack.perf.result.Dataset
import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.OperationStats
import org.protrack.perf.result.ResultJson
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/**
 * Ablöseregel (plan G3 follow-up, task 42): a valid series superseded by a newer complete one keeps its raw files and carries
 * ABGELOEST.md; it then counts for no evaluation. Only named reading (readFolders) still sees it.
 */
class SupersededSeriesTest {
    @TempDir
    lateinit var root: Path

    private val repo = Path.of(System.getProperty("protrack.repo.root"))

    private fun series(
        folder: String,
        p95: Double,
    ): Path {
        val dir = Files.createDirectories(root.resolve(folder))
        val result =
            MeasurementResult(
                suite = "baseline",
                task = "S0-4",
                gitCommit = "a".repeat(40),
                startedAt = Instant.parse("2026-12-11T08:00:00Z"),
                durationSec = 300.0,
                hardwareProfile = "S",
                state = "warm",
                run = 1,
                dataset = Dataset("arch-1m", 1, 1_000_000),
                environment = mapOf("host" to "testbox", "cpuLimit" to "pg=1;jvm=1", "memoryLimit" to "pg=2g;jvm=1536m"),
                operations = listOf(OperationStats("workitem.get", "ms", 100, 0, 1.0, 2.0, p95, p95, p95)),
                gauges = emptyList(),
            )
        Files.writeString(dir.resolve("baseline-S-warm-1.json"), ResultJson.mapper.writeValueAsString(result))
        return dir
    }

    private fun supersede(
        folder: Path,
        by: String,
    ) {
        Files.writeString(folder.resolve("ABGELOEST.md"), "Abgelöst durch: perf/results/$by\n\nGrund: neue Messreihe.\n")
    }

    private fun p95(results: List<MeasurementResult>) = results.map { r -> r.operations.single().p95 }

    @Test
    fun `a series marked as superseded counts for no evaluation`() {
        val old = series("2026-12-07", p95 = 90.0)
        series("2026-12-20", p95 = 40.0)
        supersede(old, by = "2026-12-20")

        val results = PerfMain.readResults(root)

        assertThat(results).hasSize(1)
        assertThat(p95(results)).containsExactly(40.0)
    }

    @Test
    fun `without the marker both series are merged`() {
        series("2026-12-07", p95 = 90.0)
        series("2026-12-20", p95 = 40.0)

        val results = PerfMain.readResults(root)

        assertThat(p95(results)).containsExactlyInAnyOrder(90.0, 40.0)
        val line =
            BudgetCheck
                .check(Budgets.load(repo.resolve("perf/budgets.json")), results, setOf("baseline"), "S")
                .single { it.name == "workitem.get" && it.kind == "p95" }
        assertThat(line.measured).isEqualTo(90.0)
    }

    @Test
    fun `a marker pointing to a missing or marked folder is rejected`() {
        val old = series("2026-12-07", p95 = 90.0)
        supersede(old, by = "2026-12-20")
        assertThatThrownBy { PerfMain.readResults(root) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("superseding series perf/results/2026-12-20")
            .hasMessageContaining("does not exist")

        val newer = series("2026-12-20", p95 = 40.0)
        supersede(newer, by = "2026-12-21")
        series("2026-12-21", p95 = 30.0)
        assertThatThrownBy { PerfMain.readResults(root) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("superseding series perf/results/2026-12-20")
            .hasMessageContaining("does not exist")

        Files.delete(newer.resolve("ABGELOEST.md"))
        Files.writeString(newer.resolve("FEHLVERSUCH.md"), "Grund: Fremdlast.\n")
        assertThatThrownBy { PerfMain.readResults(root) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("superseding series perf/results/2026-12-20")

        Files.writeString(old.resolve("ABGELOEST.md"), "Ersetzt durch 2026-12-21\n")
        assertThatThrownBy { PerfMain.readResults(root) }.isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `a failed attempt stays excluded`() {
        val failed = series("2026-12-06", p95 = 5_000.0)
        Files.writeString(failed.resolve("FEHLVERSUCH.md"), "Grund: Poolsättigung.\n")
        series("2026-12-07", p95 = 90.0)

        assertThat(p95(PerfMain.readResults(root))).containsExactly(90.0)
    }

    @Test
    fun `reading named folders ignores the superseded marker`() {
        val old = series("2026-12-07", p95 = 90.0)
        series("2026-12-20", p95 = 40.0)
        supersede(old, by = "2026-12-20")

        assertThat(p95(PerfMain.readFolders(root, listOf("2026-12-07")))).containsExactly(90.0)
        assertThat(p95(PerfMain.readFolders(root, listOf("2026-12-07", "2026-12-20")))).containsExactlyInAnyOrder(90.0, 40.0)
    }
}
