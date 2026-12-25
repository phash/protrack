package org.protrack.workflow.internal

import org.protrack.common.RevisionConflictException
import org.protrack.workflow.MigrationOutcome
import org.protrack.workflow.RuntimeVariant
import org.protrack.workflow.StatusKey
import org.protrack.workflow.StatusProjector
import org.protrack.workflow.TransitionDef
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.TransitionNotAllowedException
import org.protrack.workflow.TransitionNotAllowedException.Reason
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowRuntime
import org.protrack.workflow.WorkflowState
import org.protrack.workflow.expression.ConditionContext
import org.protrack.workflow.expression.ExpressionEvaluator
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionOperations
import java.util.UUID

/** Variante B: Zustand in work_item_workflow; eine Engine-Instanz nur für Modelle mit Timer (`needsEngine`, Aufgabe 24). */
@Component
@ConditionalOnProperty(name = ["protrack.workflow.runtime"], havingValue = "b", matchIfMissing = true)
class TableWorkflowRuntime(
    private val store: WorkflowStateStore,
    private val registry: WorkflowModelRegistry,
    private val projector: StatusProjector,
    private val conditions: ConditionCompiler,
    private val evaluator: ExpressionEvaluator,
    private val tx: TransactionOperations,
    private val engine: EngineInstances,
) : WorkflowRuntime {
    override val variant = RuntimeVariant.B_ENGINE_ON_DEMAND

    override fun start(
        workItemId: UUID,
        model: WorkflowModel,
    ): WorkflowState =
        inTx {
            val initial = model.status(model.initial)!!
            val processInstanceId = if (model.needsEngine) engine.start(workItemId, model) else null
            val revision = projector.project(workItemId, initial, model.definitionVersionId, processInstanceId, null)
            WorkflowState(workItemId, initial, model.definitionVersionId, processInstanceId, revision)
        }

    override fun state(workItemId: UUID): WorkflowState? = tx.execute { store.read(workItemId, forUpdate = false) }

    override fun availableTransitions(
        workItemId: UUID,
        context: ConditionContext,
    ): List<TransitionDef> =
        inTx {
            val current = store.read(workItemId, forUpdate = false) ?: throw missingState(workItemId)
            val model = registry.byVersion(current.definitionVersionId)
            model
                .transitionsFrom(current.status.key)
                .filter { it.timerAfter == null && conditionHolds(model, it, context) }
        }

    override fun fire(
        workItemId: UUID,
        transition: TransitionKey,
        expectedRevision: Long,
        context: ConditionContext,
    ): WorkflowState =
        inTx {
            val current = store.read(workItemId, forUpdate = true) ?: throw missingState(workItemId)
            if (current.revision != expectedRevision) throw RevisionConflictException(RESOURCE, workItemId, expectedRevision)
            val model = registry.byVersion(current.definitionVersionId)
            val def =
                model.transitions.firstOrNull { it.key == transition }
                    ?: throw TransitionNotAllowedException(workItemId, transition, Reason.UNKNOWN_TRANSITION)
            if (def.from != current.status.key) throw TransitionNotAllowedException(workItemId, transition, Reason.NOT_FROM_CURRENT_STATUS)
            if (def.timerAfter != null) throw TransitionNotAllowedException(workItemId, transition, Reason.TIMER_ONLY)
            if (!conditionHolds(model, def, context)) throw TransitionNotAllowedException(workItemId, transition, Reason.CONDITION_FALSE)
            val processInstanceId =
                if (model.needsEngine) {
                    val pid =
                        current.processInstanceId
                            ?: throw IllegalStateException("Work item $workItemId of a timer workflow has no process instance")
                    engine.complete(pid, transition)
                    pid
                } else {
                    null
                }
            val target = model.status(def.to)!!
            val newInstanceId = if (target.isEnd) null else processInstanceId
            val revision = projector.project(workItemId, target, model.definitionVersionId, newInstanceId, expectedRevision)
            WorkflowState(workItemId, target, model.definitionVersionId, newInstanceId, revision)
        }

    override fun reopen(
        workItemId: UUID,
        model: WorkflowModel,
        target: StatusKey,
        expectedRevision: Long,
    ): WorkflowState =
        inTx {
            val status = requireNotNull(model.status(target)) { "Status ${target.value} is not part of ${model.definitionVersionId}" }
            require(!status.isEnd) { "Status ${target.value} is an end status" }
            val current = store.read(workItemId, forUpdate = true) ?: throw missingState(workItemId)
            if (current.revision != expectedRevision) throw RevisionConflictException(RESOURCE, workItemId, expectedRevision)
            check(current.status.isEnd) { "Work item $workItemId is not closed" }
            // Mit dem Abschluss endete die alte Instanz.
            val processInstanceId = if (model.needsEngine) engine.startAt(workItemId, model, target) else null
            val revision = projector.project(workItemId, status, model.definitionVersionId, processInstanceId, expectedRevision)
            WorkflowState(workItemId, status, model.definitionVersionId, processInstanceId, revision)
        }

    override fun migrate(
        workItemId: UUID,
        target: WorkflowModel,
        statusMapping: Map<StatusKey, StatusKey>,
    ): MigrationOutcome =
        inTx {
            val current = store.read(workItemId, forUpdate = true) ?: throw missingState(workItemId)
            val currentDefinitionId = registry.byVersion(current.definitionVersionId).definitionId
            require(target.definitionId == currentDefinitionId) {
                "Target definition ${target.definitionId} differs from definition $currentDefinitionId of work item $workItemId"
            }
            if (current.definitionVersionId == target.definitionVersionId) return@inTx MigrationOutcome.UNCHANGED
            val targetKey = statusMapping[current.status.key] ?: current.status.key
            val targetStatus = target.status(targetKey) ?: return@inTx MigrationOutcome.BLOCKED_STATUS_MISSING
            if (targetStatus.isEnd) return@inTx MigrationOutcome.BLOCKED_END_STATUS
            if (current.processInstanceId?.let(engine::hasActiveJobs) == true) return@inTx MigrationOutcome.BLOCKED_ACTIVE_JOBS
            val currentInstanceId = current.processInstanceId
            when {
                currentInstanceId != null && target.needsEngine -> {
                    engine.migrate(currentInstanceId, target, current.status.key, targetStatus.key)
                    projector.project(workItemId, targetStatus, target.definitionVersionId, currentInstanceId, current.revision)
                    MigrationOutcome.MIGRATED
                }

                currentInstanceId != null -> {
                    throw UnsupportedOperationException(
                        "Migrating work item $workItemId from a timer workflow to one without timers is not supported",
                    )
                }

                target.needsEngine -> {
                    val processInstanceId = engine.startAt(workItemId, target, targetStatus.key)
                    projector.project(workItemId, targetStatus, target.definitionVersionId, processInstanceId, current.revision)
                    MigrationOutcome.MIGRATED_INSTANCE_CREATED
                }

                else -> {
                    projector.project(workItemId, targetStatus, target.definitionVersionId, null, current.revision)
                    MigrationOutcome.MIGRATED
                }
            }
        }

    private fun conditionHolds(
        model: WorkflowModel,
        transition: TransitionDef,
        context: ConditionContext,
    ): Boolean = conditions.compiled(model, transition)?.let { evaluator.evaluate(it, context) } ?: true

    private fun <T : Any> inTx(block: () -> T): T = tx.execute { block() }

    private fun missingState(workItemId: UUID) = IllegalStateException("Work item $workItemId has no workflow state")

    private companion object {
        const val RESOURCE = "work_item_workflow"
    }
}
