package org.protrack.workflow.internal

import org.protrack.workflow.MigrationOutcome
import org.protrack.workflow.MigrationReport
import org.protrack.workflow.StatusKey
import org.protrack.workflow.WorkflowMigrationJob
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowRuntime
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Stellt die offenen Tickets einer Version stapelweise nach work_item_id um; je Ticket eine Transaktion in
 * [WorkflowRuntime.migrate]. Eine Ausnahme zählt als FAILED und betrifft nur dieses Ticket. Tickets in einem
 * End-Status bleiben auf der alten Version (5.8). Der erste Stapel beginnt nach der Nil-UUID; so bleibt die Bedingung
 * auf work_item_id ein Bereich im Index (definition_version_id, work_item_id), auch im generischen Plan.
 */
@Component
class BatchWorkflowMigrationJob(
    private val runtime: WorkflowRuntime,
    private val jdbc: JdbcClient,
) : WorkflowMigrationJob {
    override fun run(
        fromVersionId: UUID,
        target: WorkflowModel,
        statusMapping: Map<StatusKey, StatusKey>,
        batchSize: Int,
    ): MigrationReport {
        require(batchSize > 0) { "batchSize must be positive, was $batchSize" }
        val counts = linkedMapOf<MigrationOutcome, Int>()
        val blocked = mutableListOf<UUID>()
        val failed = mutableListOf<UUID>()
        var total = 0
        var after = BEFORE_FIRST
        while (true) {
            val batch = openTickets(fromVersionId, after, batchSize)
            for (ticket in batch) {
                val outcome =
                    try {
                        runtime.migrate(ticket, target, statusMapping)
                    } catch (e: RuntimeException) {
                        log.warn("Migration of work item {} to version {} failed", ticket, target.definitionVersionId, e)
                        MigrationOutcome.FAILED
                    }
                total++
                counts.merge(outcome, 1, Int::plus)
                when (outcome) {
                    MigrationOutcome.BLOCKED_STATUS_MISSING,
                    MigrationOutcome.BLOCKED_END_STATUS,
                    MigrationOutcome.BLOCKED_ACTIVE_JOBS,
                    -> blocked += ticket

                    MigrationOutcome.FAILED -> failed += ticket

                    else -> Unit
                }
            }
            if (batch.size < batchSize) break
            after = batch.last()
        }
        return MigrationReport(total, counts.toMap(), blocked.toList(), failed.toList())
    }

    private fun openTickets(
        fromVersionId: UUID,
        after: UUID,
        batchSize: Int,
    ): List<UUID> =
        jdbc
            .sql(
                """
                SELECT w.work_item_id FROM work_item_workflow w
                JOIN workflow_status s ON s.id = w.status_id
                WHERE w.definition_version_id = :from AND NOT s.is_end
                  AND w.work_item_id > :after
                ORDER BY w.work_item_id LIMIT :batchSize
                """.trimIndent(),
            ).param("from", fromVersionId)
            .param("after", after)
            .param("batchSize", batchSize)
            .query { rs, _ -> rs.getObject(1, UUID::class.java) }
            .list()

    private companion object {
        val log = LoggerFactory.getLogger(BatchWorkflowMigrationJob::class.java)

        /** Startwert des ersten Stapels: die Nil-UUID ist in PostgreSQL die kleinste uuid. */
        val BEFORE_FIRST = UUID(0, 0)
    }
}
