package org.protrack.workflow

import java.util.UUID

data class MigrationReport(
    val total: Int,
    val byOutcome: Map<MigrationOutcome, Int>,
    val blocked: List<UUID>,
    val failed: List<UUID>,
)

interface WorkflowMigrationJob {
    /** Stellt alle offenen Tickets von [fromVersionId] in Stapeln um. Ein Fehler betrifft nur das einzelne Ticket. */
    fun run(
        fromVersionId: UUID,
        target: WorkflowModel,
        statusMapping: Map<StatusKey, StatusKey>,
        batchSize: Int = 500,
    ): MigrationReport
}
