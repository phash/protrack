package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.ResultJson
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.name

/**
 * The comparison measurement A against B (S0-6b) is the set of runtime-* files in folders without FEHLVERSUCH.md (plan header,
 * Nachtrag 2026-12-07). There is no exception for either variant: both are measured completely.
 */
class ComparisonCompletenessTest {
    private val results = Path.of(System.getProperty("protrack.perf.root"), "results")

    private val comparison: List<Pair<Path, MeasurementResult>> by lazy {
        Files
            .walk(results)
            .use { paths ->
                paths
                    .filter { Files.isRegularFile(it) && it.name.startsWith("runtime-") && it.name.endsWith(".json") }
                    .filter { !Files.exists(it.parent.resolve(FAILED)) }
                    .sorted()
                    .toList()
            }.map { it to ResultJson.read(it) }
    }

    @Test
    fun `both variants hold three runs for every profile and state`() {
        val present = comparison.map { (_, r) -> "${r.suite}-${r.hardwareProfile}-${r.state}-${r.run}" }.toSet()
        for (suite in listOf("runtime-a", "runtime-b")) {
            for (profile in listOf("S", "M")) {
                for (state in listOf("cold", "warm")) {
                    for (run in 1..3) {
                        val name = "$suite-$profile-$state-$run"
                        assertThat(present).describedAs("$name is missing").contains(name)
                    }
                }
            }
        }
    }

    @Test
    fun `every comparison run measured one million open tickets`() {
        assertThat(comparison).isNotEmpty()
        comparison.forEach { (file, r) ->
            assertThat(r.task).describedAs("$file task").isEqualTo("S0-6b")
            assertThat(r.dataset.name).describedAs("$file dataset").isEqualTo("arch-1m")
            assertThat(r.dataset.openWorkItems).describedAs("$file open tickets").isGreaterThanOrEqualTo(1_000_000)
            assertThat(r.durationSec).describedAs("$file duration").isGreaterThanOrEqualTo(300.0)
            assertThat(r.operations.map { it.name })
                .describedAs("$file operations")
                .contains("workflow.transition", "workflow.start", "workflow.migrate_batch", "db.lock_wait")
            assertThat(r.gauges.map { it.name })
                .describedAs("$file gauges")
                .contains("engine.tables.rows", "engine.tables.bytes", "engine.tables.dead_tuple_ratio", "db.total.bytes")
        }
    }

    @Test
    fun `variant A carries an instance per open ticket, variant B none for the simple model`() {
        comparison.forEach { (file, r) ->
            val rows = r.gauges.single { it.name == "engine.tables.rows" }.value
            if (r.suite == "runtime-a") {
                assertThat(rows).describedAs("$file engine rows").isGreaterThanOrEqualTo(1_000_000.0)
            } else {
                assertThat(rows).describedAs("$file engine rows").isLessThan(1_000.0)
            }
        }
    }

    @Test
    fun `A and B were measured on the same commit`() {
        assertThat(comparison.map { it.second.gitCommit }.distinct()).hasSize(1)
    }

    private companion object {
        const val FAILED = "FEHLVERSUCH.md"
    }
}
