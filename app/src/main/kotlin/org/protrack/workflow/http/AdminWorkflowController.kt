package org.protrack.workflow.http

import org.protrack.common.http.PlainId
import org.protrack.common.http.expectedRevision
import org.protrack.workflow.WorkflowTemplates
import org.protrack.workflow.Workflows
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode

/**
 * Globale Workflows und ihre Bindung an globale Typen (nur Administratoren, Modul `web`). Kopfzeilen und Körper wie bei
 * [ProjectWorkflowController].
 */
@RestController
@RequestMapping("/api/v1/admin", produces = [MediaType.APPLICATION_JSON_VALUE])
class AdminWorkflowController(
    private val scope: WorkflowScope,
    private val workflows: Workflows,
) {
    @GetMapping("/workflows")
    fun list(): List<WorkflowResponse> = workflows.global().map(WorkflowResponse::of)

    @PostMapping("/workflows")
    fun create(
        @RequestBody node: JsonNode,
    ): ResponseEntity<WorkflowResponse> = workflowAnswer(workflows.create(scope.actor(), null, newWorkflow(node)), HttpStatus.CREATED)

    @GetMapping("/workflows/{id}")
    fun get(
        @PathVariable id: PlainId,
    ): ResponseEntity<WorkflowResponse> = workflowAnswer(workflows.find(null, id.value, withUsage = true))

    @PutMapping("/workflows/{id}")
    fun save(
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody node: JsonNode,
    ): ResponseEntity<WorkflowResponse> =
        workflowAnswer(workflows.save(scope.actor(), null, id.value, expectedRevision(ifMatch), workflowDraft(node)))

    @DeleteMapping("/workflows/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: PlainId,
    ) = workflows.delete(scope.actor(), null, id.value)

    @GetMapping("/workflow-templates")
    fun templates(): List<WorkflowTemplateResponse> = WorkflowTemplates.all.map(WorkflowTemplateResponse::of)

    @GetMapping("/workflow-bindings")
    fun bindings(): List<WorkflowBindingResponse> = workflows.bindings(null, withUsage = false).map(WorkflowBindingResponse::of)

    @PutMapping("/workflow-bindings/{typeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun bind(
        @PathVariable typeId: PlainId,
        @RequestBody node: JsonNode,
    ) = workflows.bind(scope.actor(), null, typeId.value, boundDefinition(node))

    @DeleteMapping("/workflow-bindings/{typeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unbind(
        @PathVariable typeId: PlainId,
    ) = workflows.unbind(scope.actor(), null, typeId.value)

    /** Der Editor braucht auch frühere Status: Wer deren Schlüssel neu vergibt, benennt sie für Tickets um, die noch darin stehen. */
    @GetMapping("/workflow-statuses")
    fun statuses(): List<WorkflowStatusResponse> = workflows.globalStatuses().map(WorkflowStatusResponse::of)
}
