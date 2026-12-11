package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class PerfMainTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))

    @Test
    fun `a missing image property stops the run before the JVM check`() {
        val image = System.getProperty("protrack.postgres.image")
        System.clearProperty("protrack.postgres.image")
        try {
            assertThatThrownBy {
                PerfMain.run(listOf("measure", "--suite=baseline", "--dataset=ci-small", "--profile=S", "--state=cold", "--run=1"), repo)
            }.isInstanceOf(IllegalStateException::class.java)
                .hasMessage("protrack.postgres.image is not set")
        } finally {
            if (image != null) System.setProperty("protrack.postgres.image", image)
        }
    }

    @Test
    fun `a results root inside the working tree is rejected`(
        @TempDir outside: Path,
    ) {
        assertThat(PerfMain.resultsRoot(repo, null)).isEqualTo(repo.resolve("perf/results"))
        assertThat(PerfMain.resultsRoot(repo, outside.resolve("diagnose").toString())).isEqualTo(outside.resolve("diagnose"))
        listOf(
            "perf/diagnose",
            repo.resolve("perf/diagnose").toString(),
            repo.toString(),
            repo.resolve("build/../perf/results").toString(),
        ).forEach { configured ->
            assertThatThrownBy { PerfMain.resultsRoot(repo, configured) }
                .describedAs(configured)
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessageContaining("protrack.perf.resultsRoot")
        }
        // The same rule holds for the lock diagnosis file.
        assertThatThrownBy { PerfMain.outsideWorkingTree(repo, Path.of("locks.tsv"), "--lockdiag") }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("--lockdiag")
        // PerfMain.run checks the property before anything else of a measuring run.
        val before = System.getProperty(PerfMain.RESULTS_ROOT_PROPERTY)
        System.setProperty(PerfMain.RESULTS_ROOT_PROPERTY, "perf/diagnose")
        try {
            assertThatThrownBy {
                PerfMain.run(listOf("measure", "--suite=baseline", "--dataset=ci-small", "--profile=S", "--state=warm", "--run=1"), repo)
            }.isInstanceOf(IllegalArgumentException::class.java)
                .hasMessageContaining("protrack.perf.resultsRoot")
        } finally {
            when (before) {
                null -> System.clearProperty(PerfMain.RESULTS_ROOT_PROPERTY)
                else -> System.setProperty(PerfMain.RESULTS_ROOT_PROPERTY, before)
            }
        }
    }

    @Test
    @Tag("integration")
    fun `the measure task passes resultsRoot and lockdiag to PerfMain`(
        @TempDir cache: Path,
    ) {
        fun measure(vararg extra: String): String {
            val p =
                ProcessBuilder(
                    listOf(
                        "./gradlew",
                        "--no-daemon",
                        "--project-cache-dir",
                        cache.toString(),
                        ":perf:measure",
                        "-Psuite=baseline",
                        "-Pdataset=ci-small",
                        "-Pprofile=S",
                        "-Pstate=warm",
                        "-Prun=1",
                    ) + extra,
                ).directory(repo.toFile()).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            assertThat(p.waitFor()).describedAs(out).isNotEqualTo(0)
            return out
        }
        assertThat(measure("-PresultsRoot=perf/diagnose")).contains("protrack.perf.resultsRoot must be an absolute path")
        assertThat(measure("-Plockdiag=locks.tsv")).contains("--lockdiag must be an absolute path")
    }

    @Test
    fun `the measuring context gets the pool size of its profile`() {
        fun measure(profile: String) =
            PerfArgs.parse(listOf("measure", "--suite=baseline", "--dataset=arch-1m", "--profile=$profile", "--state=cold", "--run=1"))
        assertThat(PerfMain.springArgs(measure("S")))
            .containsExactly("--protrack.workflow.runtime=b", "--spring.datasource.hikari.maximum-pool-size=30")
        assertThat(PerfMain.springArgs(measure("M")))
            .containsExactly("--protrack.workflow.runtime=b", "--spring.datasource.hikari.maximum-pool-size=105")
        assertThat(PerfMain.springArgs(PerfArgs.parse(listOf("generate", "--suite=baseline", "--dataset=arch-1m"))))
            .containsExactly("--protrack.workflow.runtime=b")
    }
}
