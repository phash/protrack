package org.protrack.planning

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState
import java.util.UUID

class PlanningSchemaIT : PostgresTestBase() {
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

    private fun dep(
        pred: UUID,
        succ: UUID,
        type: String = "FS",
    ) = jdbc
        .sql("INSERT INTO dependency (id, project_id, predecessor_id, successor_id, type) VALUES (:id, :p, :pred, :succ, :type)")
        .param("id", UuidV7.generate())
        .param("p", p)
        .param("pred", pred)
        .param("succ", succ)
        .param("type", type)
        .update()

    private fun set(
        column: String,
        value: Any,
    ) = jdbc
        .sql("UPDATE work_item_schedule SET $column = :v WHERE work_item_id = :a")
        .param("v", value)
        .param("a", a)
        .update()

    @Test
    fun `schedule row has the defaults of the concept`() {
        data.scheduleRow(a)

        val row =
            jdbc
                .sql(
                    "SELECT schedule_mode, task_type, effort_driven, constraint_type, dates_derived, revision " +
                        "FROM work_item_schedule WHERE work_item_id = :a",
                ).param("a", a)
                .query()
                .singleRow()
        assertThat(row)
            .containsEntry("schedule_mode", "auto")
            .containsEntry("task_type", "fixed_duration")
            .containsEntry("effort_driven", false)
            .containsEntry("constraint_type", "asap")
            .containsEntry("dates_derived", false)
            .containsEntry("revision", 1L)
    }

    @Test
    fun `mode constraint type and percent are checked`() {
        data.scheduleRow(a)
        assertSqlState("23514") { set("schedule_mode", "maybe") }
        assertSqlState("23514") { set("constraint_type", "alap") }
        assertSqlState("23514") { set("percent_done", 101) }
        assertSqlState("23514") { set("duration_min", -1) }
        assertThat(set("percent_done", 100)).isEqualTo(1)
    }

    @Test
    fun `dependency is unique per pair has a known type and no self reference`() {
        data.scheduleRow(a)
        data.scheduleRow(b)
        dep(a, b)
        assertSqlState("23505") { dep(a, b, "SS") }
        assertSqlState("23514") { dep(b, a, "XX") }
        assertSqlState("23514") { dep(a, a) }
        assertThat(dep(b, a)).isEqualTo(1) // anderes Paar; Zyklen prüft der Rechenkern
    }

    @Test
    fun `dependency needs schedule rows and lag defaults to 0`() {
        data.scheduleRow(a)
        assertSqlState("23503") { dep(a, b) }
        data.scheduleRow(b)
        dep(a, b)
        assertThat(jdbc.sql("SELECT lag_min FROM dependency").query(Long::class.java).single()).isZero()
    }
}
