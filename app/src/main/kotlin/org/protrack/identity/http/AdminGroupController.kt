package org.protrack.identity.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.identity.Group
import org.protrack.identity.Groups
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

data class CreateGroupRequest(
    val key: String,
    val name: String,
)

data class RenameGroupRequest(
    val name: String,
)

/** Gruppen und Mitgliedschaften verwalten; der Schlüssel einer Gruppe ist nach dem Anlegen unveränderlich. */
@RestController
@RequestMapping("/api/v1/admin/groups")
class AdminGroupController(
    private val groups: Groups,
) {
    @ApiDoc("Gruppen mit ihren Mitgliedern")
    @ApiErrors()
    @GetMapping
    fun list(): List<Group> = groups.list()

    @ApiDoc("Gruppe anlegen")
    @ApiErrors("group.keyInvalid", "group.keyTaken")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @RequestBody body: CreateGroupRequest,
    ): Group {
        requireText(body.name)
        return groups.create(body.key, body.name.trim())
    }

    @ApiDoc("Gruppe umbenennen")
    @ApiErrors("group.notFound")
    @PatchMapping("/{id}")
    fun rename(
        @PathVariable id: UUID,
        @RequestBody body: RenameGroupRequest,
    ): Group {
        requireText(body.name)
        return groups.rename(id, body.name.trim())
    }

    @ApiDoc("Gruppe löschen")
    @ApiErrors("group.notFound")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: UUID,
    ) = groups.delete(id)

    @ApiDoc("Konto in eine Gruppe aufnehmen")
    @ApiErrors("group.notFound", "user.notFound")
    @PutMapping("/{id}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun addMember(
        @PathVariable id: UUID,
        @PathVariable userId: UUID,
    ) = groups.addMember(id, userId)

    @ApiDoc("Konto aus einer Gruppe nehmen")
    @ApiErrors("group.notFound")
    @DeleteMapping("/{id}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun removeMember(
        @PathVariable id: UUID,
        @PathVariable userId: UUID,
    ) = groups.removeMember(id, userId)
}
