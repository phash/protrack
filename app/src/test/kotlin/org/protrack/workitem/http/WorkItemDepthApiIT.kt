package org.protrack.workitem.http

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT

/** Grenze der Baumtiefe über HTTP. Nie mehr als 60 Ebenen anlegen, siehe `WorkItemPathIndexIT`. */
class WorkItemDepthApiIT : WorkItemApiTestBase() {
    @Test
    fun `level 51 is a conflict on create and move`() {
        val s = Setup()
        val phase = data.type("phase", setOf("container"))
        jdbc.sql("INSERT INTO work_item_type_parent (type_id, parent_type_id) VALUES (:id, :id)").param("id", phase).update()
        val level = s.project.securityLevelIds[0]
        generateSequence(data.workItem(s.project.id, phase, level)) { data.workItem(s.project.id, phase, level, it) }.take(50).toList()
        val single = s.ticket(phase)

        val created = call(POST, ITEMS, s.mia, """{"typeId":"$phase","title":"T","parentNumber":50}""")
        val moved = call(PUT, "$ITEMS/$single/parent", s.mia, """{"parentNumber":50}""", ifMatch = "\"1\"")

        listOf(created, moved).forEach { assertThat(it.status to it.key).isEqualTo(409 to "workItem.tooDeep") }
        assertThat(get("$ITEMS/$single", s.mia).etag).isEqualTo("\"1\"")
        assertThat(call(PUT, "$ITEMS/$single/parent", s.mia, """{"parentNumber":49}""", ifMatch = "\"1\"").status).isEqualTo(200)
    }
}
