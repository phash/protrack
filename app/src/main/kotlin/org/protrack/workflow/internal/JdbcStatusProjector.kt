package org.protrack.workflow.internal

import org.protrack.common.RevisionConflictException
import org.protrack.workflow.StatusDef
import org.protrack.workflow.StatusProjected
import org.protrack.workflow.StatusProjector
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.util.UUID

/**
 * Einzige Schreibstelle für `work_item_workflow` (StatusWriteSiteTest); schreibt nie in eine andere Teiltabelle.
 * Beim Anlegen liest er `project_id` des Tickets über `v_workitem_item_v1` (ADR 0008).
 * Nach jedem erfolgreichen Anlegen oder Ändern veröffentlicht er synchron [StatusProjected] (ADR 0008).
 */
@Component
class JdbcStatusProjector(
    private val jdbc: JdbcClient,
    private val events: ApplicationEventPublisher,
) : StatusProjector {
    override fun project(
        workItemId: UUID,
        status: StatusDef,
        definitionVersionId: UUID,
        processInstanceId: String?,
        expectedRevision: Long?,
    ): Long {
        check(TransactionSynchronizationManager.isActualTransactionActive()) {
            "StatusProjector.project requires an active transaction"
        }
        require(statusBelongsToVersion(status, definitionVersionId)) {
            "Status ${status.id} (${status.key.value}) does not belong to the definition of version $definitionVersionId"
        }
        val revision =
            if (expectedRevision == null) {
                create(workItemId, status.id, definitionVersionId, processInstanceId)
            } else {
                update(workItemId, status, definitionVersionId, processInstanceId, expectedRevision)
            }
        events.publishEvent(StatusProjected(workItemId, status.key))
        return revision
    }

    /** Id und Schlüssel müssen zum selben Status der Definition gehören; sonst trüge die Kopie in `agile` einen fremden Schlüssel. */
    private fun statusBelongsToVersion(
        status: StatusDef,
        definitionVersionId: UUID,
    ): Boolean =
        jdbc
            .sql(
                """
                SELECT count(*) FROM workflow_status s
                JOIN workflow_definition_version v ON v.definition_id = s.definition_id
                WHERE s.id = :statusId AND s.key = :key AND v.id = :versionId
                """.trimIndent(),
            ).param("statusId", status.id)
            .param("key", status.key.value)
            .param("versionId", definitionVersionId)
            .query(Long::class.java)
            .single() == 1L

    private fun create(
        workItemId: UUID,
        statusId: UUID,
        definitionVersionId: UUID,
        processInstanceId: String?,
    ): Long {
        require(workItemExists(workItemId)) { "Work item $workItemId does not exist" }
        val inserted =
            jdbc
                .sql(
                    """
                    INSERT INTO work_item_workflow
                        (work_item_id, project_id, status_id, definition_version_id, process_instance_id, revision)
                    SELECT :workItemId, w.project_id, :statusId, :versionId, :processInstanceId, 1
                      FROM v_workitem_item_v1 w
                     WHERE w.id = :workItemId
                    ON CONFLICT (work_item_id) DO NOTHING
                    """.trimIndent(),
                ).param("workItemId", workItemId)
                .param("statusId", statusId)
                .param("versionId", definitionVersionId)
                .param("processInstanceId", processInstanceId)
                .update()
        if (inserted == 0) throw RevisionConflictException(RESOURCE, workItemId, 0)
        return 1
    }

    private fun workItemExists(workItemId: UUID): Boolean =
        jdbc
            .sql("SELECT count(*) FROM v_workitem_item_v1 WHERE id = :workItemId")
            .param("workItemId", workItemId)
            .query(Long::class.java)
            .single() == 1L

    /** Rechts vom Gleichheitszeichen steht überall die alte Zeile; `status_id` ist dort also der bisherige Status. */
    private fun update(
        workItemId: UUID,
        status: StatusDef,
        definitionVersionId: UUID,
        processInstanceId: String?,
        expectedRevision: Long,
    ): Long =
        jdbc
            .sql(
                """
                UPDATE work_item_workflow
                SET status_id = :statusId, definition_version_id = :versionId,
                    process_instance_id = :processInstanceId, revision = revision + 1,
                    last_open_status_id =
                        CASE WHEN NOT :isEnd THEN NULL
                             WHEN (SELECT s.is_end FROM workflow_status s WHERE s.id = work_item_workflow.status_id)
                             THEN last_open_status_id
                             ELSE status_id END
                WHERE work_item_id = :workItemId AND revision = :expected
                RETURNING revision
                """.trimIndent(),
            ).param("statusId", status.id)
            .param("isEnd", status.isEnd)
            .param("versionId", definitionVersionId)
            .param("processInstanceId", processInstanceId)
            .param("workItemId", workItemId)
            .param("expected", expectedRevision)
            .query(Long::class.java)
            .optional()
            .orElseThrow { RevisionConflictException(RESOURCE, workItemId, expectedRevision) }

    private companion object {
        const val RESOURCE = "work_item_workflow"
    }
}
