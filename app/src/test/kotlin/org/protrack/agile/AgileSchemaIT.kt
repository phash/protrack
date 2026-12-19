package org.protrack.agile

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState
import java.util.UUID

class AgileSchemaIT : PostgresTestBase() {
    private lateinit var p: UUID
    private lateinit var a: UUID
    private lateinit var b: UUID

    @BeforeEach
    fun twoWorkItems() {
        val project = data.projectWithLevels("PT")
        p = project.id
        val t = data.type("task")
        val s = project.securityLevelIds[0]
        a = data.workItem(p, t, s)
        b = data.workItem(p, t, s)
    }

    @Test
    fun `rank sorts bytewise`() {
        data.agileRow(a, "a")
        data.agileRow(b, "B")
        assertThat(jdbc.sql("SELECT rank FROM work_item_agile ORDER BY rank").query(String::class.java).list()).containsExactly("B", "a")
    }

    @Test
    fun `rank is mandatory and sprint and release are free in stage 0`() {
        assertSqlState("23502") {
            jdbc
                .sql("INSERT INTO work_item_agile (work_item_id, project_id) VALUES (:a, :p)")
                .param("a", a)
                .param("p", p)
                .update()
        }
        val inserted =
            jdbc
                .sql(
                    "INSERT INTO work_item_agile (work_item_id, project_id, rank, sprint_id, release_id) " +
                        "VALUES (:a, :p, 'm', :sprint, :release)",
                ).param("a", a)
                .param("p", p)
                .param("sprint", UuidV7.generate())
                .param("release", UuidV7.generate())
                .update()
        assertThat(inserted).isEqualTo(1)
    }

    @Test
    fun `an agile row needs the project of its work item`() {
        val other = data.projectWithLevels("OT").id
        assertSqlState("23503") {
            jdbc
                .sql("INSERT INTO work_item_agile (work_item_id, project_id, rank) VALUES (:a, :other, 'm')")
                .param("a", a)
                .param("other", other)
                .update()
        }
        assertSqlState("23502") { jdbc.sql("INSERT INTO work_item_agile (work_item_id, rank) VALUES (:a, 'm')").param("a", a).update() }
    }

    @Test
    fun `agile, workflow and work item tables plan no parallel workers`() {
        val options =
            jdbc
                .sql(
                    """
                    SELECT relname, coalesce(array_to_string(reloptions, ','), '') AS options FROM pg_class
                    WHERE relkind = 'r' AND relname IN ('work_item_agile', 'work_item_workflow', 'work_item')
                    """.trimIndent(),
                ).query { rs, _ -> rs.getString("relname") to rs.getString("options") }
                .list()
                .toMap()
        assertThat(options.keys).containsExactlyInAnyOrder("work_item_agile", "work_item_workflow", "work_item")
        assertThat(options).allSatisfy { table, value -> assertThat(value.split(',')).`as`(table).contains("parallel_workers=0") }
    }
}
