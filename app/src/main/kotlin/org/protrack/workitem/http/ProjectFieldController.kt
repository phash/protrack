package org.protrack.workitem.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.PlainId
import org.protrack.common.http.TokenAccess
import org.protrack.common.http.UnreadBody
import org.protrack.common.http.expectedRevision
import org.protrack.workitem.Fields
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/**
 * Felder eines Projekts und ihre Bindung an Typen (Spec S1-2b 6.3), mit denselben Rechten wie bei Typen
 * ([ProjectWorkItemTypeController]): lesen mit „ansehen“, einschließlich der globalen Felder; ändern mit „verwalten“ oder
 * Admin-Kennzeichen und nur die eigenen.
 *
 * Antworten mit einem Feld tragen `ETag: "<revision>"`. `PATCH` und `PUT …/options` verlangen diesen Wert in `If-Match` und
 * setzen den vollständigen neuen Stand. Löschen braucht ihn nicht: Es geht nur, solange nichts das Feld benutzt.
 */
@RestController
@RequestMapping("/api/v1/projects/{key}", produces = [MediaType.APPLICATION_JSON_VALUE])
class ProjectFieldController(
    private val scope: ProjectScope,
    private val fields: Fields,
) {
    @ApiDoc("Felder im Projekt, auch die globalen")
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping("/fields")
    fun list(
        @PathVariable key: String,
    ): List<FieldResponse> {
        val (projectId, canManage) = scope.readableTypes(key)
        return fields.usableIn(projectId, withUsage = canManage).map(FieldResponse::of)
    }

    @ApiDoc("Feld des Projekts anlegen", status = 201, etag = true)
    @ApiErrors("auth.forbidden", "field.keyInvalid", "field.keyTaken", "field.nameInvalid", "field.validationInvalid")
    @PostMapping("/fields")
    fun create(
        @PathVariable key: String,
        @RequestBody body: UnreadBody<NewFieldBody>,
    ): ResponseEntity<FieldResponse> {
        val projectId = scope.manageableTypes(key)
        return fieldAnswer(fields.create(projectId, fieldDraft(body)), HttpStatus.CREATED)
    }

    @ApiDoc("Ein im Projekt nutzbares Feld", etag = true)
    @ApiErrors("field.notFound")
    @GetMapping("/fields/{id}")
    fun get(
        @PathVariable key: String,
        @PathVariable id: PlainId,
    ): ResponseEntity<FieldResponse> {
        val (projectId, canManage) = scope.readableTypes(key)
        return fieldAnswer(fields.find(projectId, id.value, withUsage = canManage))
    }

    @ApiDoc("Name und Prüfung eines Projektfelds setzen", etag = true)
    @ApiErrors("auth.forbidden", "field.notFound", "field.revisionConflict", "field.nameInvalid", "field.validationInvalid")
    @PatchMapping("/fields/{id}")
    fun update(
        @PathVariable key: String,
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody body: UnreadBody<FieldChangeBody>,
    ): ResponseEntity<FieldResponse> {
        val projectId = scope.manageableTypes(key)
        return fieldAnswer(fields.update(projectId, id.value, expectedRevision(ifMatch), fieldChange(body)))
    }

    @ApiDoc("Feld des Projekts löschen")
    @ApiErrors("auth.forbidden", "field.notFound", "field.inUse")
    @DeleteMapping("/fields/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable key: String,
        @PathVariable id: PlainId,
    ) = fields.delete(scope.manageableTypes(key), id.value)

    /** Vollständige Liste in der gewünschten Reihenfolge; ein Eintrag ohne `id` ist neu, ein fehlender wird gelöscht. */
    @ApiDoc("Auswahlwerte eines Projektfelds setzen", etag = true)
    @ApiErrors(
        "auth.forbidden",
        "field.notFound",
        "field.revisionConflict",
        "field.optionInvalid",
        "field.optionInUse",
        "field.limitReached",
    )
    @PutMapping("/fields/{id}/options")
    fun setOptions(
        @PathVariable key: String,
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody body: UnreadBody<OptionsBody>,
    ): ResponseEntity<FieldResponse> {
        val projectId = scope.manageableTypes(key)
        return fieldAnswer(fields.setOptions(projectId, id.value, expectedRevision(ifMatch), optionDrafts(body)))
    }

    @ApiDoc("Felder an einem Typ im Projekt")
    @ApiErrors("type.notFound")
    @TokenAccess("view")
    @GetMapping("/work-item-types/{typeId}/fields")
    fun bindings(
        @PathVariable key: String,
        @PathVariable typeId: PlainId,
    ): List<FieldBindingResponse> {
        val (projectId, _) = scope.readableTypes(key)
        return fields.bindings(projectId, typeId.value).map(FieldBindingResponse::of)
    }

    @ApiDoc("Feld im Projekt an einen Typ binden")
    @ApiErrors("auth.forbidden", "type.notFound", "field.notFound", "field.valueInvalid", "field.limitReached")
    @PutMapping("/work-item-types/{typeId}/fields/{fieldId}")
    fun bind(
        @PathVariable key: String,
        @PathVariable typeId: PlainId,
        @PathVariable fieldId: PlainId,
        @RequestBody body: UnreadBody<BindingBody>,
    ): FieldBindingResponse {
        val projectId = scope.manageableTypes(key)
        val (required, defaultValue, position) = bindingBody(body)
        return FieldBindingResponse.of(fields.bind(projectId, typeId.value, fieldId.value, required, defaultValue, position))
    }

    @ApiDoc("Feld im Projekt von einem Typ lösen")
    @ApiErrors("auth.forbidden", "type.notFound", "field.notFound")
    @DeleteMapping("/work-item-types/{typeId}/fields/{fieldId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unbind(
        @PathVariable key: String,
        @PathVariable typeId: PlainId,
        @PathVariable fieldId: PlainId,
    ) = fields.unbind(scope.manageableTypes(key), typeId.value, fieldId.value)
}
