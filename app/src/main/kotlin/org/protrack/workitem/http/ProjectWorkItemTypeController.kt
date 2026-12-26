package org.protrack.workitem.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.PlainId
import org.protrack.common.http.TokenAccess
import org.protrack.common.http.UnreadBody
import org.protrack.workitem.WorkItemTypes
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/**
 * Typen eines Projekts (Spec S1-2a 7.5): lesen mit „ansehen“, einschließlich der globalen Typen; ändern mit „verwalten“ und nur
 * die eigenen. Der Administrator darf beides ohne Mitgliedschaft. Ob ein Typ genutzt ist, steht nur bei eigenen Typen und nur
 * für den, der sie verwalten darf, sonst null. `PATCH` setzt den vollständigen neuen Stand.
 */
@RestController
@RequestMapping("/api/v1/projects/{key}/work-item-types", produces = [MediaType.APPLICATION_JSON_VALUE])
class ProjectWorkItemTypeController(
    private val scope: ProjectScope,
    private val types: WorkItemTypes,
) {
    @ApiDoc("Typen im Projekt, auch die globalen")
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping
    fun list(
        @PathVariable key: String,
    ): List<WorkItemTypeResponse> {
        val (projectId, canManage) = scope.readableTypes(key)
        return types.usableIn(projectId).map { WorkItemTypeResponse.inProject(it, canManage) }
    }

    @ApiDoc("Typ des Projekts anlegen")
    @ApiErrors(
        "auth.forbidden",
        "type.keyInvalid",
        "type.keyTaken",
        "type.nameInvalid",
        "type.iconUnknown",
        "type.capabilitiesConflict",
        "type.parentInvalid",
    )
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @PathVariable key: String,
        @RequestBody body: UnreadBody<NewTypeBody>,
    ): WorkItemTypeResponse {
        val projectId = scope.manageableTypes(key)
        return WorkItemTypeResponse.of(types.create(projectId, typeDraft(body)))
    }

    @ApiDoc("Typ des Projekts ändern", description = "Der Körper ist der vollständige neue Stand.")
    @ApiErrors(
        "auth.forbidden",
        "type.notFound",
        "type.fixed",
        "type.inUse",
        "type.nameInvalid",
        "type.iconUnknown",
        "type.capabilitiesConflict",
        "type.parentInvalid",
    )
    @PatchMapping("/{id}")
    fun update(
        @PathVariable key: String,
        @PathVariable id: PlainId,
        @RequestBody body: UnreadBody<TypeChangeBody>,
    ): WorkItemTypeResponse {
        val projectId = scope.manageableTypes(key)
        return WorkItemTypeResponse.of(types.update(projectId, id.value, typeChange(body)))
    }

    @ApiDoc("Typ des Projekts löschen")
    @ApiErrors("auth.forbidden", "type.notFound", "type.fixed", "type.inUse", "type.usedAsParent")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable key: String,
        @PathVariable id: PlainId,
    ) = types.delete(scope.manageableTypes(key), id.value)
}
