package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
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

    @Test
    @Tag("integration")
    fun `the diagnose overlay changes no limit of the profile`() {
        fun config(vararg files: String): JsonNode {
            val pb =
                ProcessBuilder(listOf("docker", "compose") + files.flatMap { listOf("-f", it) } + listOf("config", "--format", "json"))
                    .directory(repo.toFile())
                    .redirectErrorStream(false)
            pb.environment().putAll(mapOf("PROTRACK_POSTGRES_IMAGE" to image, "PERF_SUITE" to "baseline"))
            val p = pb.start()
            val out = p.inputStream.bufferedReader().readText()
            val err = p.errorStream.bufferedReader().readText()
            assertThat(p.waitFor()).describedAs(err).isEqualTo(0)
            return JsonMapper
                .builder()
                .build()
                .readTree(out)
                .path("services")
                .path("postgres")
        }
        val overlay = "perf/compose/docker-compose.diagnose.yml"
        listOf("s", "m").forEach { profile ->
            val file = "perf/compose/docker-compose.$profile.yml"
            val plain = config(file)
            val instrumented = config(file, overlay)

            // Everything but the entrypoint is the profile: cpus, mem_limit, command with shared_buffers and max_connections, volume.
            fun withoutEntrypoint(node: JsonNode) = (node.deepCopy() as ObjectNode).apply { remove("entrypoint") }
            assertThat(withoutEntrypoint(instrumented)).describedAs(profile).isEqualTo(withoutEntrypoint(plain))
            assertThat(plain.path("entrypoint").isNull || plain.path("entrypoint").isMissingNode).describedAs(profile).isTrue()
            val entrypoint = instrumented.path("entrypoint").joinToString(" ") { it.asText() }
            assertThat(entrypoint)
                .contains("-c shared_preload_libraries=pg_stat_statements,auto_explain")
                .contains("-c auto_explain.log_min_duration=200ms")
                .doesNotContain("max_connections", "shared_buffers", "cpus", "mem")
        }
    }
}
