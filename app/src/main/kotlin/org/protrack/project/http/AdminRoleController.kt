package org.protrack.project.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.project.Role
import org.protrack.project.Roles
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

data class CreateRoleRequest(
    val key: String,
    val name: String,
)

/** Globale Rollen verwalten; den Zugriff nur für Administratoren regelt die Sicherheitskonfiguration im Modul `web`. */
@RestController
@RequestMapping("/api/v1/admin/roles")
class AdminRoleController(
    private val roles: Roles,
) {
    @ApiDoc("Rollen")
    @ApiErrors()
    @GetMapping
    fun list(): List<Role> = roles.list()

    @ApiDoc("Rolle anlegen")
    @ApiErrors("role.keyInvalid", "role.keyTaken")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @RequestBody body: CreateRoleRequest,
    ): Role = roles.create(body.key, requireText(body.name))

    @ApiDoc("Rolle umbenennen")
    @ApiErrors("role.notFound")
    @PatchMapping("/{id}")
    fun rename(
        @PathVariable id: UUID,
        @RequestBody body: RenameRequest,
    ): Role = roles.rename(id, requireText(body.name))

    @ApiDoc("Rolle löschen")
    @ApiErrors("role.notFound", "role.inUse")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: UUID,
    ) = roles.delete(id)
}
