package org.protrack.workitem.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.PlainId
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
 * Globale Felder und ihre Bindung an globale Typen verwalten (nur Administratoren, Modul `web`). Kopfzeilen und Körper wie bei
 * [ProjectFieldController].
 */
@RestController
@RequestMapping("/api/v1/admin", produces = [MediaType.APPLICATION_JSON_VALUE])
class AdminFieldController(
    private val fields: Fields,
) {
    @ApiDoc("Globale Felder")
    @ApiErrors()
    @GetMapping("/fields")
    fun list(): List<FieldResponse> = fields.global().map(FieldResponse::of)

    @ApiDoc("Globales Feld anlegen", status = 201, etag = true)
    @ApiErrors("field.keyInvalid", "field.keyTaken", "field.nameInvalid", "field.validationInvalid")
    @PostMapping("/fields")
    fun create(
        @RequestBody body: UnreadBody<NewFieldBody>,
    ): ResponseEntity<FieldResponse> = fieldAnswer(fields.create(null, fieldDraft(body)), HttpStatus.CREATED)

    @ApiDoc("Ein globales Feld", etag = true)
    @ApiErrors("field.notFound")
    @GetMapping("/fields/{id}")
    fun get(
        @PathVariable id: PlainId,
    ): ResponseEntity<FieldResponse> = fieldAnswer(fields.find(null, id.value, withUsage = true))

    @ApiDoc("Name und Prüfung eines globalen Felds setzen", etag = true)
    @ApiErrors("field.notFound", "field.revisionConflict", "field.nameInvalid", "field.validationInvalid")
    @PatchMapping("/fields/{id}")
    fun update(
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody body: UnreadBody<FieldChangeBody>,
    ): ResponseEntity<FieldResponse> = fieldAnswer(fields.update(null, id.value, expectedRevision(ifMatch), fieldChange(body)))

    @ApiDoc("Globales Feld löschen")
    @ApiErrors("field.notFound", "field.inUse")
    @DeleteMapping("/fields/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: PlainId,
    ) = fields.delete(null, id.value)

    @ApiDoc("Auswahlwerte eines globalen Felds setzen", etag = true)
    @ApiErrors("field.notFound", "field.revisionConflict", "field.optionInvalid", "field.optionInUse", "field.limitReached")
    @PutMapping("/fields/{id}/options")
    fun setOptions(
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody body: UnreadBody<OptionsBody>,
    ): ResponseEntity<FieldResponse> = fieldAnswer(fields.setOptions(null, id.value, expectedRevision(ifMatch), optionDrafts(body)))

    @ApiDoc("Felder an einem globalen Typ")
    @ApiErrors("type.notFound")
    @GetMapping("/work-item-types/{typeId}/fields")
    fun bindings(
        @PathVariable typeId: PlainId,
    ): List<FieldBindingResponse> = fields.bindings(null, typeId.value).map(FieldBindingResponse::of)

    @ApiDoc("Globales Feld an einen globalen Typ binden")
    @ApiErrors("type.notFound", "field.notFound", "field.valueInvalid", "field.limitReached")
    @PutMapping("/work-item-types/{typeId}/fields/{fieldId}")
    fun bind(
        @PathVariable typeId: PlainId,
        @PathVariable fieldId: PlainId,
        @RequestBody body: UnreadBody<BindingBody>,
    ): FieldBindingResponse {
        val (required, defaultValue, position) = bindingBody(body)
        return FieldBindingResponse.of(fields.bind(null, typeId.value, fieldId.value, required, defaultValue, position))
    }

    @ApiDoc("Globales Feld von einem Typ lösen")
    @ApiErrors("type.notFound", "field.notFound")
    @DeleteMapping("/work-item-types/{typeId}/fields/{fieldId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unbind(
        @PathVariable typeId: PlainId,
        @PathVariable fieldId: PlainId,
    ) = fields.unbind(null, typeId.value, fieldId.value)
}
