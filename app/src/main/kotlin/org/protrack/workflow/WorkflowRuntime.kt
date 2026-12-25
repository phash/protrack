package org.protrack.workflow

import org.protrack.workflow.expression.ConditionContext
import java.util.UUID

interface WorkflowRuntime {
    val variant: RuntimeVariant

    /** Legt die Zeile in work_item_workflow an (Status = model.initial) und, falls die Variante es verlangt, die Instanz. */
    fun start(
        workItemId: UUID,
        model: WorkflowModel,
    ): WorkflowState

    fun state(workItemId: UUID): WorkflowState?

    /** Direkt folgende Transitionen ohne Timer, deren Bedingung für [context] wahr ist. */
    fun availableTransitions(
        workItemId: UUID,
        context: ConditionContext,
    ): List<TransitionDef>

    /** Führt die Transition aus. Schreibt status_id nur über StatusProjector. Ein End-Status beendet die Instanz. */
    fun fire(
        workItemId: UUID,
        transition: TransitionKey,
        expectedRevision: Long,
        context: ConditionContext,
    ): WorkflowState

    /**
     * Setzt ein abgeschlossenes Ticket auf [target] in [model], das eine andere Definition sein darf. Ein offenes Ticket ist
     * IllegalStateException; ein Status, den [model] nicht kennt, oder ein End-Status IllegalArgumentException.
     */
    fun reopen(
        workItemId: UUID,
        model: WorkflowModel,
        target: StatusKey,
        expectedRevision: Long,
    ): WorkflowState

    /**
     * Stellt ein Ticket auf [target] um. [statusMapping] ordnet fehlende Status zu. Zeigt die Zuordnung auf einen
     * End-Status, bleibt das Ticket unverändert ([MigrationOutcome.BLOCKED_END_STATUS]); geschlossen wird über eine Transition.
     */
    fun migrate(
        workItemId: UUID,
        target: WorkflowModel,
        statusMapping: Map<StatusKey, StatusKey>,
    ): MigrationOutcome
}

class TransitionNotAllowedException(
    val workItemId: UUID,
    val transition: TransitionKey,
    val reason: Reason,
) : RuntimeException("Transition ${transition.value} not allowed on work item $workItemId: $reason") {
    enum class Reason { UNKNOWN_TRANSITION, NOT_FROM_CURRENT_STATUS, CONDITION_FALSE, TIMER_ONLY }
}

enum class MigrationOutcome {
    MIGRATED,
    MIGRATED_INSTANCE_CREATED,
    UNCHANGED,
    BLOCKED_STATUS_MISSING,
    BLOCKED_END_STATUS,
    BLOCKED_ACTIVE_JOBS,
    FAILED,
}
