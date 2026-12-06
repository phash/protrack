package org.protrack.workflow.internal

import org.protrack.workflow.StatusKey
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
    /** forUpdate = true: SELECT … FOR UPDATE, nur auf der Zeile in work_item_workflow. */
    fun read(
        workItemId: UUID,
        forUpdate: Boolean,
    ): WorkflowState? {
        val sql =
            """
            SELECT w.definition_version_id, w.process_instance_id, w.revision, s.key AS status_key
            FROM work_item_workflow w
            JOIN workflow_status s ON s.id = w.status_id
            WHERE w.work_item_id = :workItemId
            """.trimIndent() + if (forUpdate) " FOR UPDATE OF w" else ""
        return jdbc
            .sql(sql)
            .param("workItemId", workItemId)
            .query { rs, _ ->
                val versionId = rs.getObject("definition_version_id", UUID::class.java)
                val statusKey = StatusKey(rs.getString("status_key"))
                val status =
                    registry.byVersion(versionId).status(statusKey)
                        ?: error("Status ${statusKey.value} is not part of workflow model version $versionId")
                WorkflowState(workItemId, status, versionId, rs.getString("process_instance_id"), rs.getLong("revision"))
            }.optional()
            .orElse(null)
    }
}
