package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState
import java.util.UUID

class ProjectSchemaIT : PostgresTestBase() {
    private fun insertLevel(
        schemeId: UUID,
        key: String,
        rank: Int,
    ) = jdbc
        .sql("INSERT INTO security_scheme_level (id, scheme_id, key, name, rank) VALUES (:id, :s, :key, :key, :rank)")
        .param("id", UuidV7.generate())
        .param("s", schemeId)
        .param("key", key)
        .param("rank", rank)
        .update()

    private fun grant(
        schemeId: UUID,
        roleId: UUID,
        action: String,
    ) = jdbc
        .sql("INSERT INTO permission_scheme_grant (scheme_id, role_id, action) VALUES (:s, :r, :action)")
        .param("s", schemeId)
        .param("r", roleId)
        .param("action", action)
        .update()

    @Test
    fun `project key is unique and time zone is mandatory`() {
        val ps = data.permissionScheme("ps", emptyMap())
        val ss = data.securityScheme("ss", listOf("public"))
        data.project("PT", ps, ss.id)
        assertSqlState("23505") { data.project("PT", ps, ss.id) }
        assertSqlState("23502") {
            jdbc
                .sql(
                    "INSERT INTO project (id, key, name, permission_scheme_id, security_scheme_id, default_level_id) " +
                        "VALUES (:id, 'X', 'x', :ps, :ss, :level)",
                ).param("id", UuidV7.generate())
                .param("ps", ps)
                .param("ss", ss.id)
                .param("level", ss.levelIds[0])
                .update()
        }
    }

    @Test
    fun `security level key and rank are unique per scheme and rank is not negative`() {
        val a = data.securityScheme("a", listOf("public")).id
        data.securityScheme("b", listOf("public"))
        assertSqlState("23505") { insertLevel(a, "public", 1) }
        assertSqlState("23505") { insertLevel(a, "other", 0) }
        assertSqlState("23514") { insertLevel(a, "negative", -1) }
    }

    @Test
    fun `a project has one level row per scheme level`() {
        val p = data.projectWithLevels("PT")
        val schemeLevel =
            jdbc
                .sql("SELECT scheme_level_id FROM security_level WHERE id = :id")
                .param("id", p.securityLevelIds[0])
                .query(UUID::class.java)
                .single()
        assertSqlState("23505") {
            jdbc
                .sql(
                    "INSERT INTO security_level (id, project_id, scheme_id, scheme_level_id) " +
                        "SELECT :id, :p, scheme_id, id FROM security_scheme_level WHERE id = :l",
                ).param("id", UuidV7.generate())
                .param("p", p.id)
                .param("l", schemeLevel)
                .update()
        }
    }

    @Test
    fun `role and scheme keys are unique`() {
        data.role("viewer")
        assertSqlState("23505") { data.role("viewer") }
        data.permissionScheme("standard_ps", emptyMap())
        assertSqlState("23505") { data.permissionScheme("standard_ps", emptyMap()) }
        data.securityScheme("standard_ss", listOf("public"))
        assertSqlState("23505") { data.securityScheme("standard_ss", listOf("public")) }
    }

    @Test
    fun `agent limit default is off and accepts only the three modes`() {
        val ps = data.permissionScheme("ps", emptyMap())
        val default =
            jdbc
                .sql("SELECT agent_limit_default FROM permission_scheme WHERE id = :id")
                .param("id", ps)
                .query(String::class.java)
                .single()
        assertThat(default).isEqualTo("off")
        assertSqlState("23514") {
            jdbc.sql("UPDATE permission_scheme SET agent_limit_default = 'all' WHERE id = :id").param("id", ps).update()
        }
    }

    @Test
    fun `all 13 actions of the concept are accepted and nothing else`() {
        val ps = data.permissionScheme("ps", mapOf(data.role("admin") to PermissionAction.entries.toSet()))
        assertThat(jdbc.sql("SELECT count(*) FROM permission_scheme_grant").query(Long::class.java).single()).isEqualTo(13L)
        val other = data.role("other")
        assertSqlState("23514") { grant(ps, other, "delete") }
        assertSqlState("23514") { grant(ps, other, "VIEW") }
    }

    @Test
    fun `a group that is member of a project role cannot be deleted`() {
        val p = data.projectWithLevels("PT")
        val g = data.group("dev")
        data.member(p.id, data.role("viewer"), g)
        // PostgreSQL meldet die Verletzung von ON DELETE RESTRICT mit 23001 (restrict_violation), nicht mit 23503.
        assertSqlState("23001") { jdbc.sql("DELETE FROM user_group WHERE id = :id").param("id", g).update() }
    }

    @Test
    fun `a role in use and a scheme in use cannot be deleted`() {
        val role = data.role("viewer")
        val ps = data.permissionScheme("ps", mapOf(role to setOf(PermissionAction.VIEW)))
        val ss = data.securityScheme("ss", listOf("public"))
        data.project("PT", ps, ss.id)
        assertSqlState("23001") { jdbc.sql("DELETE FROM role WHERE id = :id").param("id", role).update() }
        assertSqlState("23001") { jdbc.sql("DELETE FROM permission_scheme WHERE id = :id").param("id", ps).update() }
        assertSqlState("23001") { jdbc.sql("DELETE FROM security_scheme WHERE id = :id").param("id", ss.id).update() }
    }

    @Test
    fun `a project with levels cannot be deleted`() {
        val p = data.projectWithLevels("PT")
        // PostgreSQL meldet die Verletzung von ON DELETE RESTRICT mit 23001 (restrict_violation), nicht mit 23503.
        assertSqlState("23001") { jdbc.sql("DELETE FROM project WHERE id = :id").param("id", p.id).update() }
    }
}
