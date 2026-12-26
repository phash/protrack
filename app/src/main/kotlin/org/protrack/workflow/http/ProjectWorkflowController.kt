package org.protrack.workflow.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.PlainId
import org.protrack.common.http.TokenAccess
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
 * Workflows eines Projekts und ihre Bindung an Typen (Spec S1-3 6.6, 7.4): lesen mit „ansehen“, einschließlich der globalen; ändern mit
 * „Workflow deployen“ und nur die eigenen. Ob ein Workflow genutzt ist und wie viele Tickets auf einem anderen laufen, steht nur für
 * den da, der deployen darf: Es zählt auch unsichtbare Tickets.
 *
 * Antworten mit einem Workflow tragen `ETag: "<revision>"`. `PUT` verlangt diesen Wert in `If-Match` und setzt den vollständigen neuen
 * Stand. Löschen braucht ihn nicht: Es geht nur, solange nichts den Workflow benutzt.
 */
@RestController
@RequestMapping("/api/v1/projects/{key}", produces = [MediaType.APPLICATION_JSON_VALUE])
class ProjectWorkflowController(
    private val scope: WorkflowScope,
    private val workflows: Workflows,
) {
    @ApiDoc("Workflows im Projekt, auch die globalen")
    @ApiErrors()
    @GetMapping("/workflows")
    fun list(
        @PathVariable key: String,
    ): List<WorkflowResponse> {
        val project = scope.visible(key)
        return workflows.usableIn(project.projectId, withUsage = scope.canDeploy(project)).map(WorkflowResponse::of)
    }

    @ApiDoc("Workflow des Projekts anlegen", status = 201, etag = true)
    @ApiErrors("auth.forbidden", "workflow.keyTaken", "workflow.keyInvalid", "workflow.nameInvalid", "workflow.modelInvalid")
    @PostMapping("/workflows")
    fun create(
        @PathVariable key: String,
        @RequestBody body: UnreadBody<NewWorkflowBody>,
    ): ResponseEntity<WorkflowResponse> {
        val (actor, projectId) = scope.deployable(key)
        return workflowAnswer(workflows.create(actor, projectId, newWorkflow(body)), HttpStatus.CREATED)
    }

    @ApiDoc("Ein im Projekt nutzbarer Workflow", etag = true)
    @ApiErrors("workflow.notFound")
    @GetMapping("/workflows/{id}")
    fun get(
        @PathVariable key: String,
        @PathVariable id: PlainId,
    ): ResponseEntity<WorkflowResponse> {
        val project = scope.visible(key)
        return workflowAnswer(workflows.find(project.projectId, id.value, withUsage = scope.canDeploy(project)))
    }

    @ApiDoc("Neue Version eines Projektworkflows speichern", etag = true)
    @ApiErrors(
        "auth.forbidden",
        "workflow.notFound",
        "workflow.revisionConflict",
        "workflow.endStatusChanged",
        "workflow.keyInvalid",
        "workflow.nameInvalid",
        "workflow.modelInvalid",
    )
    @PutMapping("/workflows/{id}")
    fun save(
        @PathVariable key: String,
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody body: UnreadBody<WorkflowChangeBody>,
    ): ResponseEntity<WorkflowResponse> {
        val (actor, projectId) = scope.deployable(key)
        return workflowAnswer(workflows.save(actor, projectId, id.value, expectedRevision(ifMatch), workflowDraft(body)))
    }

    @ApiDoc("Workflow des Projekts löschen")
    @ApiErrors("auth.forbidden", "workflow.notFound", "workflow.fixed", "workflow.inUse")
    @DeleteMapping("/workflows/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable key: String,
        @PathVariable id: PlainId,
    ) {
        val (actor, projectId) = scope.deployable(key)
        workflows.delete(actor, projectId, id.value)
    }

    @ApiDoc("Vorlagen für Workflows")
    @ApiErrors()
    @GetMapping("/workflow-templates")
    fun templates(
        @PathVariable key: String,
    ): List<WorkflowTemplateResponse> {
        scope.visible(key)
        return WorkflowTemplates.all.map(WorkflowTemplateResponse::of)
    }

    /** Was für jeden im Projekt nutzbaren Typ gilt, auch ohne eigene Bindung. */
    @ApiDoc("Welcher Workflow für welchen Typ im Projekt gilt")
    @ApiErrors()
    @GetMapping("/workflow-bindings")
    fun bindings(
        @PathVariable key: String,
    ): List<WorkflowBindingResponse> {
        val project = scope.visible(key)
        return workflows.bindings(project.projectId, withUsage = scope.canDeploy(project)).map(WorkflowBindingResponse::of)
    }

    @ApiDoc("Typ im Projekt an einen Workflow binden")
    @ApiErrors("auth.forbidden", "type.notFound", "workflow.notFound", "workflow.scopeInvalid", "workflow.modelInvalid")
    @PutMapping("/workflow-bindings/{typeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun bind(
        @PathVariable key: String,
        @PathVariable typeId: PlainId,
        @RequestBody body: UnreadBody<WorkflowBindingBody>,
    ) {
        val (actor, projectId) = scope.deployable(key)
        workflows.bind(actor, projectId, typeId.value, boundDefinition(body))
    }

    @ApiDoc("Bindung eines Typs im Projekt lösen")
    @ApiErrors("auth.forbidden", "type.notFound", "workflow.notFound")
    @DeleteMapping("/workflow-bindings/{typeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unbind(
        @PathVariable key: String,
        @PathVariable typeId: PlainId,
    ) {
        val (actor, projectId) = scope.deployable(key)
        workflows.unbind(actor, projectId, typeId.value)
    }

    /** Alle Status aller im Projekt nutzbaren Workflows, auch frühere; Grundlage für Filter, Board und Anzeige. */
    @ApiDoc("Status aller im Projekt nutzbaren Workflows, auch frühere")
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping("/workflow-statuses")
    fun statuses(
        @PathVariable key: String,
    ): List<WorkflowStatusResponse> {
        val (actor, projectId) = scope.visible(key)
        return workflows.statuses(actor, projectId).map(WorkflowStatusResponse::of)
    }

    /** Auswahl für `hasRole`; `GET …/roles` nennt nur Rollen mit Rechten im Schema des Projekts, Bedingungen kennen alle. */
    @ApiDoc("Rollen, die Bedingungen nennen dürfen")
    @ApiErrors()
    @GetMapping("/workflow-roles")
    fun roles(
        @PathVariable key: String,
    ): List<WorkflowRoleResponse> {
        scope.visible(key)
        return workflows.conditionRoles().map(WorkflowRoleResponse::of)
    }
}
