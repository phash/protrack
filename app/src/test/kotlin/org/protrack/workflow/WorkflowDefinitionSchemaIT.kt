package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.FreshDatabase
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.TestData
import org.protrack.testsupport.TestData.Companion.DEFAULT_WORKFLOW
import org.protrack.testsupport.assertSqlState
import org.protrack.workflow.internal.BpmnGenerator
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.UUID

/** Schema aus V0026: Definitionen mit Geltungsbereich, Namen, Bindungen, letzter offener Status und die Vorgabe „Einfach“. */
class WorkflowDefinitionSchemaIT : PostgresTestBase() {
    private fun rows(
        client: JdbcClient,
        table: String,
    ): List<String?> =
        client.sql("SELECT (to_jsonb(t) - 'created_at')::text FROM $table t ORDER BY to_jsonb(t)::text").query(String::class.java).list()

    private fun defaults(client: JdbcClient) =
        listOf("workflow_definition", "workflow_definition_version", "workflow_status").map { rows(client, it) }

    @Test
    fun `an empty database gets the default from the template, the same one the test base restores`() {
        FreshDatabase.use(jdbc, postgres) { db ->
            db.migrate()

            val version =
                db.jdbc
                    .sql("SELECT * FROM workflow_definition_version")
                    .query()
                    .singleRow()
            assertThat(version["bpmn_xml"]).isEqualTo(BpmnGenerator.toBpmnXml(DEFAULT_WORKFLOW))
            assertThat(version["id"]).isEqualTo(DEFAULT_WORKFLOW.definitionVersionId)
            assertThat(version["created_by"]).isNull()
            assertThat(defaults(db.jdbc)).isEqualTo(defaults(jdbc))
            assertThat(defaults(db.jdbc).map { it.size }).containsExactly(1, 1, 3)
            assertThat(rows(db.jdbc, "work_item_workflow")).isEmpty()
        }
    }

    /** Tickets aus S1-2b haben keinen Ablauf; die Zeilen des Datengenerators haben schon einen, geschlossene ohne letzten offenen Status. */
    @Test
    fun `existing tickets keep their workflow or start in the default`() {
        FreshDatabase.use(jdbc, postgres) { db ->
            db.migrate("0025")
            val old = TestData(db.jdbc)
            val project = old.projectWithLevels("PT")
            val type = old.type("own")
            val (plain, open, closed) = List(3) { old.workItem(project.id, type, project.securityLevelIds[0]) }
            db.jdbc
                .sql(
                    """
                    INSERT INTO workflow_definition (id, key) VALUES (gen_random_uuid(), 'perf_mig_01');
                    INSERT INTO workflow_definition_version (id, definition_id, version, bpmn_xml, needs_engine)
                    SELECT gen_random_uuid(), id, 1, '', false FROM workflow_definition;
                    INSERT INTO workflow_status (id, definition_id, key, category, is_end)
                    SELECT gen_random_uuid(), id, s.key, s.key, s.is_end
                      FROM workflow_definition, (VALUES ('open', false), ('done', true)) AS s (key, is_end);
                    """.trimIndent(),
                ).update()
            for ((item, status) in listOf(open to "open", closed to "done")) {
                db.jdbc
                    .sql(
                        "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id, revision) " +
                            "SELECT :item, :project, s.id, v.id, 7 FROM workflow_status s, workflow_definition_version v WHERE s.key = :status",
                    ).param("item", item)
                    .param("project", project.id)
                    .param("status", status)
                    .update()
                old.agileRow(item, "m")
            }
            val agile = rows(db.jdbc, "work_item_agile")

            db.migrate()

            val states =
                db.jdbc
                    .sql(
                        """
                        SELECT w.work_item_id, d.key || '/' || s.key || '/' || w.revision AS state
                          FROM work_item_workflow w
                          JOIN workflow_status s ON s.id = w.status_id
                          JOIN workflow_definition_version v ON v.id = w.definition_version_id AND v.definition_id = s.definition_id
                          JOIN workflow_definition d ON d.id = s.definition_id
                         WHERE w.last_open_status_id IS NULL AND w.project_id = :project
                        """.trimIndent(),
                    ).param("project", project.id)
                    .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getString(2) }
                    .list()
            assertThat(states)
                .containsExactlyInAnyOrder(plain to "simple/open/1", open to "perf_mig_01/open/7", closed to "perf_mig_01/done/7")
            assertThat(rows(db.jdbc, "work_item_agile")).isEqualTo(agile)
            val names =
                db.jdbc
                    .sql(
                        "SELECT key || '=' || name FROM workflow_definition WHERE NOT is_fixed " +
                            "UNION ALL SELECT s.key || '=' || s.name FROM workflow_status s JOIN workflow_definition d " +
                            "ON d.id = s.definition_id AND NOT d.is_fixed",
                    ).query(String::class.java)
                    .list()
            assertThat(names).containsExactlyInAnyOrder("perf_mig_01=perf_mig_01", "open=open", "done=done")
        }
    }

    @Test
    fun `key is unique among global definitions and within a project`() {
        val a = data.projectWithLevels("AA").id
        val b = data.projectWithLevels("BB").id
        data.workflowDefinition("bug", a)
        data.workflowDefinition("bug", b)
        data.workflowDefinition("other")

        assertSqlState("23505") { data.workflowDefinition("bug", a) }
        assertSqlState("23505") { data.workflowDefinition("other") }
    }

    @Test
    fun `there is one fixed definition and it is global`() {
        jdbc.sql("UPDATE workflow_definition SET is_fixed = false").update()
        assertSqlState("23514") { data.workflowDefinition("own", data.projectWithLevels("AA").id, isFixed = true) }
        data.workflowDefinition("first", isFixed = true)
        assertSqlState("23505") { data.workflowDefinition("second", isFixed = true) }
    }

    @Test
    fun `names of definitions and statuses hold 1 to 100 characters`() {
        for (table in listOf("workflow_definition", "workflow_status")) {
            fun rename(name: String?) = jdbc.sql("UPDATE $table SET name = :name").param("name", name).update()
            assertThat(rename("ä".repeat(100))).isPositive()
            for (name in listOf("", " \t\n", "x".repeat(101))) assertSqlState("23514") { rename(name) }
            assertSqlState("23502") { rename(null) }
        }
    }

    @Test
    fun `a type has one global binding and one per project`() {
        val a = data.projectWithLevels("AA").id
        val b = data.projectWithLevels("BB").id
        val type = data.type("task")
        val definition = data.workflowDefinition("other")
        for (project in listOf(null, a, b)) data.workflowBinding(type, definition, project)

        for (project in listOf(null, a)) assertSqlState("23505") { data.workflowBinding(type, DEFAULT_WORKFLOW.definitionId, project) }
    }

    @Test
    fun `a definition of a project is bound only there`() {
        val a = data.projectWithLevels("AA").id
        val b = data.projectWithLevels("BB").id
        val type = data.type("task")
        val ofA = data.workflowDefinition("own", a)

        for (project in listOf(null, b)) refusedScope { data.workflowBinding(type, ofA, project) }
        data.workflowBinding(type, ofA, a)
        refusedScope { jdbc.sql("UPDATE workflow_binding SET project_id = NULL").update() }
        assertSqlState("23503") { data.workflowBinding(type, UuidV7.generate(), b) }
    }

    /** 23514 melden auch CHECKs; der Name zeigt, dass es diese Regel war. */
    private fun refusedScope(block: () -> Unit) {
        assertThatThrownBy { block() }.hasStackTraceContaining("workflow_binding_scope")
        assertSqlState("23514", block)
    }

    @Test
    fun `a binding holds its type, its project and its definition`() {
        val project = data.projectWithLevels("AA").id
        val type = data.type("task")
        val definition = data.workflowDefinition("other")
        data.workflowBinding(type, definition, project)
        jdbc.sql("DELETE FROM security_level").update()

        for ((table, id) in listOf("work_item_type" to type, "project" to project, "workflow_definition" to definition)) {
            assertSqlState("23001") { jdbc.sql("DELETE FROM $table WHERE id = :id").param("id", id).update() }
        }
    }

    @Test
    fun `the last open status cannot be deleted`() {
        val project = data.projectWithLevels("PT")
        val item = data.workItem(project.id, data.type("task"), project.securityLevelIds[0])
        val (open, _) = data.workflowStatus()
        val (done, version) = data.workflowStatus(statusKey = "done", category = "done", isEnd = true)
        data.workflowRow(item, done, version)
        jdbc.sql("UPDATE work_item_workflow SET last_open_status_id = :open").param("open", open).update()

        assertSqlState("23001") { jdbc.sql("DELETE FROM workflow_status WHERE id = :open").param("open", open).update() }
    }
}
