package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.protrack.perf.data.DatasetProfile
import org.protrack.perf.load.LoadProfile
import org.protrack.perf.result.ResultJson
import org.protrack.perf.testsupport.PerfPostgres
import org.protrack.workflow.RuntimeVariant
import org.springframework.jdbc.core.simple.JdbcClient
import java.nio.file.Path
import java.util.UUID

@Tag("integration")
class RuntimeSmokeTest {
    @TempDir lateinit var out: Path
    private val env =
        mapOf(
            "host" to "t",
            "cpuLimit" to "none",
            "memoryLimit" to "none",
            "budgetsSha256" to "1".repeat(64),
            "ruleSha256" to "2".repeat(64),
        )

    @ParameterizedTest
    @CsvSource("a, runtime-a, A_ALWAYS_ENGINE", "b, runtime-b, B_ENGINE_ON_DEMAND")
    fun `ci-small runs the comparison chain`(
        property: String,
        suite: String,
        variant: RuntimeVariant,
    ) {
        PerfContext.start(PerfPostgres.emptyDatabase("smoke_$property"), "protrack.workflow.runtime=$property").use { ctx ->
            assertThat(ctx.runtime.variant).isEqualTo(variant)
            val load = LoadProfile("S", 4, 0.8, 20, 1, 5, LoadProfile.RUNTIME_MIX)
            val path =
                RuntimeRun(
                    ctx.dataSource,
                    ctx.runtime,
                    ctx.migrationJob,
                    ctx.registry,
                    ctx.tx,
                    ctx.queries,
                    DatasetProfile.CI_SMALL,
                    load,
                    migrationIntervalMs = 1_000,
                ).execute("cold", 1, generate = true, resultsRoot = out, environment = env)
            val r = ResultJson.read(path)
            assertThat(r.suite).isEqualTo(suite)
            assertThat(r.task).isEqualTo("S0-6b")
            assertThat(
                r.operations.map { it.name },
            ).contains("workflow.transition", "workflow.start", "workflow.migrate_batch", "db.lock_wait")
            assertThat(r.operations.sumOf { it.errors }).isEqualTo(0)
            val engineRows = r.gauges.single { it.name == "engine.tables.rows" }.value
            if (variant == RuntimeVariant.A_ALWAYS_ENGINE) {
                assertThat(engineRows).isGreaterThanOrEqualTo(10_000.0)
            } else {
                assertThat(engineRows).isLessThan(1_000.0)
            }

            val jdbc = JdbcClient.create(ctx.dataSource)
            // Status-Invariante nach dem Lauf: Tabelle und Laufzeit stimmen für eine Stichprobe überein
            jdbc
                .sql("SELECT work_item_id FROM v_workflow_item_v1 WHERE status_category <> 'done' ORDER BY work_item_id LIMIT 200")
                .query(UUID::class.java)
                .list()
                .forEach { id ->
                    val key =
                        jdbc
                            .sql("SELECT status_key FROM v_workflow_item_v1 WHERE work_item_id = ?")
                            .param(id)
                            .query(String::class.java)
                            .single()
                    assertThat(
                        ctx.runtime
                            .state(id!!)!!
                            .status.key.value,
                    ).isEqualTo(key)
                }
            // 3.3: keine Transition und keine Migration schreibt eine Planzeile (neue Tickets beginnen mit Revision 1)
            assertThat(jdbc.sql("SELECT count(*) FROM work_item_schedule WHERE revision > 1").query(Long::class.java).single()).isEqualTo(0)
            // Migrationsgruppen: jede Gruppe steht geschlossen auf genau einer Version
            assertThat(
                jdbc
                    .sql(
                        """SELECT count(*) FROM (SELECT d.key FROM work_item_workflow ww
                JOIN workflow_definition_version v ON v.id = ww.definition_version_id JOIN workflow_definition d ON d.id = v.definition_id
                WHERE d.key LIKE 'perf_mig_%' GROUP BY d.key HAVING count(DISTINCT v.version) > 1) x""",
                    ).query(Long::class.java)
                    .single(),
            ).isEqualTo(0)
        }
    }
}
