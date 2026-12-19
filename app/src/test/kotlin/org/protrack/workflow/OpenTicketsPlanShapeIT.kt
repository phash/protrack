package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workflow.internal.BatchWorkflowMigrationJob
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.UUID

/** Records the SQL text and the value of the parameter `after` of every statement the job sends. */
private class RecordingJdbc(
    private val delegate: JdbcClient,
) : JdbcClient by delegate {
    val statements = mutableListOf<String>()
    val afters = mutableListOf<Any?>()

    override fun sql(sql: String): JdbcClient.StatementSpec {
        statements += sql
        return Spec(delegate.sql(sql))
    }

    private inner class Spec(
        private val spec: JdbcClient.StatementSpec,
    ) : JdbcClient.StatementSpec by spec {
        override fun param(
            name: String,
            value: Any?,
        ): JdbcClient.StatementSpec {
            if (name == "after") afters += value
            return Spec(spec.param(name, value))
        }
    }
}

/**
 * Plan-Form von openTickets im generischen Plan (Aufgabe 46, Diagnose 2026-12-11 Abschnitt f) und Reihenfolge der Stapel.
 * Maßgeblich für Tor 2 bleibt der Plan auf arch-1m; dieser Test sichert nur die Form.
 */
class OpenTicketsPlanShapeIT : PostgresTestBase() {
    @Autowired lateinit var runtime: WorkflowRuntime

    /** Records the order of migrate calls and changes nothing. */
    private class RecordingRuntime(
        delegate: WorkflowRuntime,
    ) : WorkflowRuntime by delegate {
        val migrated = mutableListOf<UUID>()

        override fun migrate(
            workItemId: UUID,
            target: WorkflowModel,
            statusMapping: Map<StatusKey, StatusKey>,
        ): MigrationOutcome {
            migrated += workItemId
            return MigrationOutcome.UNCHANGED
        }
    }

    private val target = WorkflowTestModels.simple()

    private fun job(
        recordingJdbc: RecordingJdbc,
        recordingRuntime: RecordingRuntime,
    ) = BatchWorkflowMigrationJob(recordingRuntime, recordingJdbc)

    /** Open tickets of [versionId] in PostgreSQL's uuid order. */
    private fun openIdsInOrder(versionId: UUID): List<UUID> =
        jdbc
            .sql(
                """
                SELECT w.work_item_id FROM work_item_workflow w JOIN workflow_status s ON s.id = w.status_id
                WHERE w.definition_version_id = :v AND NOT s.is_end ORDER BY w.work_item_id
                """.trimIndent(),
            ).param("v", versionId)
            .query { rs, _ -> rs.getObject(1, UUID::class.java) }
            .list()

    @Test
    fun `the first batch starts after the nil uuid and the order is unchanged`() {
        val (openStatus, version) = data.workflowStatus(statusKey = "open")
        val (endStatus, _) = data.workflowStatus(statusKey = "done", category = "done", isEnd = true)
        val (otherStatus, otherVersion) = data.workflowStatus(definitionKey = "other", statusKey = "open")
        val ot = data.projectWithLevels("OT")
        val project = ot.id
        val level = ot.securityLevelIds[0]
        val type = data.type("ot_task")
        repeat(500) { data.workflowRow(data.workItem(project, type, level), openStatus, version) }
        repeat(3) { data.workflowRow(data.workItem(project, type, level), endStatus, version) }
        repeat(3) { data.workflowRow(data.workItem(project, type, level), otherStatus, otherVersion) }
        val expected = openIdsInOrder(version)
        assertThat(expected).hasSize(500)

        // exactly 500 open tickets: one full batch, then one empty query
        val jdbcA = RecordingJdbc(jdbc)
        val runtimeA = RecordingRuntime(runtime)
        val reportA = job(jdbcA, runtimeA).run(version, target, emptyMap(), batchSize = 500)
        assertThat(runtimeA.migrated).containsExactlyElementsOf(expected)
        assertThat(reportA.total).isEqualTo(500)
        assertThat(jdbcA.afters).containsExactly(UUID(0, 0), expected[499])

        // 200 per batch: 200, 200, 100
        val jdbcB = RecordingJdbc(jdbc)
        val runtimeB = RecordingRuntime(runtime)
        job(jdbcB, runtimeB).run(version, target, emptyMap(), batchSize = 200)
        assertThat(runtimeB.migrated).containsExactlyElementsOf(expected)
        assertThat(jdbcB.afters).containsExactly(UUID(0, 0), expected[199], expected[399])
    }

    @Test
    fun `open tickets of a version are read by an index range scan`() {
        val versionId = seedVersions(items = 100_000, versions = 200)

        val jdbcRec = RecordingJdbc(jdbc)
        job(jdbcRec, RecordingRuntime(runtime)).run(versionId, target, emptyMap(), batchSize = 100)
        val sql = jdbcRec.statements.distinct().single()
        assertThat(jdbcRec.afters).hasSizeGreaterThan(2)
        val first = jdbcRec.afters.first()
        val later = jdbcRec.afters[2]

        val plans = explainGeneric(sql, versionId, listOf(first, later), batchSize = 500)
        plans.forEach { plan ->
            println("openTickets generic plan:\n$plan")
            assertThat(plan).contains("$1").doesNotContain("Seq Scan on work_item_workflow")
            val lines = plan.lines()
            val node = lines.indexOfFirst { it.contains("using work_item_workflow_definition_version_idx on work_item_workflow") }
            assertThat(node).describedAs("index node in plan").isGreaterThanOrEqualTo(0)
            assertThat(lines[node].trim()).matches("(->\\s+)?Index (Only )?Scan using .*")
            val cond = lines.drop(node + 1).first { it.contains("Index Cond:") }
            assertThat(cond).contains("definition_version_id = \$1").contains("work_item_id > \$2")
        }
    }

    /** One definition with [versions] versions; [items] tickets spread evenly, every tenth in an end status. */
    private fun seedVersions(
        items: Int,
        versions: Int,
    ): UUID {
        val (openStatus, _) = data.workflowStatus(statusKey = "open")
        val (endStatus, _) = data.workflowStatus(statusKey = "done", category = "done", isEnd = true)
        jdbc
            .sql(
                """
                INSERT INTO workflow_definition_version (id, definition_id, version, bpmn_xml, needs_engine)
                SELECT gen_random_uuid(), d.id, g, '', false
                  FROM workflow_definition d, generate_series(2, :versions) g WHERE d.key = 'default'
                """.trimIndent(),
            ).param("versions", versions)
            .update()
        val plan = data.projectWithLevels("PLAN")
        val project = plan.id
        val level = plan.securityLevelIds[0]
        val type = data.type("plan_task")
        jdbc
            .sql(
                """
                INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id)
                SELECT gen_random_uuid(), :project, g, :type, 'item', CAST(g::text AS ltree), :level
                  FROM generate_series(1, :items) g
                """.trimIndent(),
            ).param("project", project)
            .param("type", type)
            .param("level", level)
            .param("items", items)
            .update()
        jdbc
            .sql(
                """
                INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id)
                SELECT i.id, i.project_id, CASE WHEN i.number % 10 = 0 THEN :endStatus ELSE :openStatus END, v.id
                  FROM work_item i
                  JOIN workflow_definition_version v ON v.version = (i.number % :versions) + 1
                  JOIN workflow_definition d ON d.id = v.definition_id AND d.key = 'default'
                 WHERE i.project_id = :project
                """.trimIndent(),
            ).param("endStatus", endStatus)
            .param("openStatus", openStatus)
            .param("versions", versions)
            .param("project", project)
            .update()
        jdbc.sql("ANALYZE work_item, workflow_status, workflow_definition_version, work_item_workflow").update()
        return jdbc
            .sql(
                """
                SELECT v.id FROM workflow_definition_version v JOIN workflow_definition d ON d.id = v.definition_id
                WHERE d.key = 'default' AND v.version = 2
                """.trimIndent(),
            ).query { rs, _ -> rs.getObject(1, UUID::class.java) }
            .single()
    }

    /** EXPLAIN EXECUTE of the statement as prepared statement with plan_cache_mode = force_generic_plan. */
    private fun explainGeneric(
        namedSql: String,
        versionId: UUID,
        afters: List<Any?>,
        batchSize: Int,
    ): List<String> {
        val numbered =
            namedSql
                .replace(Regex("(?<!:):from\\b"), "\\$1")
                .replace(Regex("(?<!:):after\\b"), "\\$2")
                .replace(Regex("(?<!:):batchSize\\b"), "\\$3")
        dataSource.connection.use { c ->
            c.autoCommit = false
            try {
                c.createStatement().use { st ->
                    st.execute("SET LOCAL plan_cache_mode = force_generic_plan")
                    st.execute("PREPARE open_tickets(uuid, uuid, int) AS $numbered")
                }
                return afters.map { after ->
                    val afterLiteral = after?.let { "'$it'::uuid" } ?: "NULL::uuid"
                    c.createStatement().use { st ->
                        st.executeQuery("EXPLAIN EXECUTE open_tickets('$versionId'::uuid, $afterLiteral, $batchSize)").use { rs ->
                            buildList { while (rs.next()) add(rs.getString(1)) }.joinToString("\n")
                        }
                    }
                }
            } finally {
                c.rollback()
                runCatching { c.createStatement().use { it.execute("DEALLOCATE open_tickets") } }
                c.autoCommit = true
            }
        }
    }
}
