package org.protrack.workflow.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.PlainId
import org.protrack.common.http.UnreadBody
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
    @ApiDoc("Globale Workflows")
    @ApiErrors()
    @GetMapping("/workflows")
    fun list(): List<WorkflowResponse> = workflows.global().map(WorkflowResponse::of)

    @ApiDoc("Globalen Workflow anlegen", status = 201, etag = true)
    @ApiErrors("workflow.keyTaken", "workflow.keyInvalid", "workflow.nameInvalid", "workflow.modelInvalid")
    @PostMapping("/workflows")
    fun create(
        @RequestBody body: UnreadBody<NewWorkflowBody>,
    ): ResponseEntity<WorkflowResponse> = workflowAnswer(workflows.create(scope.actor(), null, newWorkflow(body)), HttpStatus.CREATED)

    @ApiDoc("Ein globaler Workflow", etag = true)
    @ApiErrors("workflow.notFound")
    @GetMapping("/workflows/{id}")
    fun get(
        @PathVariable id: PlainId,
    ): ResponseEntity<WorkflowResponse> = workflowAnswer(workflows.find(null, id.value, withUsage = true))

    @ApiDoc("Neue Version eines globalen Workflows speichern", etag = true)
    @ApiErrors(
        "workflow.notFound",
        "workflow.revisionConflict",
        "workflow.endStatusChanged",
        "workflow.keyInvalid",
        "workflow.nameInvalid",
        "workflow.modelInvalid",
    )
    @PutMapping("/workflows/{id}")
    fun save(
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody body: UnreadBody<WorkflowChangeBody>,
    ): ResponseEntity<WorkflowResponse> =
        workflowAnswer(workflows.save(scope.actor(), null, id.value, expectedRevision(ifMatch), workflowDraft(body)))

    @ApiDoc("Globalen Workflow löschen")
    @ApiErrors("workflow.notFound", "workflow.fixed", "workflow.inUse")
    @DeleteMapping("/workflows/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: PlainId,
    ) = workflows.delete(scope.actor(), null, id.value)

    @ApiDoc("Vorlagen für Workflows")
    @ApiErrors()
    @GetMapping("/workflow-templates")
    fun templates(): List<WorkflowTemplateResponse> = WorkflowTemplates.all.map(WorkflowTemplateResponse::of)

    @ApiDoc("Welcher Workflow für welchen globalen Typ gilt")
    @ApiErrors()
    @GetMapping("/workflow-bindings")
    fun bindings(): List<WorkflowBindingResponse> = workflows.bindings(null, withUsage = false).map(WorkflowBindingResponse::of)

    @ApiDoc("Globalen Typ an einen Workflow binden")
    @ApiErrors("type.notFound", "workflow.notFound", "workflow.scopeInvalid", "workflow.modelInvalid")
    @PutMapping("/workflow-bindings/{typeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun bind(
        @PathVariable typeId: PlainId,
        @RequestBody body: UnreadBody<WorkflowBindingBody>,
    ) = workflows.bind(scope.actor(), null, typeId.value, boundDefinition(body))

    @ApiDoc("Bindung eines globalen Typs lösen")
    @ApiErrors("type.notFound", "workflow.notFound")
    @DeleteMapping("/workflow-bindings/{typeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unbind(
        @PathVariable typeId: PlainId,
    ) = workflows.unbind(scope.actor(), null, typeId.value)

    /** Der Editor braucht auch frühere Status: Wer deren Schlüssel neu vergibt, benennt sie für Tickets um, die noch darin stehen. */
    @ApiDoc("Status aller globalen Workflows, auch frühere")
    @ApiErrors()
    @GetMapping("/workflow-statuses")
    fun statuses(): List<WorkflowStatusResponse> = workflows.globalStatuses().map(WorkflowStatusResponse::of)
}
