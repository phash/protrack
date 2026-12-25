package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.flywaydb.core.api.FlywayException
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.FreshDatabase
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState
import java.util.UUID

class WorkItemTypeSchemaIT : PostgresTestBase() {
    private data class Seeded(
        val id: String,
        val name: String,
        val capabilities: Set<String>,
        val parents: Set<String>,
        val mayBeRoot: Boolean,
    )

    @Test
    fun `eight fixed types are seeded with capabilities, parents and root rule`() {
        fun id(number: Int) = "00000000-0000-7000-8000-000000000$number"
        val expected =
            mapOf(
                "epic" to Seeded(id(301), "Epic", setOf("container", "estimable"), setOf("phase"), true),
                "story" to Seeded(id(302), "Story", setOf("estimable", "sprintable"), setOf("epic", "phase", "work_package"), true),
                "task" to Seeded(id(303), "Task", setOf("estimable", "sprintable"), setOf("epic", "story", "phase", "work_package"), true),
                "bug" to Seeded(id(304), "Bug", setOf("estimable", "sprintable"), setOf("epic", "story", "phase", "work_package"), true),
                "subtask" to Seeded(id(305), "Subtask", setOf("subitem", "estimable", "sprintable"), setOf("story", "task", "bug"), false),
                "phase" to Seeded(id(306), "Phase", setOf("container", "schedulable"), setOf("phase"), true),
                "work_package" to
                    Seeded(id(307), "Arbeitspaket", setOf("container", "schedulable", "estimable"), setOf("phase", "work_package"), true),
                "milestone" to Seeded(id(308), "Meilenstein", setOf("milestone", "schedulable"), setOf("phase", "work_package"), true),
            )
        FreshDatabase.use(jdbc, postgres) { db ->
            db.migrate()
            val seeded =
                db.jdbc
                    .sql(
                        """
                        SELECT t.id, t.key, t.name, t.may_be_root, array_to_string(t.capabilities, ',') AS capabilities,
                               (SELECT string_agg(p.key, ',') FROM work_item_type_parent tp
                                  JOIN work_item_type p ON p.id = tp.parent_type_id WHERE tp.type_id = t.id) AS parents
                          FROM work_item_type t WHERE t.is_fixed AND t.project_id IS NULL
                        """.trimIndent(),
                    ).query { rs, _ ->
                        rs.getString("key") to
                            Seeded(
                                rs.getString("id"),
                                rs.getString("name"),
                                rs.getString("capabilities").split(',').toSet(),
                                rs.getString("parents").split(',').toSet(),
                                rs.getBoolean("may_be_root"),
                            )
                    }.list()
                    .toMap()
            assertThat(seeded).containsExactlyInAnyOrderEntriesOf(expected)
            assertThat(
                db.jdbc
                    .sql("SELECT icon FROM work_item_type ORDER BY key")
                    .query(String::class.java)
                    .list(),
            ).containsExactlyElementsOf(expected.keys.sorted())
        }
    }

    @Test
    fun `migration stops when types are already present`() {
        FreshDatabase.use(jdbc, postgres) { db ->
            db.migrate("0023")
            db.jdbc
                .sql("INSERT INTO work_item_type (id, key, capabilities) VALUES (:id, 'old', '{}')")
                .param("id", UuidV7.generate())
                .update()
            assertThatThrownBy { db.migrate() }
                .isInstanceOf(FlywayException::class.java)
                .hasMessageContaining("V0024: work item data present")
            assertThat(
                db.jdbc
                    .sql("SELECT key FROM work_item_type")
                    .query(String::class.java)
                    .list(),
            ).containsExactly("old")
        }
    }

    @Test
    fun `key is unique among global types and within a project`() {
        val a = data.projectWithLevels("AA").id
        val b = data.projectWithLevels("BB").id
        data.type("risk", projectId = a)
        data.type("risk", projectId = b)
        data.type("audit")

        assertSqlState("23505") { data.type("risk", projectId = a) }
        assertSqlState("23505") { data.type("audit") }
    }

    @Test
    fun `a subitem type may not be root`() {
        data.type("sub", setOf("subitem"))
        assertSqlState("23514") { data.type("sub_root", setOf("subitem"), mayBeRoot = true) }
    }

    @Test
    fun `milestone and container exclude each other`() {
        assertSqlState("23514") { data.type("both", setOf("milestone", "container")) }
    }

    @Test
    fun `only a global type may be fixed`() {
        val global = data.type("global")
        val ofProject = data.type("own", projectId = data.projectWithLevels("PT").id)

        fix(global)
        assertSqlState("23514") { fix(ofProject) }
    }

    @Test
    fun `deleting a type removes its own parent rows but is refused while it is a parent`() {
        val parent = data.type("parent")
        val child = data.type("child", parents = setOf(parent))

        assertSqlState("23001") { delete(parent) }
        delete(child)
        delete(parent)

        assertThat(jdbc.sql("SELECT count(*) FROM work_item_type_parent").query(Long::class.java).single()).isZero()
    }

    @Test
    fun `a project with own types cannot be deleted`() {
        val project = data.projectWithLevels("PT").id
        data.type("own", projectId = project)
        jdbc.sql("DELETE FROM security_level WHERE project_id = :id").param("id", project).update()

        assertSqlState("23001") { jdbc.sql("DELETE FROM project WHERE id = :id").param("id", project).update() }
    }

    private fun fix(id: UUID) = jdbc.sql("UPDATE work_item_type SET is_fixed = true WHERE id = :id").param("id", id).update()

    private fun delete(id: UUID) = jdbc.sql("DELETE FROM work_item_type WHERE id = :id").param("id", id).update()
}
