package org.protrack.workitem.http

import org.protrack.common.http.PlainId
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
import tools.jackson.databind.JsonNode

/**
 * Globale Felder und ihre Bindung an globale Typen verwalten (nur Administratoren, Modul `web`). Kopfzeilen und Körper wie bei
 * [ProjectFieldController].
 */
@RestController
@RequestMapping("/api/v1/admin", produces = [MediaType.APPLICATION_JSON_VALUE])
class AdminFieldController(
    private val fields: Fields,
) {
    @GetMapping("/fields")
    fun list(): List<FieldResponse> = fields.global().map(FieldResponse::of)

    @PostMapping("/fields")
    fun create(
        @RequestBody node: JsonNode,
    ): ResponseEntity<FieldResponse> = fieldAnswer(fields.create(null, fieldDraft(node)), HttpStatus.CREATED)

    @GetMapping("/fields/{id}")
    fun get(
        @PathVariable id: PlainId,
    ): ResponseEntity<FieldResponse> = fieldAnswer(fields.find(null, id.value, withUsage = true))

    @PatchMapping("/fields/{id}")
    fun update(
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody node: JsonNode,
    ): ResponseEntity<FieldResponse> = fieldAnswer(fields.update(null, id.value, expectedRevision(ifMatch), fieldChange(node)))

    @DeleteMapping("/fields/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: PlainId,
    ) = fields.delete(null, id.value)

    @PutMapping("/fields/{id}/options")
    fun setOptions(
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody node: JsonNode,
    ): ResponseEntity<FieldResponse> = fieldAnswer(fields.setOptions(null, id.value, expectedRevision(ifMatch), optionDrafts(node)))

    @GetMapping("/work-item-types/{typeId}/fields")
    fun bindings(
        @PathVariable typeId: PlainId,
    ): List<FieldBindingResponse> = fields.bindings(null, typeId.value).map(FieldBindingResponse::of)

    @PutMapping("/work-item-types/{typeId}/fields/{fieldId}")
    fun bind(
        @PathVariable typeId: PlainId,
        @PathVariable fieldId: PlainId,
        @RequestBody node: JsonNode,
    ): FieldBindingResponse {
        val (required, defaultValue, position) = bindingBody(node)
        return FieldBindingResponse.of(fields.bind(null, typeId.value, fieldId.value, required, defaultValue, position))
    }

    @DeleteMapping("/work-item-types/{typeId}/fields/{fieldId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unbind(
        @PathVariable typeId: PlainId,
        @PathVariable fieldId: PlainId,
    ) = fields.unbind(null, typeId.value, fieldId.value)
}
