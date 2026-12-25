package org.protrack.workitem.http

import org.protrack.common.http.PlainId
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
import tools.jackson.databind.JsonNode

/** Globale Typen verwalten (nur Administratoren, Modul `web`). `PATCH` setzt den vollständigen neuen Stand. */
@RestController
@RequestMapping("/api/v1/admin/work-item-types", produces = [MediaType.APPLICATION_JSON_VALUE])
class AdminWorkItemTypeController(
    private val types: WorkItemTypes,
) {
    @GetMapping
    fun list(): List<WorkItemTypeResponse> = types.global().map(WorkItemTypeResponse::of)

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @RequestBody node: JsonNode,
    ): WorkItemTypeResponse = WorkItemTypeResponse.of(types.create(null, typeDraft(node)))

    @PatchMapping("/{id}")
    fun update(
        @PathVariable id: PlainId,
        @RequestBody node: JsonNode,
    ): WorkItemTypeResponse = WorkItemTypeResponse.of(types.update(null, id.value, typeChange(node)))

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: PlainId,
    ) = types.delete(null, id.value)
}
