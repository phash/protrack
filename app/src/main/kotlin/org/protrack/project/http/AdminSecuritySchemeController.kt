package org.protrack.project.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.project.SecurityScheme
import org.protrack.project.SecuritySchemes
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

/** Ein neues Schema hat genau eine Stufe (Rang 0). */
data class CreateSecuritySchemeRequest(
    val key: String,
    val name: String,
    val firstLevelKey: String,
    val firstLevelName: String,
)

data class AddLevelRequest(
    val key: String,
    val name: String,
    val afterLevelId: UUID,
)

/** [levelId] null löscht die Freigabe; die Rolle sieht dann genau Rang 0. */
data class ClearanceRequest(
    val levelId: UUID? = null,
)

/** Sichtbarkeitsschemata mit Stufen und Freigaben verwalten (nur Administratoren, Modul `web`). */
@RestController
@RequestMapping("/api/v1/admin/security-schemes")
class AdminSecuritySchemeController(
    private val schemes: SecuritySchemes,
) {
    @ApiDoc("Sichtbarkeitsschemata")
    @ApiErrors()
    @GetMapping
    fun list(): List<SecurityScheme> = schemes.list()

    @ApiDoc("Sichtbarkeitsschema mit seiner ersten Stufe anlegen")
    @ApiErrors("scheme.keyInvalid", "scheme.keyTaken", "level.keyInvalid")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @RequestBody body: CreateSecuritySchemeRequest,
    ): SecurityScheme {
        val name = requireText(body.name)
        return schemes.create(body.key, name, body.firstLevelKey, requireText(body.firstLevelName))
    }

    @ApiDoc("Sichtbarkeitsschema umbenennen")
    @ApiErrors("scheme.notFound")
    @PatchMapping("/{id}")
    fun rename(
        @PathVariable id: UUID,
        @RequestBody body: RenameRequest,
    ): SecurityScheme = schemes.rename(id, requireText(body.name))

    @ApiDoc("Sichtbarkeitsschema löschen")
    @ApiErrors("scheme.notFound", "scheme.inUse")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: UUID,
    ) = schemes.delete(id)

    @ApiDoc("Stufe nach einer anderen einfügen")
    @ApiErrors("scheme.notFound", "level.notFound", "level.keyInvalid", "level.keyTaken")
    @PostMapping("/{id}/levels")
    @ResponseStatus(HttpStatus.CREATED)
    fun addLevel(
        @PathVariable id: UUID,
        @RequestBody body: AddLevelRequest,
    ): SecurityScheme = schemes.addLevel(id, body.key, requireText(body.name), body.afterLevelId)

    @ApiDoc("Stufe umbenennen")
    @ApiErrors("scheme.notFound", "level.notFound")
    @PatchMapping("/{id}/levels/{levelId}")
    fun renameLevel(
        @PathVariable id: UUID,
        @PathVariable levelId: UUID,
        @RequestBody body: RenameRequest,
    ): SecurityScheme = schemes.renameLevel(id, levelId, requireText(body.name))

    @ApiDoc("Stufe löschen")
    @ApiErrors("scheme.notFound", "level.notFound", "level.firstFixed", "level.inUse")
    @DeleteMapping("/{id}/levels/{levelId}")
    fun deleteLevel(
        @PathVariable id: UUID,
        @PathVariable levelId: UUID,
    ): SecurityScheme = schemes.deleteLevel(id, levelId)

    @ApiDoc("Freigabe einer Rolle setzen", description = "`levelId: null` löscht sie; die Rolle sieht dann genau Rang 0.")
    @ApiErrors("scheme.notFound", "level.notFound", "role.notFound")
    @PutMapping("/{id}/clearances/{roleId}")
    fun setClearance(
        @PathVariable id: UUID,
        @PathVariable roleId: UUID,
        @RequestBody body: ClearanceRequest,
    ): SecurityScheme = schemes.setClearance(id, roleId, body.levelId)
}
