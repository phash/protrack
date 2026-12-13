package org.protrack.architecture

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import java.util.UUID

class ViewContentIT : PostgresTestBase() {
    @Test
    fun `role grant view yields one row per role, action and member group`() {
        val p = data.project("PT")
        val g1 = data.group("g1")
        val g2 = data.group("g2")
        val editor = data.role(p, "editor", clearanceRank = 1, actions = setOf("view", "edit"))
        data.roleMember(editor, g1)
        data.roleMember(editor, g2)
        data.role(p, "empty", actions = setOf("view"))

        val rows =
            jdbc
                .sql("SELECT project_id, group_id, action, clearance_rank FROM v_project_role_grant_v1")
                .query { rs, _ ->
                    listOf(rs.getObject("project_id", UUID::class.java), rs.getString("action"), rs.getInt("clearance_rank"))
                }.list()
        assertThat(rows).hasSize(4)
        assertThat(rows.map { it[1] }.toSet()).containsExactlyInAnyOrder("view", "edit")
        assertThat(rows).allSatisfy { assertThat(it[0]).isEqualTo(p) }
        assertThat(rows).allSatisfy { assertThat(it[2]).isEqualTo(1) }
    }

    @Test
    fun `workflow item view carries key and category of the current status`() {
        val p = data.project("PT")
        val item = data.workItem(p, data.type("task"), data.securityLevel(p, "public", 0))
        val (status, version) = data.workflowStatus(statusKey = "in_review", category = "in_progress")
        data.workflowRow(item, status, version)

        val row =
            jdbc
                .sql("SELECT status_key, status_category, revision FROM v_workflow_item_v1 WHERE work_item_id = :id")
                .param("id", item)
                .query { rs, _ -> Triple(rs.getString("status_key"), rs.getString("status_category"), rs.getLong("revision")) }
                .single()
        assertThat(row).isEqualTo(Triple("in_review", "in_progress", 1L))
    }

    @Test
    fun `rank keeps bytewise order through the agile view`() {
        val p = data.project("PT")
        val t = data.type("task")
        val s = data.securityLevel(p, "public", 0)
        data.agileRow(data.workItem(p, t, s), "a")
        data.agileRow(data.workItem(p, t, s), "B")

        assertThat(jdbc.sql("SELECT rank FROM v_agile_item_v1 ORDER BY rank").query(String::class.java).list()).containsExactly("B", "a")
    }

    @Test
    fun `agile item view v2 carries project and status key`() {
        val p = data.project("PT")
        val item = data.workItem(p, data.type("task"), data.securityLevel(p, "public", 0))
        val (status, version) = data.workflowStatus(statusKey = "in_review", category = "in_progress")
        data.workflowRow(item, status, version)
        data.agileRow(item, "m")

        val row =
            jdbc
                .sql("SELECT project_id, status_key, rank FROM v_agile_item_v2 WHERE work_item_id = :id")
                .param("id", item)
                .query { rs, _ -> Triple(rs.getObject("project_id", UUID::class.java), rs.getString("status_key"), rs.getString("rank")) }
                .single()
        assertThat(row).isEqualTo(Triple(p, "in_review", "m"))
    }

    @Test
    fun `workflow item view v2 carries the project`() {
        val p = data.project("PT")
        val item = data.workItem(p, data.type("task"), data.securityLevel(p, "public", 0))
        val (status, version) = data.workflowStatus(statusKey = "in_review", category = "in_progress")
        data.workflowRow(item, status, version)

        val row =
            jdbc
                .sql("SELECT project_id, status_key, status_category FROM v_workflow_item_v2 WHERE work_item_id = :id")
                .param("id", item)
                .query { rs, _ ->
                    Triple(rs.getObject("project_id", UUID::class.java), rs.getString("status_key"), rs.getString("status_category"))
                }.single()
        assertThat(row).isEqualTo(Triple(p, "in_review", "in_progress"))
    }
}
