package org.protrack.workflow.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.PlainNumber
import org.protrack.common.http.TokenAccess
import org.protrack.common.http.UnreadBody
import org.protrack.common.http.etag
import org.protrack.common.http.expectedRevision
import org.protrack.platform.Idempotency
import org.protrack.platform.PostRequest
import org.protrack.workflow.TicketState
import org.protrack.workflow.TicketWorkflow
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * Status eines Tickets, seine Übergänge und das Wiedereröffnen (Spec S1-3 6.3, 6.5, 7.4). Jede Antwort trägt `ETag: "<revision>"` des
 * Ablaufs, nicht des Tickets; beide `POST` verlangen diesen Wert in `If-Match`. Sie sind wiederholbar mit `Idempotency-Key`, für Tokens
 * Pflicht ([Idempotency]). Rechte und Sichtbarkeit prüft [TicketWorkflow].
 */
@RestController
@RequestMapping("/api/v1/projects/{key}/work-items/{number}/workflow", produces = [MediaType.APPLICATION_JSON_VALUE])
class TicketWorkflowController(
    private val scope: WorkflowScope,
    private val tickets: TicketWorkflow,
    private val idempotency: Idempotency,
) {
    @ApiDoc(
        "Status eines Tickets und seine Übergänge",
        description = "`ETag` ist hier die Revision des Ablaufs, nicht die des Tickets.",
        etag = true,
    )
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping
    fun state(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
    ): ResponseEntity<TicketWorkflowResponse> {
        val (actor, projectId) = scope.visible(key)
        return answer(tickets.state(actor, projectId, number.value))
    }

    @ApiDoc(
        "Übergang ausführen",
        description = "`If-Match` ist die Revision des Ablaufs, nicht die des Tickets.",
        etag = true,
        repeatable = true,
    )
    @ApiErrors(
        "auth.forbidden",
        "workflow.stateConflict",
        "workflow.transitionUnknown",
        "workflow.transitionNotFromStatus",
        "workflow.conditionNotMet",
    )
    @TokenAccess("transition")
    @PostMapping("/transitions")
    fun fire(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestHeader headers: HttpHeaders,
        @RequestBody body: UnreadBody<TransitionCallBody>,
    ): ResponseEntity<TicketWorkflowResponse> =
        change(key, number.value, "transitions", headers, body) { (actor, projectId) ->
            tickets.fire(actor, projectId, number.value, expectedRevision(ifMatch), firedTransition(body))
        }

    /** `{}` führt in den letzten Status vor dem Abschluss, `{"targetStatus": "open"}` in den genannten. */
    @ApiDoc(
        "Abgeschlossenes Ticket wieder öffnen",
        description = "`If-Match` ist die Revision des Ablaufs, nicht die des Tickets.",
        etag = true,
        repeatable = true,
    )
    @ApiErrors(
        "auth.forbidden",
        "workflow.stateConflict",
        "workflow.notClosed",
        "workflow.targetStatusRequired",
        "workflow.targetStatusInvalid",
    )
    @TokenAccess("transition")
    @PostMapping("/reopen")
    fun reopen(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestHeader headers: HttpHeaders,
        @RequestBody body: UnreadBody<ReopenBody>,
    ): ResponseEntity<TicketWorkflowResponse> =
        change(key, number.value, "reopen", headers, body) { (actor, projectId) ->
            tickets.reopen(actor, projectId, number.value, expectedRevision(ifMatch), reopenTarget(body))
        }

    /** Das Ergebnis ist der Ablauf des Tickets im Pfad; eine Wiederholung zeigt seinen heutigen Stand. */
    private fun change(
        key: String,
        number: Long,
        name: String,
        headers: HttpHeaders,
        body: UnreadBody<*>,
        perform: (WorkflowScope.InProject) -> TicketState,
    ): ResponseEntity<TicketWorkflowResponse> {
        val project = scope.visible(key)
        return idempotency
            .post(
                PostRequest(project.actor, project.projectId, "/work-items/$number/workflow/$name", headers, body.node),
                HttpStatus.OK,
                perform = { perform(project) },
                reference = { "$number" },
                reread = { tickets.state(project.actor, project.projectId, it.toLong()) },
            ).answer { state, _ -> answer(state) }
    }

    private fun answer(state: TicketState): ResponseEntity<TicketWorkflowResponse> =
        ResponseEntity.ok().eTag(etag(state.revision)).body(TicketWorkflowResponse.of(state))
}
