package org.protrack.workflow.http

import org.protrack.common.http.JsonBody
import org.protrack.common.http.UnreadBody
import org.protrack.common.http.etag
import org.protrack.project.Role
import org.protrack.workflow.EffectiveBinding
import org.protrack.workflow.StatusDef
import org.protrack.workflow.StatusDraft
import org.protrack.workflow.StatusKey
import org.protrack.workflow.TicketState
import org.protrack.workflow.TransitionDef
import org.protrack.workflow.TransitionDraft
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.Workflow
import org.protrack.workflow.WorkflowDraft
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowStatus
import org.protrack.workflow.WorkflowTemplate
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import java.util.UUID

/**
 * Aufbau einer Definition, in Antwort und Anfrage gleich: Wer ihn unverändert zurückschickt, ändert nichts. Deshalb fehlen hier die IDs
 * der Status; sie nennt `GET …/workflow-statuses`. Die Reihenfolge beider Listen bleibt erhalten.
 */
data class ModelBody(
    val initial: String,
    val statuses: List<Status>,
    val transitions: List<Transition>,
) {
    data class Status(
        val key: String,
        val name: String,
        val category: String,
        val isEnd: Boolean,
    )

    data class Transition(
        val key: String,
        val name: String,
        val from: String,
        val to: String,
        val condition: String?,
    )

    companion object {
        fun of(m: WorkflowModel) =
            ModelBody(
                m.initial.value,
                m.statuses.map { Status(it.key.value, it.name, it.category.apiKey, it.isEnd) },
                m.transitions.map(::transition),
            )

        fun of(t: WorkflowTemplate) =
            ModelBody(
                t.initial.value,
                t.statuses.map { Status(it.key.value, it.name, it.category.apiKey, it.isEnd) },
                t.transitions.map(::transition),
            )

        private fun transition(t: TransitionDef) = Transition(t.key.value, t.name, t.from.value, t.to.value, t.condition)
    }
}

/**
 * Definition mit ihrer neuesten Version; [model] null heißt unlesbar (Messdaten). [inUse] null heißt unbekannt: Der Aufrufer darf nicht
 * erfahren, ob Tickets sie nutzen, denn er sieht sie vielleicht nicht.
 */
data class WorkflowResponse(
    val id: UUID,
    val key: String,
    val name: String,
    val projectId: UUID?,
    val isFixed: Boolean,
    val version: Int,
    val revision: Long,
    val inUse: Boolean?,
    val model: ModelBody?,
) {
    companion object {
        fun of(w: Workflow) =
            WorkflowResponse(w.id, w.key, w.name, w.projectId, w.isFixed, w.version, w.revision, w.inUse, w.model?.let(ModelBody::of))
    }
}

data class WorkflowTemplateResponse(
    val key: String,
    val name: String,
    val model: ModelBody,
) {
    companion object {
        fun of(t: WorkflowTemplate) = WorkflowTemplateResponse(t.key, t.name, ModelBody.of(t))
    }
}

/** [source]: `project`, `global` oder `default`. [otherTickets] null heißt nicht ermittelt oder wie [WorkflowResponse.inUse] unbekannt. */
data class WorkflowBindingResponse(
    val typeId: UUID,
    val definitionId: UUID,
    val source: String,
    val otherTickets: Long?,
) {
    companion object {
        fun of(b: EffectiveBinding) = WorkflowBindingResponse(b.typeId, b.definitionId, b.source.apiKey, b.otherTickets)
    }
}

data class WorkflowStatusResponse(
    val id: UUID,
    val definitionId: UUID,
    val key: String,
    val name: String,
    val category: String,
    val isEnd: Boolean,
    val current: Boolean,
) {
    companion object {
        fun of(s: WorkflowStatus) = WorkflowStatusResponse(s.id, s.definitionId, s.key.value, s.name, s.category.apiKey, s.isEnd, s.current)
    }
}

data class WorkflowRoleResponse(
    val key: String,
    val name: String,
) {
    companion object {
        fun of(r: Role) = WorkflowRoleResponse(r.key, r.name)
    }
}

/** Ablauf eines Tickets. [reopenTargets] sind genau die Werte, die `POST …/workflow/reopen` als `targetStatus` annimmt. */
data class TicketWorkflowResponse(
    val status: Status,
    val definitionId: UUID,
    val version: Int,
    val revision: Long,
    val transitions: List<Transition>,
    val canReopen: Boolean,
    val reopenTargets: List<Status>,
) {
    data class Status(
        val id: UUID,
        val key: String,
        val name: String,
        val category: String,
        val isEnd: Boolean,
    )

    data class Transition(
        val key: String,
        val name: String,
        val to: Status,
        val available: Boolean,
    )

    companion object {
        fun of(s: TicketState) =
            TicketWorkflowResponse(
                status(s.status),
                s.definitionId,
                s.version,
                s.revision,
                s.transitions.map { Transition(it.key.value, it.name, status(it.to), it.available) },
                s.canReopen,
                s.reopenTargets.map(::status),
            )

        private fun status(s: StatusDef) = Status(s.id, s.key.value, s.name, s.category.apiKey, s.isEnd)
    }
}

internal fun workflowAnswer(
    workflow: Workflow,
    status: HttpStatus = HttpStatus.OK,
): ResponseEntity<WorkflowResponse> = ResponseEntity.status(status).eTag(etag(workflow.revision)).body(WorkflowResponse.of(workflow))

internal fun newWorkflow(body: UnreadBody<NewWorkflowBody>): WorkflowDraft = draft(NewWorkflowBody, body.read(NewWorkflowBody))

internal fun workflowDraft(body: UnreadBody<WorkflowChangeBody>): WorkflowDraft = draft(WorkflowChangeBody, body.read(WorkflowChangeBody))

private fun draft(
    fields: WorkflowFields,
    body: JsonBody,
): WorkflowDraft {
    val model = body[fields.model]
    return WorkflowDraft(
        key = body[fields.key],
        name = body[fields.name],
        initial = model[WorkflowModelBody.initial],
        statuses =
            model[WorkflowModelBody.statuses].map {
                StatusDraft(it[StatusBody.key], it[StatusBody.name], it[StatusBody.category], it[StatusBody.isEnd])
            },
        transitions =
            model[WorkflowModelBody.transitions].map {
                TransitionDraft(
                    it[TransitionBody.key],
                    it[TransitionBody.name],
                    it[TransitionBody.from],
                    it[TransitionBody.to],
                    it[TransitionBody.condition],
                )
            },
    )
}

internal fun boundDefinition(body: UnreadBody<WorkflowBindingBody>): UUID = body.read(WorkflowBindingBody)[WorkflowBindingBody.definitionId]

internal fun firedTransition(body: UnreadBody<TransitionCallBody>): TransitionKey =
    body.read(TransitionCallBody)[TransitionCallBody.transition]

internal fun reopenTarget(body: UnreadBody<ReopenBody>): StatusKey? = body.read(ReopenBody)[ReopenBody.targetStatus]
