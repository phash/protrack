package org.protrack.testsupport

import org.protrack.common.UuidV7
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.UUID

/** Legt Testzeilen direkt per SQL an; jede ID ist eine UUIDv7, `display_name` und `name` sind gleich dem Schlüssel. */
class TestData(
    private val jdbc: JdbcClient,
) {
    fun user(login: String): UUID = insert("INSERT INTO app_user (id, login, display_name) VALUES (:id, :login, :login)", "login" to login)

    fun group(key: String): UUID = insert("INSERT INTO user_group (id, key, name) VALUES (:id, :key, :key)", "key" to key)

    fun groupMember(
        groupId: UUID,
        userId: UUID,
    ) {
        jdbc
            .sql("INSERT INTO group_member (group_id, user_id) VALUES (:groupId, :userId)")
            .param("groupId", groupId)
            .param("userId", userId)
            .update()
    }

    fun project(
        key: String,
        timeZone: String = "Europe/Berlin",
    ): UUID =
        insert(
            "INSERT INTO project (id, key, name, time_zone) VALUES (:id, :key, :key, :timeZone)",
            "key" to key,
            "timeZone" to timeZone,
        )

    fun securityLevel(
        projectId: UUID,
        key: String,
        rank: Int,
    ): UUID =
        insert(
            "INSERT INTO security_level (id, project_id, key, rank) VALUES (:id, :projectId, :key, :rank)",
            "projectId" to projectId,
            "key" to key,
            "rank" to rank,
        )

    fun role(
        projectId: UUID,
        key: String,
        clearanceRank: Int = 0,
        actions: Set<String> = setOf("view"),
    ): UUID {
        val id =
            insert(
                "INSERT INTO project_role (id, project_id, key, clearance_rank) VALUES (:id, :projectId, :key, :clearanceRank)",
                "projectId" to projectId,
                "key" to key,
                "clearanceRank" to clearanceRank,
            )
        actions.forEach { action ->
            jdbc
                .sql("INSERT INTO role_permission (role_id, action) VALUES (:roleId, :action)")
                .param("roleId", id)
                .param("action", action)
                .update()
        }
        return id
    }

    fun roleMember(
        roleId: UUID,
        groupId: UUID,
    ) {
        jdbc
            .sql("INSERT INTO role_member (role_id, group_id) VALUES (:roleId, :groupId)")
            .param("roleId", roleId)
            .param("groupId", groupId)
            .update()
    }

    fun type(
        key: String,
        capabilities: Set<String> = emptySet(),
    ): UUID =
        insert(
            "INSERT INTO work_item_type (id, key, capabilities) VALUES (:id, :key, string_to_array(:capabilities, ','))",
            "key" to key,
            "capabilities" to capabilities.joinToString(","),
        )

    /** Legt nur die Zeile in work_item an. number aus work_item_number_seq, path aus dem Pfad des Elternteils plus number. */
    fun workItem(
        projectId: UUID,
        typeId: UUID,
        securityLevelId: UUID,
        parentId: UUID? = null,
        title: String = "item",
    ): UUID {
        val number =
            jdbc
                .sql(
                    """
                    INSERT INTO work_item_number_seq (project_id, next_number) VALUES (:projectId, 2)
                    ON CONFLICT (project_id) DO UPDATE SET next_number = work_item_number_seq.next_number + 1
                    RETURNING next_number - 1
                    """.trimIndent(),
                ).param("projectId", projectId)
                .query(Long::class.java)
                .single()
        val parentPath =
            parentId?.let {
                jdbc
                    .sql("SELECT path::text FROM work_item WHERE id = :id")
                    .param("id", it)
                    .query(String::class.java)
                    .single()
            }
        val path = if (parentPath == null) "$number" else "$parentPath.$number"
        return insert(
            """
            INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id, parent_id)
            VALUES (:id, :projectId, :number, :typeId, :title, CAST(:path AS ltree), :securityLevelId, :parentId)
            """.trimIndent(),
            "projectId" to projectId,
            "number" to number,
            "typeId" to typeId,
            "title" to title,
            "path" to path,
            "securityLevelId" to securityLevelId,
            "parentId" to parentId,
        )
    }

    /** Legt Definition und Version 1 an, falls sie fehlen, und dazu den Status; liefert (statusId, definitionVersionId). */
    fun workflowStatus(
        definitionKey: String = "default",
        statusKey: String = "open",
        category: String = "open",
        isEnd: Boolean = false,
    ): Pair<UUID, UUID> {
        jdbc
            .sql("INSERT INTO workflow_definition (id, key) VALUES (:id, :key) ON CONFLICT (key) DO NOTHING")
            .param("id", UuidV7.generate())
            .param("key", definitionKey)
            .update()
        val definitionId =
            jdbc
                .sql("SELECT id FROM workflow_definition WHERE key = :key")
                .param("key", definitionKey)
                .query(UUID::class.java)
                .single()
        jdbc
            .sql(
                """
                INSERT INTO workflow_definition_version (id, definition_id, version, bpmn_xml, needs_engine)
                VALUES (:id, :definitionId, 1, '', false) ON CONFLICT (definition_id, version) DO NOTHING
                """.trimIndent(),
            ).param("id", UuidV7.generate())
            .param("definitionId", definitionId)
            .update()
        val versionId =
            jdbc
                .sql("SELECT id FROM workflow_definition_version WHERE definition_id = :definitionId AND version = 1")
                .param("definitionId", definitionId)
                .query(UUID::class.java)
                .single()
        val statusId =
            insert(
                "INSERT INTO workflow_status (id, definition_id, key, category, is_end) " +
                    "VALUES (:id, :definitionId, :key, :category, :isEnd)",
                "definitionId" to definitionId,
                "key" to statusKey,
                "category" to category,
                "isEnd" to isEnd,
            )
        return statusId to versionId
    }

    /**
     * Workflow-Zeile mit dem Projekt des Tickets, direkt per SQL am `StatusProjector` vorbei: pflegt `status_key` in
     * `work_item_agile` nicht (ADR 0008). Deshalb vor [agileRow] aufrufen, die den Schlüssel aus dieser Zeile übernimmt.
     */
    fun workflowRow(
        workItemId: UUID,
        statusId: UUID,
        definitionVersionId: UUID,
    ) {
        jdbc
            .sql(
                "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                    "SELECT id, project_id, :statusId, :definitionVersionId FROM work_item WHERE id = :workItemId",
            ).param("workItemId", workItemId)
            .param("statusId", statusId)
            .param("definitionVersionId", definitionVersionId)
            .update()
    }

    fun scheduleRow(workItemId: UUID) {
        jdbc.sql("INSERT INTO work_item_schedule (work_item_id) VALUES (:workItemId)").param("workItemId", workItemId).update()
    }

    /** Agile-Zeile mit dem Projekt des Tickets; status_key aus der Workflow-Zeile, falls vorhanden, sonst NULL (ADR 0008). */
    fun agileRow(
        workItemId: UUID,
        rank: String,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO work_item_agile (work_item_id, project_id, status_key, rank)
                SELECT w.id, w.project_id, ws.key, :rank
                  FROM work_item w
                  LEFT JOIN work_item_workflow wiw ON wiw.work_item_id = w.id
                  LEFT JOIN workflow_status ws ON ws.id = wiw.status_id
                 WHERE w.id = :workItemId
                """.trimIndent(),
            ).param("workItemId", workItemId)
            .param("rank", rank)
            .update()
    }

    private fun insert(
        sql: String,
        vararg params: Pair<String, Any?>,
    ): UUID {
        val id = UuidV7.generate()
        params.fold(jdbc.sql(sql).param("id", id)) { spec, (name, value) -> spec.param(name, value) }.update()
        return id
    }
}
