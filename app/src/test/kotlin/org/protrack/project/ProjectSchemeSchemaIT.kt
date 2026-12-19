package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.transaction.support.TransactionOperations
import java.util.UUID

class ProjectSchemeSchemaIT : PostgresTestBase() {
    @Autowired private lateinit var tx: TransactionOperations

    /**
     * Startdaten aus V0023 auf einer frisch migrierten eigenen Datenbank im selben Container, weil `cleanDatabase()` vor jedem
     * Test alle Tabellen leert (Entscheidung zu Task 1, S1-1b).
     */
    private fun <T> onFreshDatabase(block: (JdbcClient) -> T): T {
        val name = "seed_check_" + UuidV7.generate().toString().takeLast(12)
        jdbc.sql("CREATE DATABASE $name").update()
        try {
            val url = "jdbc:postgresql://${postgres.host}:${postgres.getMappedPort(5432)}/$name"
            Flyway
                .configure()
                .dataSource(url, postgres.username, postgres.password)
                .locations("classpath:db/migration")
                .load()
                .migrate()
            return block(JdbcClient.create(DriverManagerDataSource(url, postgres.username, postgres.password)))
        } finally {
            jdbc.sql("DROP DATABASE $name WITH (FORCE)").update()
        }
    }

    @Test
    fun `standard schemes and roles are seeded`() {
        onFreshDatabase { db ->
            assertThat(db.sql("SELECT key FROM role").query(String::class.java).list())
                .containsExactlyInAnyOrder("lead", "developer", "guest")

            fun actionsOf(role: String) =
                db
                    .sql(
                        """
                        SELECT g.action FROM permission_scheme_grant g
                          JOIN permission_scheme s ON s.id = g.scheme_id
                          JOIN role r ON r.id = g.role_id
                         WHERE s.key = 'standard' AND r.key = :role
                        """.trimIndent(),
                    ).param("role", role)
                    .query(String::class.java)
                    .list()
            assertThat(actionsOf("lead")).hasSize(13).containsExactlyInAnyOrderElementsOf(PermissionAction.entries.map { it.key })
            assertThat(actionsOf("developer")).containsExactlyInAnyOrder("view", "create", "edit", "transition", "plan")
            assertThat(actionsOf("guest")).containsExactly("view")
            assertThat(
                db.sql("SELECT agent_limit_default FROM permission_scheme WHERE key = 'standard'").query(String::class.java).single(),
            ).isEqualTo("off")

            val levels =
                db
                    .sql(
                        "SELECT l.key, l.rank FROM security_scheme_level l JOIN security_scheme s ON s.id = l.scheme_id " +
                            "WHERE s.key = 'standard'",
                    ).query { rs, _ -> rs.getString("key") to rs.getInt("rank") }
                    .list()
            assertThat(levels).containsExactly("project" to 0)
            val cleared =
                db
                    .sql(
                        """
                        SELECT r.key FROM security_scheme_clearance c
                          JOIN security_scheme s ON s.id = c.scheme_id
                          JOIN role r ON r.id = c.role_id
                          JOIN security_scheme_level l ON l.id = c.level_id
                         WHERE s.key = 'standard' AND l.key = 'project'
                        """.trimIndent(),
                    ).query(String::class.java)
                    .list()
            assertThat(cleared).containsExactlyInAnyOrder("lead", "developer", "guest")
        }
    }

    @Test
    fun `grant view yields clearance from security scheme`() {
        val cleared = data.role("cleared")
        val plain = data.role("plain")
        val ps = data.permissionScheme("ps", mapOf(cleared to setOf(PermissionAction.VIEW), plain to setOf(PermissionAction.VIEW)))
        val ss = data.securityScheme("ss", listOf("public", "internal", "secret"), mapOf(cleared to 2))
        val p = data.project("PT", ps, ss.id)
        val g1 = data.group("g1")
        val g2 = data.group("g2")
        data.member(p.id, cleared, g1)
        data.member(p.id, plain, g2)

        val rows =
            jdbc
                .sql("SELECT project_id, group_id, action, clearance_rank FROM v_project_role_grant_v1")
                .query { rs, _ ->
                    listOf(
                        rs.getObject("project_id", UUID::class.java),
                        rs.getObject("group_id", UUID::class.java),
                        rs.getString("action"),
                        rs.getInt("clearance_rank"),
                    )
                }.list()
        assertThat(rows).containsExactlyInAnyOrder(listOf(p.id, g1, "view", 2), listOf(p.id, g2, "view", 0))
    }

    @Test
    fun `security level view keeps its contract`() {
        val p = data.projectWithLevels("PT", listOf("public", "internal"))
        val rows =
            jdbc
                .sql("SELECT id, project_id, key, rank FROM v_project_security_level_v1")
                .query { rs, _ ->
                    listOf(
                        rs.getObject("id", UUID::class.java),
                        rs.getObject("project_id", UUID::class.java),
                        rs.getString("key"),
                        rs.getInt("rank"),
                    )
                }.list()
        assertThat(rows).containsExactlyInAnyOrder(
            listOf(p.securityLevelIds[0], p.id, "public", 0),
            listOf(p.securityLevelIds[1], p.id, "internal", 1),
        )
    }

    @Test
    fun `agent limit rejects blocked action`() {
        val p = data.projectWithLevels("PT")

        fun limit(
            mode: String,
            actions: String?,
        ) = jdbc
            .sql("INSERT INTO project_agent_limit (project_id, mode, actions) VALUES (:p, :mode, CAST(:actions AS text[]))")
            .param("p", p.id)
            .param("mode", mode)
            .param("actions", actions)
            .update()

        assertSqlState("23514") { limit("read_write", "{approve}") }
        assertSqlState("23514") { limit("read", "{view}") }
        assertSqlState("23514") { limit("everything", null) }
        // Eine leere Liste ist keine Grenze; dafür gibt es read und off.
        assertSqlState("23514") { limit("read_write", "{}") }
        // Gegenprobe: wählbare Aktionen bei read_write sind erlaubt.
        assertThat(limit("read_write", "{view,edit}")).isEqualTo(1)
    }

    @Test
    fun `rank uniqueness is deferrable`() {
        val ss = data.securityScheme("ss", listOf("public", "internal"))

        fun setRank(
            level: UUID,
            rank: Int,
        ) = jdbc
            .sql("UPDATE security_scheme_level SET rank = :rank WHERE id = :id")
            .param("rank", rank)
            .param("id", level)
            .update()

        // Ohne Aufschub prüft die Datenbank sofort nach jeder Anweisung.
        assertSqlState("23505") { tx.executeWithoutResult { setRank(ss.levelIds[0], 1) } }

        tx.executeWithoutResult {
            jdbc.sql("SET CONSTRAINTS security_scheme_level_rank_uq DEFERRED").update()
            setRank(ss.levelIds[0], 1)
            setRank(ss.levelIds[1], 0)
        }
        val ranks =
            jdbc
                .sql("SELECT key, rank FROM security_scheme_level ORDER BY rank")
                .query { rs, _ -> rs.getString("key") to rs.getInt("rank") }
                .list()
        assertThat(ranks).containsExactly("internal" to 0, "public" to 1)
    }

    @Test
    fun `project references its schemes and default level`() {
        val ps = data.permissionScheme("ps", emptyMap())
        val ss = data.securityScheme("ss", listOf("public"))
        assertSqlState("23503") {
            jdbc
                .sql(
                    "INSERT INTO project (id, key, name, time_zone, permission_scheme_id, security_scheme_id, default_level_id) " +
                        "VALUES (:id, 'PT', 'PT', 'UTC', :ps, :ss, :missing)",
                ).param("id", UuidV7.generate())
                .param("ps", ps)
                .param("ss", ss.id)
                .param("missing", UuidV7.generate())
                .update()
        }
    }

    @Test
    fun `a clearance must point to a level of its own scheme`() {
        val role = data.role("r")
        val a = data.securityScheme("a", listOf("public", "internal"))
        val b = data.securityScheme("b", listOf("public", "internal"))
        assertSqlState("23503") {
            jdbc
                .sql("INSERT INTO security_scheme_clearance (scheme_id, role_id, level_id) VALUES (:s, :r, :l)")
                .param("s", a.id)
                .param("r", role)
                .param("l", b.levelIds[1])
                .update()
        }
    }

    @Test
    fun `the default level must belong to the security scheme of the project`() {
        val ps = data.permissionScheme("ps", emptyMap())
        val a = data.securityScheme("a", listOf("public"))
        val b = data.securityScheme("b", listOf("public"))
        assertSqlState("23503") {
            jdbc
                .sql(
                    "INSERT INTO project (id, key, name, time_zone, permission_scheme_id, security_scheme_id, default_level_id) " +
                        "VALUES (:id, 'PT', 'PT', 'UTC', :ps, :ss, :level)",
                ).param("id", UuidV7.generate())
                .param("ps", ps)
                .param("ss", a.id)
                .param("level", b.levelIds[0])
                .update()
        }
    }

    @Test
    fun `a project level must come from the security scheme of the project`() {
        val p = data.projectWithLevels("PT")
        val other = data.securityScheme("other", listOf("public", "internal"))
        val projectScheme =
            jdbc
                .sql("SELECT security_scheme_id FROM project WHERE id = :id")
                .param("id", p.id)
                .query(UUID::class.java)
                .single()

        fun insertLevel(
            schemeId: UUID,
            schemeLevelId: UUID,
        ) = jdbc
            .sql("INSERT INTO security_level (id, project_id, scheme_id, scheme_level_id) VALUES (:id, :p, :s, :l)")
            .param("id", UuidV7.generate())
            .param("p", p.id)
            .param("s", schemeId)
            .param("l", schemeLevelId)
            .update()

        // Stufe aus einem fremden Schema, Schema-Spalte gleich dem Schema des Projekts.
        assertSqlState("23503") { insertLevel(projectScheme, other.levelIds[1]) }
        // Stufe und Schema-Spalte passen zueinander, aber nicht zum Schema des Projekts.
        assertSqlState("23503") { insertLevel(other.id, other.levelIds[1]) }
    }
}
