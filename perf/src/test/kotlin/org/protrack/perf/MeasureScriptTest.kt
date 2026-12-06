package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

class MeasureScriptTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))

    private fun dryRun(vararg a: String): List<String> {
        val p =
            ProcessBuilder(
                listOf("bash", "perf/scripts/measure.sh", "--dry-run") + a,
            ).directory(repo.toFile()).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readLines()
        assertThat(p.waitFor()).describedAs(out.joinToString("\n")).isEqualTo(0)
        return out
    }

    @Test
    fun `three runs, each cold then warm, cold after restart and cache drop`() {
        val lines = dryRun("baseline", "S", "arch-1m")
        val measures = lines.filter { it.contains(":perf:measure") }
        assertThat(measures.map { Regex("-Pstate=(\\w+) -Prun=(\\d)").find(it)!!.destructured.toList() })
            .containsExactly(
                listOf("cold", "1"),
                listOf("warm", "1"),
                listOf("cold", "2"),
                listOf("warm", "2"),
                listOf("cold", "3"),
                listOf("warm", "3"),
            )
        assertThat(measures).allMatch {
            it.contains("--no-daemon") && it.contains("-Psuite=baseline") && it.contains("-Pprofile=S") && it.contains("-Pdataset=arch-1m")
        }
        measures.filter { it.contains("-Pstate=cold") }.forEach { cold ->
            val i = lines.indexOf(cold)
            assertThat(lines[i - 2]).contains("db.sh restart S baseline")
            assertThat(lines[i - 1]).contains("sudo -n tee /proc/sys/vm/drop_caches")
        }
        measures.filter { it.contains("-Pstate=warm") }.forEach { warm ->
            assertThat(lines[lines.indexOf(warm) - 1]).contains("-Pstate=cold")
        }
    }

    @Test
    fun `unknown profile fails`() {
        val p =
            ProcessBuilder(
                "bash",
                "perf/scripts/measure.sh",
                "--dry-run",
                "baseline",
                "L",
                "arch-1m",
            ).directory(repo.toFile()).redirectErrorStream(true).start()
        p.inputStream.bufferedReader().readText()
        assertThat(p.waitFor()).isNotEqualTo(0)
    }

    @Test
    fun `without passwordless sudo the script stops before any other command`(
        @TempDir bin: Path,
    ) {
        val marker = bin.resolve("docker-called")
        val executable = PosixFilePermissions.fromString("rwxr-xr-x")
        Files.writeString(bin.resolve("sudo"), "#!/bin/sh\nexit 1\n")
        Files.writeString(bin.resolve("docker"), "#!/bin/sh\ntouch '$marker'\n")
        Files.setPosixFilePermissions(bin.resolve("sudo"), executable)
        Files.setPosixFilePermissions(bin.resolve("docker"), executable)
        val pb =
            ProcessBuilder(
                "bash",
                "perf/scripts/measure.sh",
                "baseline",
                "S",
                "arch-1m",
            ).directory(repo.toFile()).redirectErrorStream(true)
        pb.environment()["PATH"] = "$bin:${System.getenv("PATH")}"
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        assertThat(p.waitFor()).describedAs(out).isNotEqualTo(0)
        assertThat(out).contains("passwordless sudo is required for drop_caches")
        assertThat(marker).doesNotExist()
    }
}
