package org.protrack.identity.http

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
    @GetMapping
    fun list(): List<Group> = groups.list()

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @RequestBody body: CreateGroupRequest,
    ): Group {
        requireText(body.name)
        return groups.create(body.key, body.name.trim())
    }

    @PatchMapping("/{id}")
    fun rename(
        @PathVariable id: UUID,
        @RequestBody body: RenameGroupRequest,
    ): Group {
        requireText(body.name)
        return groups.rename(id, body.name.trim())
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable id: UUID,
    ) = groups.delete(id)

    @PutMapping("/{id}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun addMember(
        @PathVariable id: UUID,
        @PathVariable userId: UUID,
    ) = groups.addMember(id, userId)

    @DeleteMapping("/{id}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun removeMember(
        @PathVariable id: UUID,
        @PathVariable userId: UUID,
    ) = groups.removeMember(id, userId)
}
