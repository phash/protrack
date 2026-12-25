package org.protrack.workflow.internal

import org.protrack.workflow.WorkflowRuntime
import org.protrack.workflow.Workflows
import org.protrack.workitem.WorkItemCreated
import org.springframework.context.event.EventListener
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Startet den Ablauf jedes neuen Tickets in dessen Transaktion (Spec S1-3, 7.2). Der hohe Wert in [Order] lässt Zuhörer vor, die
 * Teilzeilen anlegen, denn der Start veröffentlicht schon `StatusProjected`.
 */
@Component
internal class StartOnCreate(
    private val workflows: Workflows,
    private val runtime: WorkflowRuntime,
) {
    @EventListener
    @Order(1000)
    fun on(event: WorkItemCreated) {
        runtime.start(event.workItemId, workflows.modelFor(event.projectId, event.typeId))
    }
}
