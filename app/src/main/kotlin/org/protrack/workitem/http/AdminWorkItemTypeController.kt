package org.protrack.workitem.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.PlainId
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

/** Globale Typen verwalten (nur Administratoren, Modul `web`). `PATCH` setzt den vollständigen neuen Stand. */
@RestController
@RequestMapping("/api/v1/admin/work-item-types", produces = [MediaType.APPLICATION_JSON_VALUE])
class AdminWorkItemTypeController(
    private val types: WorkItemTypes,
) {
    @ApiDoc("Globale Typen")
    @ApiErrors()
    @GetMapping
    fun list(): List<WorkItemTypeResponse> = types.global().map(WorkItemTypeResponse::of)

    @ApiDoc("Globalen Typ anlegen")
    @ApiErrors(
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
        @RequestBody body: UnreadBody<NewTypeBody>,
    ): WorkItemTypeResponse = WorkItemTypeResponse.of(types.create(null, typeDraft(body)))

    @ApiDoc("Globalen Typ ändern", description = "Der Körper ist der vollständige neue Stand.")
    @ApiErrors(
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
        @PathVariable id: PlainId,
        @RequestBody body: UnreadBody<TypeChangeBody>,
    ): WorkItemTypeResponse = WorkItemTypeResponse.of(types.update(null, id.value, typeChange(body)))

    @ApiDoc("Globalen Typ löschen")
    @ApiErrors("type.notFound", "type.fixed", "type.inUse", "type.usedAsParent")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: PlainId,
    ) = types.delete(null, id.value)
}
