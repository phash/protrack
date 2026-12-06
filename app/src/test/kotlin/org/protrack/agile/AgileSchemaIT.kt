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
        p = data.project("PT")
        val t = data.type("task")
        val s = data.securityLevel(p, "public", 0)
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
        assertSqlState("23502") { jdbc.sql("INSERT INTO work_item_agile (work_item_id) VALUES (:a)").param("a", a).update() }
        val inserted =
            jdbc
                .sql("INSERT INTO work_item_agile (work_item_id, rank, sprint_id, release_id) VALUES (:a, 'm', :sprint, :release)")
                .param("a", a)
                .param("sprint", UuidV7.generate())
                .param("release", UuidV7.generate())
                .update()
        assertThat(inserted).isEqualTo(1)
    }
}
