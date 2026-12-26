package org.protrack.project.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.UnreadBody
import org.protrack.project.PermissionSchemes
import org.protrack.project.ProjectException
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

data class CreatePermissionSchemeRequest(
    val key: String,
    val name: String,
)

/** Rechteschemata und ihre Rechte je Rolle verwalten (nur Administratoren, Modul `web`). */
@RestController
@RequestMapping("/api/v1/admin/permission-schemes")
class AdminPermissionSchemeController(
    private val schemes: PermissionSchemes,
) {
    @ApiDoc("Rechteschemata")
    @ApiErrors()
    @GetMapping
    fun list(): List<PermissionSchemeResponse> = schemes.list().map(PermissionSchemeResponse::of)

    @ApiDoc("Rechteschema anlegen")
    @ApiErrors("scheme.keyInvalid", "scheme.keyTaken")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @RequestBody body: CreatePermissionSchemeRequest,
    ): PermissionSchemeResponse = PermissionSchemeResponse.of(schemes.create(body.key, requireText(body.name)))

    @ApiDoc("Rechteschema ändern", description = "Ein fehlendes Feld bleibt, wie es ist.")
    @ApiErrors("scheme.notFound")
    @PatchMapping("/{id}")
    fun update(
        @PathVariable id: UUID,
        @RequestBody unread: UnreadBody<PermissionSchemeChangeBody>,
    ): PermissionSchemeResponse {
        val body = unread.read(PermissionSchemeChangeBody)
        val name = body[PermissionSchemeChangeBody.name]?.let(::requireText)
        val mode = body[PermissionSchemeChangeBody.agentLimitDefault]
        val current = schemes.find(id) ?: throw ProjectException("scheme.notFound", 404)
        return PermissionSchemeResponse.of(schemes.update(id, name ?: current.name, mode ?: current.agentLimitDefault))
    }

    /** Ersetzt die Aktionen der Rolle; eine leere Liste entfernt die Rolle aus dem Schema. */
    @ApiDoc("Aktionen einer Rolle ersetzen", description = "Eine leere Liste entfernt die Rolle aus dem Schema.")
    @ApiErrors("scheme.notFound", "role.notFound")
    @PutMapping("/{id}/grants/{roleId}")
    fun setGrants(
        @PathVariable id: UUID,
        @PathVariable roleId: UUID,
        @RequestBody body: GrantsRequest,
    ): PermissionSchemeResponse = PermissionSchemeResponse.of(schemes.setGrants(id, roleId, actions(body.actions)))

    @ApiDoc("Rechteschema löschen")
    @ApiErrors("scheme.notFound", "scheme.inUse")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: UUID,
    ) = schemes.delete(id)
}
