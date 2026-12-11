package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.protrack.perf.data.DatasetProfile
import java.nio.file.Path

class PerfArgsTest {
    private val measure = listOf("measure", "--suite=baseline", "--dataset=arch-1m", "--profile=S", "--state=cold", "--run=2")

    private fun replaced(
        key: String,
        value: String,
    ) = measure.map { if (it.startsWith("--$key=")) "--$key=$value" else it }

    @Test
    fun `measure with all options`() {
        assertThat(PerfArgs.parse(measure)).isEqualTo(PerfCommand.Measure("baseline", DatasetProfile.ARCH_1M, HardwareProfile.S, "cold", 2))
    }

    @Test
    fun `generate with suite and dataset`() {
        assertThat(PerfArgs.parse(listOf("generate", "--suite=baseline", "--dataset=ci-small")))
            .isEqualTo(PerfCommand.Generate("baseline", DatasetProfile.CI_SMALL))
    }

    @Test
    fun `evaluate without options`() {
        assertThat(PerfArgs.parse(listOf("evaluate"))).isEqualTo(PerfCommand.Evaluate)
    }

    @Test
    fun `measure accepts lockdiag and rejects unknown options`() {
        assertThat(PerfArgs.parse(measure + "--lockdiag=/srv/diagnose/locks.tsv"))
            .isEqualTo(
                PerfCommand.Measure("baseline", DatasetProfile.ARCH_1M, HardwareProfile.S, "cold", 2, Path.of("/srv/diagnose/locks.tsv")),
            )
        assertThat((PerfArgs.parse(measure) as PerfCommand.Measure).lockdiag).isNull()
        listOf(
            measure + "--lockdiag=" to "lockdiag",
            measure + "--frobnicate=1" to "frobnicate",
            listOf("generate", "--suite=baseline", "--dataset=ci-small", "--lockdiag=/srv/diagnose/locks.tsv") to "lockdiag",
            listOf("evaluate", "--lockdiag=/srv/diagnose/locks.tsv") to "lockdiag",
        ).forEach { (args, name) ->
            assertThatThrownBy { PerfArgs.parse(args) }
                .describedAs(args.joinToString(" "))
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessageContaining(name)
        }
    }

    @Test
    fun `invalid values name their argument`() {
        listOf(
            replaced("suite", "smoke") to "suite",
            replaced("suite", "rechenkern") to "suite",
            replaced("dataset", "huge") to "dataset",
            replaced("profile", "L") to "profile",
            replaced("state", "hot") to "state",
            replaced("run", "0") to "run",
            listOf("frobnicate") to "command",
        ).forEach { (args, name) ->
            assertThatThrownBy { PerfArgs.parse(args) }
                .describedAs(args.joinToString(" "))
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessageContaining(name)
        }
    }
}
