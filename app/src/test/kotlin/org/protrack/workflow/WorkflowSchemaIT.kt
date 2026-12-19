package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState
import java.util.UUID

class WorkflowSchemaIT : PostgresTestBase() {
    private lateinit var p: UUID
    private lateinit var a: UUID
    private lateinit var b: UUID

    @BeforeEach
    fun twoWorkItems() {
        val project = data.projectWithLevels("PT")
        p = project.id
        val t = data.type("task")
        val s = project.securityLevelIds[0]
        a = data.workItem(p, t, s)
        b = data.workItem(p, t, s)
    }

    @Test
    fun `state row starts with revision 1 and without instance`() {
        val (status, version) = data.workflowStatus()
        data.workflowRow(a, status, version)

        val row =
            jdbc
                .sql("SELECT revision, process_instance_id FROM work_item_workflow WHERE work_item_id = :a")
                .param("a", a)
                .query()
                .singleRow()
        assertThat(row["revision"]).isEqualTo(1L)
        assertThat(row["process_instance_id"]).isNull()
    }

    @Test
    fun `one state row per work item`() {
        val (status, version) = data.workflowStatus()
        data.workflowRow(a, status, version)
        assertSqlState("23505") { data.workflowRow(a, status, version) }
    }

    @Test
    fun `status category accepts open in_progress done only`() {
        assertSqlState("23514") { data.workflowStatus(statusKey = "x", category = "closed") }
    }

    @Test
    fun `status key is unique per definition and version number per definition`() {
        data.workflowStatus(definitionKey = "d", statusKey = "open")
        assertSqlState("23505") { data.workflowStatus(definitionKey = "d", statusKey = "open") }
        assertSqlState("23505") {
            jdbc
                .sql(
                    "INSERT INTO workflow_definition_version (id, definition_id, version, bpmn_xml, needs_engine) " +
                        "SELECT :id, id, 1, '', false FROM workflow_definition WHERE key = 'd'",
                ).param("id", UuidV7.generate())
                .update()
        }
    }

    @Test
    fun `a work item with a state row cannot be deleted and a used status neither`() {
        val (status, version) = data.workflowStatus()
        data.workflowRow(a, status, version)
        // ON DELETE RESTRICT (über die Modulgrenze und im Modul workflow): PostgreSQL meldet 23001 (restrict_violation).
        assertSqlState("23001") { jdbc.sql("DELETE FROM work_item WHERE id = :a").param("a", a).update() }
        assertSqlState("23001") { jdbc.sql("DELETE FROM workflow_status WHERE id = :status").param("status", status).update() }
    }

    @Test
    fun `a workflow row needs the project of its work item`() {
        val (status, version) = data.workflowStatus()
        val other = data.projectWithLevels("OT").id
        assertSqlState("23503") {
            jdbc
                .sql(
                    "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                        "VALUES (:a, :other, :status, :version)",
                ).param("a", a)
                .param("other", other)
                .param("status", status)
                .param("version", version)
                .update()
        }
        assertSqlState("23502") {
            jdbc
                .sql("INSERT INTO work_item_workflow (work_item_id, status_id, definition_version_id) VALUES (:a, :status, :version)")
                .param("a", a)
                .param("status", status)
                .param("version", version)
                .update()
        }
    }
}
