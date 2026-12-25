package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.flowable.engine.ProcessEngine
import org.junit.jupiter.api.Test
import org.protrack.ProTrackApplication
import org.protrack.testsupport.PostgresTestBase
import org.springframework.boot.builder.SpringApplicationBuilder

class RestartOnExistingDatabaseIT : PostgresTestBase() {
    private data class Snapshot(
        val flywayRows: Long,
        val publicTables: Long,
        val engineSchemaVersion: String,
    )

    private fun snapshot() =
        Snapshot(
            flywayRows = jdbc.sql("SELECT count(*) FROM flyway_schema_history").query(Long::class.java).single(),
            publicTables =
                jdbc
                    .sql("SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'")
                    .query(Long::class.java)
                    .single(),
            engineSchemaVersion =
                jdbc
                    .sql("SELECT value_ FROM act_ge_property WHERE name_ = 'schema.version'")
                    .query(String::class.java)
                    .single(),
        )

    @Test
    fun `second start on the existing database changes neither flyway history nor engine schema`() {
        val before = snapshot()

        SpringApplicationBuilder(ProTrackApplication::class.java)
            .run(
                "--server.port=0",
                "--spring.datasource.url=${postgres.jdbcUrl}",
                "--spring.datasource.username=${postgres.username}",
                "--spring.datasource.password=${postgres.password}",
            ).use { second ->
                assertThat(second.getBean(ProcessEngine::class.java).name).isEqualTo("default")
            }

        assertThat(snapshot()).isEqualTo(before)
    }
}
