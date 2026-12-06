package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class DbScriptTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private val image =
        "postgres:" +
            Files
                .readAllLines(repo.resolve("gradle/libs.versions.toml"))
                .first { it.startsWith("postgres-image") }
                .substringAfter('"')
                .substringBefore('"')

    private fun db(vararg args: String): Pair<Int, List<String>> {
        val p = ProcessBuilder(listOf("bash", "perf/scripts/db.sh") + args).directory(repo.toFile()).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readLines()
        return p.waitFor() to out
    }

    @Test
    fun `dry run of up prints image, suite, volume and compose call`() {
        val (code, out) = db("--dry-run", "up", "S", "baseline")
        val text = out.joinToString("\n")
        assertThat(code).describedAs(text).isEqualTo(0)
        assertThat(text)
            .contains("PROTRACK_POSTGRES_IMAGE=$image")
            .contains("PERF_SUITE=baseline")
            .contains("docker volume create protrack-perf-baseline")
            .contains("-f perf/compose/docker-compose.s.yml up -d --wait")
    }

    @Test
    fun `profile M selects the M file`() {
        val (code, out) = db("--dry-run", "up", "M", "baseline")
        val text = out.joinToString("\n")
        assertThat(code).describedAs(text).isEqualTo(0)
        assertThat(text).contains("docker-compose.m.yml").doesNotContain("docker-compose.s.yml")
    }

    @Test
    fun `down never removes a volume`() {
        val (code, out) = db("--dry-run", "down", "S", "baseline")
        assertThat(code).describedAs(out.joinToString("\n")).isEqualTo(0)
        assertThat(out).noneMatch { it.contains(" -v") || it.contains("volume rm") }
    }

    @Test
    fun `unknown profile and unknown subcommand fail`() {
        assertThat(db("--dry-run", "up", "L", "baseline").first).isNotEqualTo(0)
        assertThat(db("--dry-run", "frobnicate", "S", "baseline").first).isNotEqualTo(0)
    }
}
