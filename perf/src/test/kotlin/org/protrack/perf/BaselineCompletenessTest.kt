package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.perf.load.LoadProfile
import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.ResultJson
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.name

/**
 * The baseline is the set of baseline files that PerfMain.resultFiles counts, i.e. in folders without FEHLVERSUCH.md and without
 * ABGELOEST.md (plan G3 follow-up, task 42). A failed attempt stays in the repository (measuring rule 3) and names its reason in
 * FEHLVERSUCH.md; the baseline of 2026-12-06 is one (pool saturation, decision of 2026-12-07).
 */
class BaselineCompletenessTest {
    private val results = Path.of(System.getProperty("protrack.perf.root"), "results")

    private fun baselineFiles(folder: Path): List<Path> =
        Files.list(folder).use { paths ->
            paths.filter { Files.isRegularFile(it) && it.name.startsWith("baseline-") && it.name.endsWith(".json") }.toList()
        }

    private val baseline: List<Pair<Path, MeasurementResult>> by lazy {
        PerfMain
            .resultFiles(results)
            .filter { it.name.startsWith("baseline-") }
            .sorted()
            .map { it to ResultJson.read(it) }
    }

    @Test
    fun `the baseline of 2026-12-06 is kept as a failed attempt with its reason`() {
        val folder = results.resolve("2026-12-06")
        assertThat(folder.resolve(FAILED)).exists()
        assertThat(Files.readAllLines(folder.resolve(FAILED))).anyMatch { it.startsWith("Grund:") && it.length > "Grund:".length + 10 }
        assertThat(baselineFiles(folder)).hasSize(12)
    }

    @Test
    fun `baseline holds three runs for every profile and state`() {
        val present = baseline.map { (_, r) -> "baseline-${r.hardwareProfile}-${r.state}-${r.run}" }.toSet()
        for (profile in listOf("S", "M")) {
            for (state in listOf("cold", "warm")) {
                for (run in 1..3) {
                    val name = "baseline-$profile-$state-$run"
                    assertThat(present).describedAs("$name is missing").contains(name)
                }
            }
        }
    }

    @Test
    fun `every baseline run measured one million open items without engine instances`() {
        assertThat(baseline).isNotEmpty()
        baseline.forEach { (file, r) ->
            val names = r.operations.map { it.name }
            assertThat(r.task).describedAs("$file task").isEqualTo("S0-4")
            assertThat(r.dataset.name).describedAs("$file dataset").isEqualTo("arch-1m")
            assertThat(r.dataset.openWorkItems).describedAs("$file open items").isGreaterThanOrEqualTo(1_000_000)
            assertThat(r.durationSec).describedAs("$file duration").isGreaterThanOrEqualTo(300.0)
            assertThat(names).describedAs("$file operations").contains(*(LoadProfile.BASELINE_MIX.keys + "db.lock_wait").toTypedArray())
            assertThat(names).describedAs("$file operations").doesNotContain("workflow.transition", "workflow.start")
            assertThat(r.gauges.single { it.name == "engine.tables.rows" }.value).describedAs("$file engine rows").isLessThan(1_000.0)
            val (cpu, users) = if (r.hardwareProfile == "S") "pg=1;jvm=1" to "25" else "pg=2;jvm=2" to "100"
            assertThat(r.environment["cpuLimit"]).describedAs("$file cpuLimit").isEqualTo(cpu)
            assertThat(r.environment["virtualUsers"]).describedAs("$file virtualUsers").isEqualTo(users)
        }
    }

    @Test
    fun `all baseline runs come from one commit`() {
        assertThat(baseline.map { it.first.parent }.distinct()).describedAs("folders of the baseline").hasSize(1)
        assertThat(baseline.map { it.second.gitCommit }.distinct()).hasSize(1)
    }

    private companion object {
        const val FAILED = "FEHLVERSUCH.md"
    }
}
