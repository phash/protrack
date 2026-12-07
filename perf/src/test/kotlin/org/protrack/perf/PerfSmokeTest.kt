package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.protrack.perf.data.DatasetProfile
import org.protrack.perf.load.LoadProfile
import org.protrack.perf.result.Dataset
import org.protrack.perf.result.ResultJson
import org.protrack.perf.testsupport.PerfPostgres
import java.nio.file.Path

@Tag("integration")
class PerfSmokeTest {
    @TempDir lateinit var out: Path

    @Test
    fun `ci-small runs the whole chain and writes a valid result`() {
        val ds = PerfPostgres.freshDatabase("smoke")
        val path =
            BaselineRun(ds, DatasetProfile.CI_SMALL, LoadProfile("S", 4, 0.8, 20, 1, 3, LoadProfile.BASELINE_MIX))
                .execute(
                    state = "cold",
                    run = 1,
                    generate = true,
                    resultsRoot = out,
                    environment = mapOf("host" to "test", "cpuLimit" to "none", "memoryLimit" to "none"),
                )
        val r = ResultJson.read(path)
        assertThat(r.suite).isEqualTo("baseline")
        assertThat(r.task).isEqualTo("S0-4")
        assertThat(r.dataset).isEqualTo(Dataset("ci-small", 1, 10_000))
        assertThat(r.operations.map { it.name }).containsExactlyInAnyOrder(*(LoadProfile.BASELINE_MIX.keys + "db.lock_wait").toTypedArray())
        assertThat(r.operations.sumOf { it.errors }).isEqualTo(0)
        assertThat(r.gauges.map { it.name }).contains("engine.tables.rows", "db.total.bytes")
        assertThat(r.durationSec).isGreaterThanOrEqualTo(3.0)
    }
}
