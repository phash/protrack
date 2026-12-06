package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.protrack.perf.testsupport.PerfPostgres
import org.springframework.jdbc.core.simple.JdbcClient
import java.nio.file.Path

@Tag("integration")
class GenerateDataTaskTest {
    @Test
    fun `generateData runs through Gradle with repo root and image from the build`(
        @TempDir cache: Path,
    ) {
        val repo = Path.of(System.getProperty("protrack.repo.root"))
        val db = PerfPostgres.access("gradle_gen")
        val pb =
            ProcessBuilder(
                "./gradlew",
                "--no-daemon",
                "--project-cache-dir",
                cache.toString(),
                ":perf:generateData",
                "-Psuite=baseline",
                "-Pdataset=ci-small",
            ).directory(repo.toFile()).redirectErrorStream(true)
        pb.environment().putAll(mapOf("PROTRACK_DB_URL" to db.url, "PROTRACK_DB_USER" to db.user, "PROTRACK_DB_PASSWORD" to db.password))
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        assertThat(p.waitFor()).describedAs(out).isEqualTo(0)
        assertThat(out).contains("perf: repo=$repo image=${System.getProperty("protrack.postgres.image")}")
        assertThat(out).containsPattern("generated ci-small: 11000 work items, 10000 open, \\d+ s, \\d+ work items/s")
        assertThat(
            JdbcClient
                .create(db.dataSource)
                .sql("SELECT count(*) FROM work_item")
                .query(Long::class.java)
                .single(),
        ).isEqualTo(11_000)
    }
}
