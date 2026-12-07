package org.protrack.workflow.internal

import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowState
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.util.UUID

/** Liest den Ablaufzustand; StatusDef stammt aus dem registrierten Modell der gespeicherten Version. */
@Component
class WorkflowStateStore(
    private val jdbc: JdbcClient,
    private val registry: WorkflowModelRegistry,
) {
    /**
     * forUpdate = true: SELECT … FOR UPDATE, nur auf der Zeile in work_item_workflow.
     *
     * Reads no join: with a join, PostgreSQL rechecks the join against the concurrently updated row after waiting for
     * the lock (EvalPlanQual) and drops the row because its new status_id no longer matches the old status row.
     */
    fun read(
        workItemId: UUID,
        forUpdate: Boolean,
    ): WorkflowState? {
        val sql =
            """
            SELECT definition_version_id, process_instance_id, revision, status_id
            FROM work_item_workflow
            WHERE work_item_id = :workItemId
            """.trimIndent() + if (forUpdate) " FOR UPDATE" else ""
        return jdbc
            .sql(sql)
            .param("workItemId", workItemId)
            .query { rs, _ ->
                val versionId = rs.getObject("definition_version_id", UUID::class.java)
                val statusId = rs.getObject("status_id", UUID::class.java)
                val status =
                    registry.byVersion(versionId).statuses.firstOrNull { it.id == statusId }
                        ?: error("Status $statusId is not part of workflow model version $versionId")
                WorkflowState(workItemId, status, versionId, rs.getString("process_instance_id"), rs.getLong("revision"))
            }.optional()
            .orElse(null)
    }
}
