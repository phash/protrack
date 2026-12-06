package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState

class ProjectSchemaIT : PostgresTestBase() {
    private val allActions =
        setOf(
            "view",
            "create",
            "edit",
            "transition",
            "approve",
            "plan",
            "set_baseline",
            "close_version",
            "publish_release",
            "deploy_workflow",
            "start_migration",
            "approve_plugin",
            "administer",
        )

    @Test
    fun `project key is unique and time zone is mandatory`() {
        data.project("PT")
        assertSqlState("23505") { data.project("PT") }
        assertSqlState("23502") {
            jdbc.sql("INSERT INTO project (id, key, name) VALUES (:id, 'X', 'x')").param("id", UuidV7.generate()).update()
        }
    }

    @Test
    fun `security level key and rank are unique per project and rank is not negative`() {
        val p = data.project("PT")
        val q = data.project("QQ")
        data.securityLevel(p, "public", 0)
        data.securityLevel(q, "public", 0)
        assertSqlState("23505") { data.securityLevel(p, "public", 1) }
        assertSqlState("23505") { data.securityLevel(p, "other", 0) }
        assertSqlState("23514") { data.securityLevel(p, "negative", -1) }
    }

    @Test
    fun `role key is unique per project and clearance defaults to 0`() {
        val p = data.project("PT")
        val id = UuidV7.generate()
        jdbc
            .sql("INSERT INTO project_role (id, project_id, key) VALUES (:id, :p, 'viewer')")
            .param("id", id)
            .param("p", p)
            .update()

        val clearance =
            jdbc
                .sql("SELECT clearance_rank FROM project_role WHERE id = :id")
                .param("id", id)
                .query(Int::class.java)
                .single()
        assertThat(clearance).isZero()
        assertSqlState("23505") { data.role(p, "viewer") }
    }

    @Test
    fun `all 13 actions of the concept are accepted and nothing else`() {
        val p = data.project("PT")
        data.role(p, "admin", actions = allActions)
        assertThat(jdbc.sql("SELECT count(*) FROM role_permission").query(Long::class.java).single()).isEqualTo(13L)
        assertSqlState("23514") { data.role(p, "deleter", actions = setOf("delete")) }
        assertSqlState("23514") { data.role(p, "shouter", actions = setOf("VIEW")) }
    }

    @Test
    fun `a group that is member of a role cannot be deleted`() {
        val p = data.project("PT")
        val g = data.group("dev")
        data.roleMember(data.role(p, "viewer"), g)
        // PostgreSQL meldet die Verletzung von ON DELETE RESTRICT mit 23001 (restrict_violation), nicht mit 23503.
        assertSqlState("23001") { jdbc.sql("DELETE FROM user_group WHERE id = :id").param("id", g).update() }
    }

    @Test
    fun `a project with levels or roles cannot be deleted`() {
        val p = data.project("PT")
        data.securityLevel(p, "public", 0)
        // PostgreSQL meldet die Verletzung von ON DELETE RESTRICT mit 23001 (restrict_violation), nicht mit 23503.
        assertSqlState("23001") { jdbc.sql("DELETE FROM project WHERE id = :id").param("id", p).update() }
    }
}
