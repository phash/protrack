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

    private fun insert(
        sql: String,
        vararg params: Pair<String, Any?>,
    ): UUID {
        val id = UuidV7.generate()
        params.fold(jdbc.sql(sql).param("id", id)) { spec, (name, value) -> spec.param(name, value) }.update()
        return id
    }
}
