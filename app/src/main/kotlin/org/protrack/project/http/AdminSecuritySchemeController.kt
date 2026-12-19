package org.protrack.project.http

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
    @GetMapping
    fun list(): List<SecurityScheme> = schemes.list()

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @RequestBody body: CreateSecuritySchemeRequest,
    ): SecurityScheme {
        val name = requireText(body.name)
        return schemes.create(body.key, name, body.firstLevelKey, requireText(body.firstLevelName))
    }

    @PatchMapping("/{id}")
    fun rename(
        @PathVariable id: UUID,
        @RequestBody body: RenameRequest,
    ): SecurityScheme = schemes.rename(id, requireText(body.name))

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: UUID,
    ) = schemes.delete(id)

    @PostMapping("/{id}/levels")
    @ResponseStatus(HttpStatus.CREATED)
    fun addLevel(
        @PathVariable id: UUID,
        @RequestBody body: AddLevelRequest,
    ): SecurityScheme = schemes.addLevel(id, body.key, requireText(body.name), body.afterLevelId)

    @PatchMapping("/{id}/levels/{levelId}")
    fun renameLevel(
        @PathVariable id: UUID,
        @PathVariable levelId: UUID,
        @RequestBody body: RenameRequest,
    ): SecurityScheme = schemes.renameLevel(id, levelId, requireText(body.name))

    @DeleteMapping("/{id}/levels/{levelId}")
    fun deleteLevel(
        @PathVariable id: UUID,
        @PathVariable levelId: UUID,
    ): SecurityScheme = schemes.deleteLevel(id, levelId)

    @PutMapping("/{id}/clearances/{roleId}")
    fun setClearance(
        @PathVariable id: UUID,
        @PathVariable roleId: UUID,
        @RequestBody body: ClearanceRequest,
    ): SecurityScheme = schemes.setClearance(id, roleId, body.levelId)
}
