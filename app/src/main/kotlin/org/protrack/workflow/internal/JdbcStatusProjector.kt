package org.protrack.workflow.internal

import org.protrack.common.RevisionConflictException
import org.protrack.workflow.StatusDef
import org.protrack.workflow.StatusProjector
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.util.UUID

/** Einzige Schreibstelle für `work_item_workflow` (StatusWriteSiteTest); schreibt nie in eine andere Teiltabelle. */
@Component
class JdbcStatusProjector(
    private val jdbc: JdbcClient,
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
        require(statusBelongsToVersion(status.id, definitionVersionId)) {
            "Status ${status.id} (${status.key.value}) does not belong to the definition of version $definitionVersionId"
        }
        return if (expectedRevision == null) {
            create(workItemId, status.id, definitionVersionId, processInstanceId)
        } else {
            update(workItemId, status.id, definitionVersionId, processInstanceId, expectedRevision)
        }
    }

    private fun statusBelongsToVersion(
        statusId: UUID,
        definitionVersionId: UUID,
    ): Boolean =
        jdbc
            .sql(
                """
                SELECT count(*) FROM workflow_status s
                JOIN workflow_definition_version v ON v.definition_id = s.definition_id
                WHERE s.id = :statusId AND v.id = :versionId
                """.trimIndent(),
            ).param("statusId", statusId)
            .param("versionId", definitionVersionId)
            .query(Long::class.java)
            .single() == 1L

    private fun create(
        workItemId: UUID,
        statusId: UUID,
        definitionVersionId: UUID,
        processInstanceId: String?,
    ): Long {
        val inserted =
            jdbc
                .sql(
                    """
                    INSERT INTO work_item_workflow (work_item_id, status_id, definition_version_id, process_instance_id, revision)
                    VALUES (:workItemId, :statusId, :versionId, :processInstanceId, 1)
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

    private fun update(
        workItemId: UUID,
        statusId: UUID,
        definitionVersionId: UUID,
        processInstanceId: String?,
        expectedRevision: Long,
    ): Long =
        jdbc
            .sql(
                """
                UPDATE work_item_workflow
                SET status_id = :statusId, definition_version_id = :versionId,
                    process_instance_id = :processInstanceId, revision = revision + 1
                WHERE work_item_id = :workItemId AND revision = :expected
                RETURNING revision
                """.trimIndent(),
            ).param("statusId", statusId)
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
