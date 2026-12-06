package org.protrack.testsupport

import org.protrack.common.UuidV7
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.UUID

/** Legt Testzeilen direkt per SQL an; jede ID ist eine UUIDv7, `display_name` und `name` sind gleich dem Schlüssel. */
class TestData(
    private val jdbc: JdbcClient,
) {
    fun user(login: String): UUID = insert("INSERT INTO app_user (id, login, display_name) VALUES (:id, :login, :login)", "login" to login)

    fun group(key: String): UUID = insert("INSERT INTO user_group (id, key) VALUES (:id, :key)", "key" to key)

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

    private fun insert(
        sql: String,
        vararg params: Pair<String, Any?>,
    ): UUID {
        val id = UuidV7.generate()
        params.fold(jdbc.sql(sql).param("id", id)) { spec, (name, value) -> spec.param(name, value) }.update()
        return id
    }
}
