package org.protrack.architecture

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.project.AgentLimitMode
import org.protrack.project.PermissionAction
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.TestData.Companion.DEFAULT_WORKFLOW
import java.util.UUID

class ViewContentIT : PostgresTestBase() {
    @Test
    fun `role grant view yields one row per role, action and member group`() {
        val g1 = data.group("g1")
        val g2 = data.group("g2")
        val editor = data.role("editor")
        val empty = data.role("empty")
        val ps =
            data.permissionScheme(
                "ps",
                mapOf(editor to setOf(PermissionAction.VIEW, PermissionAction.EDIT), empty to setOf(PermissionAction.VIEW)),
            )
        val ss = data.securityScheme("ss", listOf("public", "internal"), mapOf(editor to 1))
        val p = data.project("PT", ps, ss.id).id
        data.member(p, editor, g1)
        data.member(p, editor, g2)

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
        val project = data.projectWithLevels("PT")
        val p = project.id
        val item = data.workItem(p, data.type("task"), project.securityLevelIds[0])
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
        val project = data.projectWithLevels("PT")
        val p = project.id
        val t = data.type("task")
        val s = project.securityLevelIds[0]
        data.agileRow(data.workItem(p, t, s), "a")
        data.agileRow(data.workItem(p, t, s), "B")

        assertThat(jdbc.sql("SELECT rank FROM v_agile_item_v1 ORDER BY rank").query(String::class.java).list()).containsExactly("B", "a")
    }

    @Test
    fun `agile item view v2 carries project and status key`() {
        val project = data.projectWithLevels("PT")
        val p = project.id
        val item = data.workItem(p, data.type("task"), project.securityLevelIds[0])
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
        val project = data.projectWithLevels("PT")
        val p = project.id
        val item = data.workItem(p, data.type("task"), project.securityLevelIds[0])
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

    @Test
    fun `token grant view carries one row per token, project and allowed action`() {
        val p = data.projectWithLevels("PT").id
        data.agentLimit(p, actions = setOf(PermissionAction.EDIT, PermissionAction.PLAN))
        data.agentLimit(data.projectWithLevels("QQ").id, AgentLimitMode.OFF)
        val user = data.user("anna")
        val token = data.token(user, actions = setOf(PermissionAction.VIEW, PermissionAction.EDIT, PermissionAction.CREATE))

        assertThat(rows("v_project_token_grant_v1")).containsExactlyInAnyOrder(
            mapOf("token_id" to token, "user_id" to user, "project_id" to p, "action" to "view"),
            mapOf("token_id" to token, "user_id" to user, "project_id" to p, "action" to "edit"),
        )
    }

    private fun rows(
        view: String,
        columns: String = "*",
    ): List<Map<String, Any?>> = jdbc.sql("SELECT $columns FROM $view").query().listOfRows()

    @Test
    fun `search views carry the full text of tickets and of comments that are not deleted`() {
        val project = data.projectWithLevels("PT")
        val item = data.workItem(project.id, data.type("task"), project.securityLevelIds[0], title = "Titel", description = "Text")
        val user = data.user("anna")
        data.comment(item, user, "Kommentar")
        data.comment(item, user, null)

        val columns = "work_item_id, document::text AS document"
        assertThat(rows("v_workitem_search_v1", columns))
            .containsExactly(mapOf("work_item_id" to item, "document" to "'text':2B 'titel':1A"))
        assertThat(rows("v_workitem_comment_search_v1", columns))
            .containsExactly(mapOf("work_item_id" to item, "document" to "'kommentar':1C"))
    }

    @Test
    fun `activity view tells who changed a ticket and when, but not what`() {
        val project = data.projectWithLevels("PT")
        val item = data.workItem(project.id, data.type("task"), project.securityLevelIds[0])
        val user = data.user("anna")
        val token = data.token(user)
        data.activity(item, user)
        data.activity(item, user, token)
        data.activity(item, null)

        val rows = rows("v_workitem_activity_v1")
        assertThat(rows.map { it - "created_at" }).containsExactlyInAnyOrder(
            mapOf("work_item_id" to item, "actor_kind" to "human", "principal_id" to user, "token_id" to null),
            mapOf("work_item_id" to item, "actor_kind" to "agent", "principal_id" to user, "token_id" to token),
            mapOf("work_item_id" to item, "actor_kind" to "system", "principal_id" to null, "token_id" to null),
        )
        assertThat(rows).allSatisfy { assertThat(it["created_at"]).isNotNull() }
    }

    @Test
    fun `type view v2 and binding view carry the project, null for global rows`() {
        val p = data.projectWithLevels("PT").id
        val global = data.type("task")
        val own = data.type("own", projectId = p)
        val globalField = data.field("customer", "text")
        val ownField = data.field("severity", "select", projectId = p)
        data.binding(global, globalField)
        data.binding(own, globalField, projectId = p)
        data.binding(global, ownField, projectId = p)

        assertThat(rows("v_workitem_type_v2")).containsExactlyInAnyOrder(
            mapOf("id" to global, "project_id" to null, "name" to "task"),
            mapOf("id" to own, "project_id" to p, "name" to "own"),
        )
        assertThat(rows("v_workitem_field_binding_v1")).containsExactlyInAnyOrder(
            mapOf("type_id" to global, "field_id" to globalField, "project_id" to null),
            mapOf("type_id" to own, "field_id" to globalField, "project_id" to p),
            mapOf("type_id" to global, "field_id" to ownField, "project_id" to p),
        )
    }

    @Test
    fun `status view carries names of status and workflow and the project of the workflow`() {
        val p = data.projectWithLevels("PT").id
        val own = data.workflowDefinition("own", p)
        val status = UUID.randomUUID()
        jdbc
            .sql(
                "INSERT INTO workflow_status (id, definition_id, key, name, category, is_end) " +
                    "VALUES (:id, :definition, 'in_review', 'In Prüfung', 'in_progress', false)",
            ).param("id", status)
            .param("definition", own)
            .update()

        val rows = rows("v_workflow_status_v1")
        assertThat(rows).hasSize(1 + DEFAULT_WORKFLOW.statuses.size).contains(
            mapOf(
                "id" to status,
                "definition_id" to own,
                "definition_name" to "own",
                "project_id" to p,
                "name" to "In Prüfung",
                "category" to "in_progress",
            ),
            mapOf(
                "id" to DEFAULT_WORKFLOW.statuses[0].id,
                "definition_id" to DEFAULT_WORKFLOW.definitionId,
                "definition_name" to "Einfach",
                "project_id" to null,
                "name" to "Offen",
                "category" to "open",
            ),
        )
    }
}
