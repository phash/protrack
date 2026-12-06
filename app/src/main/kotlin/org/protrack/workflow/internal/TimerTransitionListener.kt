package org.protrack.workflow.internal

import org.flowable.common.engine.api.delegate.event.FlowableEvent
import org.flowable.common.engine.api.delegate.event.FlowableEventListener
import org.flowable.engine.RuntimeService
import org.flowable.engine.delegate.event.FlowableSequenceFlowTakenEvent
import org.flowable.spring.SpringProcessEngineConfiguration
import org.flowable.spring.boot.EngineConfigurationConfigurer
import org.protrack.workflow.StatusKey
import org.protrack.workflow.StatusProjector
import org.protrack.workflow.WorkflowModelRegistry
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Projiziert einen gefeuerten Timer als Transition (5.5): Flüsse aus einem Boundary-Timer `timer_<key>` schreiben den
 * Ziel-Status über den [StatusProjector]. Alle anderen Flüsse projiziert die Laufzeit selbst.
 *
 * Läuft in der Transaktion des Jobs; schlägt die Projektion fehl, scheitert der Job und die Engine wiederholt ihn.
 */
@Component
class TimerTransitionListener(
    private val store: WorkflowStateStore,
    private val registry: WorkflowModelRegistry,
    private val projector: StatusProjector,
    private val runtimeService: ObjectProvider<RuntimeService>, // der Listener entsteht vor der Engine
) : FlowableEventListener {
    override fun onEvent(event: FlowableEvent) {
        val taken = event as? FlowableSequenceFlowTakenEvent ?: return
        if (!taken.sourceActivityId.startsWith(TIMER_PREFIX)) return
        val processInstanceId = taken.processInstanceId
        val businessKey =
            runtimeService
                .getObject()
                .createProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult()
                ?.businessKey
                ?: throw IllegalStateException("Process instance $processInstanceId of fired timer has no business key")
        val workItemId = UUID.fromString(businessKey)
        val current =
            store.read(workItemId, forUpdate = true)
                ?: throw IllegalStateException("Work item $workItemId of fired timer has no workflow state")
        val model = registry.byVersion(current.definitionVersionId)
        val targetKey = taken.targetActivityId.removePrefix(STATUS_PREFIX)
        val target =
            model.status(StatusKey(targetKey))
                ?: throw IllegalStateException("Timer target $targetKey is not a status of version ${model.definitionVersionId}")
        val newInstanceId = if (target.isEnd) null else processInstanceId
        projector.project(workItemId, target, model.definitionVersionId, newInstanceId, current.revision)
    }

    override fun isFailOnException(): Boolean = true

    override fun isFireOnTransactionLifecycleEvent(): Boolean = false

    override fun getOnTransaction(): String? = null

    private companion object {
        const val TIMER_PREFIX = "timer_"
        const val STATUS_PREFIX = "status_"
    }
}

/** Meldet den [TimerTransitionListener] in beiden Varianten für `SEQUENCEFLOW_TAKEN` an. */
@Component
class TimerTransitionListenerConfigurer(
    private val listener: TimerTransitionListener,
) : EngineConfigurationConfigurer<SpringProcessEngineConfiguration> {
    override fun configure(engineConfiguration: SpringProcessEngineConfiguration) {
        val listeners = engineConfiguration.typedEventListeners.orEmpty().toMutableMap()
        listeners[SEQUENCEFLOW_TAKEN] = listeners[SEQUENCEFLOW_TAKEN].orEmpty() + listener
        engineConfiguration.setTypedEventListeners(listeners)
    }

    private companion object {
        const val SEQUENCEFLOW_TAKEN = "SEQUENCEFLOW_TAKEN"
    }
}
