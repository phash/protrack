package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class ComposeFilesTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private val image =
        "postgres:" +
            Files
                .readAllLines(repo.resolve("gradle/libs.versions.toml"))
                .first { it.startsWith("postgres-image") }
                .substringAfter('"')
                .substringBefore('"')

    private fun compose(profile: String) = repo.resolve("perf/compose/docker-compose.$profile.yml")

    @Test
    fun `compose files carry the limits of measuring rule 2`() {
        val s = Files.readString(compose("s"))
        val m = Files.readString(compose("m"))
        assertThat(
            s,
        ).contains("cpus: \"1\"", "mem_limit: 2g", "shared_buffers=512MB", "\${PROTRACK_POSTGRES_IMAGE", "protrack-perf-\${PERF_SUITE")
        assertThat(
            m,
        ).contains("cpus: \"2\"", "mem_limit: 5g", "shared_buffers=1280MB", "\${PROTRACK_POSTGRES_IMAGE", "protrack-perf-\${PERF_SUITE")
        listOf(s, m).forEach { assertThat(it).doesNotContainPattern("postgres:\\d") }
    }

    @Test
    fun `compose files carry max_connections of the hardware profile`() {
        HardwareProfile.entries.forEach { profile ->
            assertThat(Files.readString(compose(profile.name.lowercase())))
                .describedAs(profile.name)
                .contains("max_connections=${profile.pgMaxConnections}")
        }
    }

    @Test
    @Tag("integration")
    fun `docker compose accepts both files`() {
        listOf("s", "m").forEach { profile ->
            val pb =
                ProcessBuilder("docker", "compose", "-f", "perf/compose/docker-compose.$profile.yml", "config", "-q")
                    .directory(repo.toFile())
                    .redirectErrorStream(true)
            pb.environment().putAll(mapOf("PROTRACK_POSTGRES_IMAGE" to image, "PERF_SUITE" to "baseline"))
            val p = pb.start()
            val out = p.inputStream.bufferedReader().readText()
            assertThat(p.waitFor()).describedAs("$profile: $out").isEqualTo(0)
        }
    }
}
