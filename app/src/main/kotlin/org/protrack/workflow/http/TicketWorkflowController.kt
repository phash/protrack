package org.protrack.workflow.http

import org.protrack.common.http.PlainNumber
import org.protrack.common.http.TokenAccess
import org.protrack.common.http.etag
import org.protrack.common.http.expectedRevision
import org.protrack.workflow.TicketState
import org.protrack.workflow.TicketWorkflow
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode

/**
 * Status eines Tickets, seine Übergänge und das Wiedereröffnen (Spec S1-3 6.3, 6.5, 7.4). Jede Antwort trägt `ETag: "<revision>"` des
 * Ablaufs, nicht des Tickets; beide `POST` verlangen diesen Wert in `If-Match`. Rechte und Sichtbarkeit prüft [TicketWorkflow].
 */
@RestController
@RequestMapping("/api/v1/projects/{key}/work-items/{number}/workflow", produces = [MediaType.APPLICATION_JSON_VALUE])
class TicketWorkflowController(
    private val scope: WorkflowScope,
    private val tickets: TicketWorkflow,
) {
    @TokenAccess("view")
    @GetMapping
    fun state(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
    ): ResponseEntity<TicketWorkflowResponse> {
        val (actor, projectId) = scope.visible(key)
        return answer(tickets.state(actor, projectId, number.value))
    }

    @TokenAccess("transition")
    @PostMapping("/transitions")
    fun fire(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody node: JsonNode,
    ): ResponseEntity<TicketWorkflowResponse> {
        val (actor, projectId) = scope.visible(key)
        return answer(tickets.fire(actor, projectId, number.value, expectedRevision(ifMatch), firedTransition(node)))
    }

    /** `{}` führt in den letzten Status vor dem Abschluss, `{"targetStatus": "open"}` in den genannten. */
    @TokenAccess("transition")
    @PostMapping("/reopen")
    fun reopen(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody node: JsonNode,
    ): ResponseEntity<TicketWorkflowResponse> {
        val (actor, projectId) = scope.visible(key)
        return answer(tickets.reopen(actor, projectId, number.value, expectedRevision(ifMatch), reopenTarget(node)))
    }

    private fun answer(state: TicketState): ResponseEntity<TicketWorkflowResponse> =
        ResponseEntity.ok().eTag(etag(state.revision)).body(TicketWorkflowResponse.of(state))
}
