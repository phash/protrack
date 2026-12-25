package org.protrack.architecture

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.withLockTimeout
import java.util.UUID

class RevisionPerPartIT : PostgresTestBase() {
    private val parts =
        mapOf(
            "work_item" to "id",
            "work_item_workflow" to "work_item_id",
            "work_item_schedule" to "work_item_id",
            "work_item_agile" to "work_item_id",
        )
    private val touch =
        mapOf(
            "work_item" to "title = 'changed'",
            "work_item_workflow" to "process_instance_id = 'p1'",
            "work_item_schedule" to "duration_min = 60",
            "work_item_agile" to "rank = 'z'",
        )
    private lateinit var item: UUID

    @BeforeEach fun item() {
        val p = data.projectWithLevels("PT")
        item = data.workItem(p.id, data.type("task"), p.securityLevelIds[0])
        val (status, version) = data.workflowStatus()
        data.workflowRow(item, status, version)
        data.scheduleRow(item)
        data.agileRow(item, "m")
    }

    private fun revision(table: String) =
        jdbc
            .sql("SELECT revision FROM $table WHERE ${parts.getValue(table)} = :id")
            .param("id", item)
            .query(Long::class.java)
            .single()

    private fun write(
        table: String,
        expected: Long,
    ) = jdbc
        .sql(
            "UPDATE $table SET ${touch.getValue(table)}, revision = revision + 1 " +
                "WHERE ${parts.getValue(table)} = :id AND revision = :expected",
        ).param("id", item)
        .param("expected", expected)
        .update()

    @ParameterizedTest
    @ValueSource(strings = ["work_item", "work_item_workflow", "work_item_schedule", "work_item_agile"])
    fun `write with the right revision raises only the revision of that part`(table: String) {
        assertThat(write(table, 1)).isEqualTo(1)
        parts.keys.forEach { assertThat(revision(it)).`as`(it).isEqualTo(if (it == table) 2L else 1L) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["work_item", "work_item_workflow", "work_item_schedule", "work_item_agile"])
    fun `write with a stale revision changes no row`(table: String) {
        write(table, 1)
        assertThat(write(table, 1)).isZero()
        assertThat(revision(table)).isEqualTo(2L)
    }

    @Test fun `a schedule write holds no lock that blocks a workflow write on the same work item`() {
        dataSource.connection.use { c1 ->
            c1.autoCommit = false
            c1.createStatement().use {
                it.executeUpdate("UPDATE work_item_schedule SET duration_min = 5, revision = revision + 1 WHERE work_item_id = '$item'")
            }
            dataSource.connection.use { c2 ->
                val changed =
                    c2.withLockTimeout(500) {
                        c2.createStatement().use {
                            it.executeUpdate(
                                "UPDATE work_item_workflow SET process_instance_id = 'p2', revision = revision + 1 " +
                                    "WHERE work_item_id = '$item'",
                            )
                        }
                    }
                assertThat(changed).isEqualTo(1)
            }
            c1.rollback()
        }
    }
}
