package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState
import java.util.UUID

class WorkItemSchemaIT : PostgresTestBase() {
    private lateinit var p: UUID
    private lateinit var t: UUID
    private lateinit var s: UUID

    @BeforeEach
    fun projectTypeAndLevel() {
        val project = data.projectWithLevels("PT")
        p = project.id
        t = data.type("task")
        s = project.securityLevelIds[0]
    }

    @Test
    fun `revision starts at 1 and custom defaults to an empty object`() {
        val id = data.workItem(p, t, s)

        val row =
            jdbc
                .sql("SELECT revision, custom::text AS custom, number, path::text AS path FROM work_item WHERE id = :id")
                .param("id", id)
                .query()
                .singleRow()
        assertThat(row)
            .containsEntry("revision", 1L)
            .containsEntry("custom", "{}")
            .containsEntry("number", 1L)
            .containsEntry("path", "1")
    }

    @Test
    fun `number is unique per project`() {
        data.workItem(p, t, s)
        assertSqlState("23505") {
            jdbc
                .sql(
                    "INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id) " +
                        "VALUES (:id, :p, 1, :t, 'x', '1', :s)",
                ).param("id", UuidV7.generate())
                .param("p", p)
                .param("t", t)
                .param("s", s)
                .update()
        }
    }

    @Test
    fun `parent must be in the same project`() {
        val q = data.projectWithLevels("QQ")
        val foreignParent = data.workItem(q.id, t, q.securityLevelIds[0])
        assertSqlState("23503") { data.workItem(p, t, s, parentId = foreignParent) }
    }

    @Test
    fun `path holds the numbers of the ancestors and answers subtree queries`() {
        val root = data.workItem(p, t, s)
        val child = data.workItem(p, t, s, parentId = root)
        data.workItem(p, t, s, parentId = child)
        data.workItem(p, t, s)

        val paths = jdbc.sql("SELECT path::text FROM work_item WHERE path <@ '1' ORDER BY number").query(String::class.java).list()
        assertThat(paths).containsExactly("1", "1.2", "1.2.3")
    }

    @Test
    fun `capabilities accept only the six values of the concept`() {
        data.type("all", setOf("schedulable", "milestone", "container", "estimable", "sprintable", "subitem"))
        assertSqlState("23514") { data.type("bad", setOf("flying")) }
    }

    @Test
    fun `level and type referenced by a work item cannot be deleted`() {
        data.workItem(p, t, s)
        // Fremdschlüssel über die Modulgrenze mit ON DELETE RESTRICT: PostgreSQL meldet 23001 (restrict_violation).
        assertSqlState("23001") { jdbc.sql("DELETE FROM security_level WHERE id = :id").param("id", s).update() }
        // Fremdschlüssel im Modul ohne Löschregel (NO ACTION): 23503.
        assertSqlState("23503") { jdbc.sql("DELETE FROM work_item_type WHERE id = :id").param("id", t).update() }
    }
}
