package org.protrack.workflow.internal

import org.protrack.common.Actor
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.workflow.AvailableTransition
import org.protrack.workflow.StatusCategory
import org.protrack.workflow.StatusDef
import org.protrack.workflow.StatusKey
import org.protrack.workflow.TicketState
import org.protrack.workflow.TicketWorkflow
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.WorkflowException
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowRuntime
import org.protrack.workflow.WorkflowState
import org.protrack.workflow.Workflows
import org.protrack.workitem.GateLock
import org.protrack.workitem.HistoryStatus
import org.protrack.workitem.WorkItem
import org.protrack.workitem.WorkItemGate
import org.protrack.workitem.WorkItemHistory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Ablauf am Ticket (Spec S1-3, 6.3 bis 6.5). Sperren nach Spec 7.3:
 *
 * - Übergang: Ticket `FOR SHARE`, dann die Ablaufzeile `FOR UPDATE`. Bedingungen lesen Felder und Rollen ohne Sperre.
 * - Wiedereröffnen: Typ und Ticket `FOR SHARE`, dann über [Workflows.modelFor] die gebundene Definition `FOR SHARE`, dann die
 *   Ablaufzeile. Erst nach der Typsperre steht die Bindung fest.
 * - Zuletzt sperrt der Eintrag der Historie das Konto über seinen Fremdschlüssel.
 *
 * Die Stufe des Tickets steht mit seiner Sperre fest, eine Mitgliedschaft aber kann entfallen, während auf die Ablaufzeile gewartet
 * wird. Deshalb zählt erst die Prüfung nach der letzten Sperre, noch vor der Revision.
 */
@Repository
@Transactional
internal class JdbcTicketWorkflow(
    private val jdbc: JdbcClient,
    private val gate: WorkItemGate,
    private val history: WorkItemHistory,
    private val access: ProjectAccess,
    private val runtime: WorkflowRuntime,
    private val store: WorkflowStateStore,
    private val registry: WorkflowModelRegistry,
    private val workflows: Workflows,
    private val conditions: TicketConditions,
) : TicketWorkflow {
    /** Version mit den heutigen Namen und Kategorien; [projectId] ist das Projekt der Definition, null = global. */
    private data class Current(
        val model: WorkflowModel,
        val projectId: UUID?,
    )

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun state(
        actor: Actor,
        projectId: UUID,
        number: Long,
    ): TicketState {
        val item = gate.require(actor, projectId, number, PermissionAction.VIEW, GateLock.NONE)
        return describe(actor, item, store.read(item.id, forUpdate = false) ?: throw missingState(item), conditions.of(actor, item))
    }

    override fun fire(
        actor: Actor,
        projectId: UUID,
        number: Long,
        expectedRevision: Long,
        transition: TransitionKey,
    ): TicketState {
        val locked = gate.require(actor, projectId, number, PermissionAction.TRANSITION, GateLock.TICKET)
        val (item, state) = lockState(actor, locked, expectedRevision)
        val (model, definitionProjectId) = current(state)
        val onTicket = conditions.of(actor, item)
        val onModel = onTicket.on(model, definitionProjectId)
        val def = model.transitions.find { it.key == transition && it.timerAfter == null } ?: throw refused("workflow.transitionUnknown")
        if (def.from != state.status.key) throw refused("workflow.transitionNotFromStatus")
        if (!onModel.isMet(def)) throw refused("workflow.conditionNotMet")

        val next = runtime.fire(item.id, transition, expectedRevision, onModel.context)
        record(actor, item, model.status(def.from)!!, model.status(def.to)!!)
        return describe(actor, item, next, onTicket)
    }

    override fun reopen(
        actor: Actor,
        projectId: UUID,
        number: Long,
        expectedRevision: Long,
        target: StatusKey?,
    ): TicketState {
        val locked = gate.require(actor, projectId, number, PermissionAction.TRANSITION, GateLock.TYPE_AND_TICKET)
        val bound = current(workflows.modelFor(projectId, locked.typeId))
        val (item, state) = lockState(actor, locked, expectedRevision)
        if (!state.status.isEnd) throw refused("workflow.notClosed")
        val onTicket = conditions.of(actor, item)
        val status =
            if (target == null) {
                lastOpenStatus(item.id)?.let(bound.model::status)?.takeUnless { it.isEnd } ?: throw refused("workflow.targetStatusRequired")
            } else {
                reopenTargets(item, bound, onTicket).find { it.key == target } ?: throw refused("workflow.targetStatusInvalid")
            }

        val old = current(state).model.status(state.status.key)!!
        val next = runtime.reopen(item.id, bound.model, status.key, expectedRevision)
        record(actor, item, old, status)
        return describe(actor, item, next, onTicket)
    }

    /**
     * Was der Handelnde beim Wiedereröffnen als Ziel nennen darf (Spec 6.5): der letzte offene Status und alles, was er vom Startstatus
     * aus jetzt erreichte. Jeder Schritt zählt, sonst führte Schließen und Wiedereröffnen an einer Bedingung vorbei.
     */
    private fun reopenTargets(
        item: WorkItem,
        bound: Current,
        onTicket: TicketConditions.OnTicket,
    ): List<StatusDef> {
        val onModel = onTicket.on(bound.model, bound.projectId)
        val allowed = mutableSetOf(bound.model.initial)
        val queue = ArrayDeque(allowed)
        // Jeder Status kommt höchstens einmal in die Schlange: Ein Kreis endet, und jede Bedingung wird höchstens einmal ausgewertet.
        while (queue.isNotEmpty()) {
            for (transition in bound.model.transitionsFrom(queue.removeFirst())) {
                if (transition.to in allowed || transition.timerAfter != null || !onModel.isMet(transition)) continue
                allowed += transition.to
                queue += transition.to
            }
        }
        lastOpenStatus(item.id)?.let(allowed::add)
        return bound.model.statuses.filter { it.key in allowed && !it.isEnd }
    }

    /** Sperrt die Ablaufzeile von [locked] und prüft danach noch einmal die Rechte und erst dann die Revision. */
    private fun lockState(
        actor: Actor,
        locked: WorkItem,
        expectedRevision: Long,
    ): Pair<WorkItem, WorkflowState> {
        val state = store.read(locked.id, forUpdate = true) ?: throw missingState(locked)
        val item = gate.require(actor, locked.projectId, locked.number, PermissionAction.TRANSITION, GateLock.NONE)
        if (state.revision != expectedRevision) throw WorkflowException("workflow.stateConflict", 412)
        return item to state
    }

    private fun describe(
        actor: Actor,
        item: WorkItem,
        state: WorkflowState,
        onTicket: TicketConditions.OnTicket,
    ): TicketState {
        val (model, definitionProjectId) = current(state)
        val status = model.status(state.status.key)!!
        val transitionLevels = actor.principalId?.let { access.clearedLevels(it, item.projectId, PermissionAction.TRANSITION) }.orEmpty()
        val mayTransition = item.securityLevelId in transitionLevels
        val onModel = onTicket.on(model, definitionProjectId)
        val transitions =
            model.transitionsFrom(status.key).filter { it.timerAfter == null }.map {
                AvailableTransition(it.key, it.name, model.status(it.to)!!, available = mayTransition && onModel.isMet(it))
            }
        val canReopen = mayTransition && status.isEnd
        val bound = if (canReopen) workflows.currentFor(item.projectId, item.typeId) else null
        // Ohne Modell, wenn die gebundene Version unlesbar ist (Messdaten).
        val targets = bound?.model?.let { reopenTargets(item, Current(it, bound.projectId), onTicket) }.orEmpty()
        return TicketState(status, model.definitionId, model.version, state.revision, transitions, canReopen, targets)
    }

    private data class StatusRow(
        val id: UUID,
        val name: String,
        val category: StatusCategory,
        val projectId: UUID?,
    )

    private fun current(state: WorkflowState): Current = current(registry.byVersion(state.definitionVersionId))

    private fun current(model: WorkflowModel): Current {
        val rows =
            jdbc
                .sql(
                    "SELECT d.project_id, s.id, s.name, s.category FROM workflow_definition d " +
                        "JOIN workflow_status s ON s.definition_id = d.id WHERE d.id = :id",
                ).param("id", model.definitionId)
                .query { rs, _ ->
                    StatusRow(
                        id = rs.getObject("id", UUID::class.java),
                        name = rs.getString("name"),
                        category = StatusCategory.valueOf(rs.getString("category").uppercase()),
                        projectId = rs.getObject("project_id", UUID::class.java),
                    )
                }.list()
        val byId = rows.associateBy { it.id }
        val statuses = model.statuses.map { s -> byId.getValue(s.id).let { s.copy(name = it.name, category = it.category) } }
        return Current(model.copy(statuses = statuses), rows.first().projectId)
    }

    /** Schlüssel des letzten Status vor dem Abschluss, nur bei einem abgeschlossenen Ticket gesetzt. */
    private fun lastOpenStatus(workItemId: UUID): StatusKey? =
        jdbc
            .sql(
                "SELECT s.key FROM work_item_workflow w JOIN workflow_status s ON s.id = w.last_open_status_id WHERE w.work_item_id = :id",
            ).param("id", workItemId)
            .query(String::class.java)
            .optional()
            .map(::StatusKey)
            .orElse(null)

    private fun record(
        actor: Actor,
        item: WorkItem,
        old: StatusDef,
        new: StatusDef,
    ) = history.statusChanged(actor, item.id, HistoryStatus(old.id, old.name), HistoryStatus(new.id, new.name))

    private fun refused(key: String) = WorkflowException(key, 409)

    private fun missingState(item: WorkItem) = IllegalStateException("Work item ${item.id} has no workflow state")
}
