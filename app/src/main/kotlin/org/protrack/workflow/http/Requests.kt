package org.protrack.workflow.http

import org.protrack.common.http.JsonBody
import org.protrack.common.http.etag
import org.protrack.common.http.invalidRequest
import org.protrack.workflow.EffectiveBinding
import org.protrack.workflow.StatusCategory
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
import tools.jackson.databind.JsonNode
import java.util.UUID

/** Aufzählungen stehen in der API klein geschrieben, wie in der Datenbank. */
private val Enum<*>.apiKey get() = name.lowercase()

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
        /** [withUsage] nur für Aufrufer, die im Bereich der Anfrage deployen dürfen. */
        fun of(
            w: Workflow,
            withUsage: Boolean,
        ) = WorkflowResponse(
            w.id,
            w.key,
            w.name,
            w.projectId,
            w.isFixed,
            w.version,
            w.revision,
            w.inUse.takeIf { withUsage },
            w.model?.let(ModelBody::of),
        )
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
        fun of(
            b: EffectiveBinding,
            withUsage: Boolean,
        ) = WorkflowBindingResponse(b.typeId, b.definitionId, b.source.apiKey, b.otherTickets.takeIf { withUsage })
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

/** Nur für Aufrufer, die [workflow] ändern dürfen: Die Antwort nennt die Nutzung. */
internal fun workflowAnswer(
    workflow: Workflow,
    status: HttpStatus = HttpStatus.OK,
    withUsage: Boolean = true,
): ResponseEntity<WorkflowResponse> =
    ResponseEntity.status(status).eTag(etag(workflow.revision)).body(WorkflowResponse.of(workflow, withUsage))

internal fun newWorkflow(node: JsonNode): WorkflowDraft = workflowDraft(node).also { if (it.key == null) throw invalidRequest() }

/** Vollständiger neuer Stand; `key` darf fehlen, denn er ist nach dem Anlegen unveränderlich. */
internal fun workflowDraft(node: JsonNode): WorkflowDraft {
    val body = JsonBody(node, setOf("key", "name", "model"))
    val model = body.child("model", setOf("initial", "statuses", "transitions"))
    return WorkflowDraft(
        key = body.optionalText("key"),
        name = body.text("name"),
        initial = statusKey(model.text("initial")),
        statuses =
            model.objects("statuses", setOf("key", "name", "category", "isEnd")).map {
                StatusDraft(statusKey(it.text("key")), it.text("name"), category(it.text("category")), it.boolean("isEnd"))
            },
        transitions =
            model.objects("transitions", setOf("key", "name", "from", "to", "condition")).map {
                TransitionDraft(
                    transitionKey(it.text("key")),
                    it.text("name"),
                    statusKey(it.text("from")),
                    statusKey(it.text("to")),
                    // Muss dastehen, sonst fiele eine Bedingung still weg, wenn ein Aufrufer sie vergisst.
                    it.present("condition", it::optionalText),
                )
            },
    )
}

internal fun boundDefinition(node: JsonNode): UUID = JsonBody(node, setOf("definitionId")).uuid("definitionId")

internal fun firedTransition(node: JsonNode): TransitionKey = transitionKey(JsonBody(node, setOf("transition")).text("transition"))

internal fun reopenTarget(node: JsonNode): StatusKey? = JsonBody(node, setOf("targetStatus")).optionalText("targetStatus")?.let(::statusKey)

private fun category(key: String) = StatusCategory.entries.find { it.apiKey == key } ?: throw invalidRequest()

private fun statusKey(raw: String) = keyOf { StatusKey(raw) }

private fun transitionKey(raw: String) = keyOf { TransitionKey(raw) }

/** Das Muster der Schlüssel prüfen nur ihre Klassen. */
private fun <T> keyOf(create: () -> T): T =
    try {
        create()
    } catch (e: IllegalArgumentException) {
        throw invalidRequest()
    }
