package org.protrack.workflow

import org.protrack.testsupport.TestData
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.UUID

/** Arbeitspakete für die Workflow-Tests; Projekt, Sichtbarkeitsstufe (Rang 0) und Typ entstehen beim ersten Aufruf. */
class WorkflowFixtures(
    private val jdbc: JdbcClient,
) {
    private val data = TestData(jdbc)
    private var base: Triple<UUID, UUID, UUID>? = null

    fun newWorkItem(): UUID {
        val (projectId, levelId, typeId) =
            base ?: run {
                val suffix = UUID.randomUUID().toString().take(8)
                val p = data.project("WF-$suffix")
                Triple(p, data.securityLevel(p, "public", 0), data.type("wf_task_$suffix")).also { base = it }
            }
        return data.workItem(projectId, typeId, levelId)
    }

    fun newScheduleRow(workItemId: UUID) {
        jdbc.sql("INSERT INTO work_item_schedule (work_item_id) VALUES (:workItemId)").param("workItemId", workItemId).update()
    }
}
