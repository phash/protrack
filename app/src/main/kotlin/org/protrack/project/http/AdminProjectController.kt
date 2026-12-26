package org.protrack.project.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.UnreadBody
import org.protrack.project.Membership
import org.protrack.project.NewProject
import org.protrack.project.Project
import org.protrack.project.ProjectException
import org.protrack.project.Projects
import org.springframework.http.HttpStatus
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

data class AssignPermissionSchemeRequest(
    val schemeId: UUID,
)

/** [defaultLevelId] ist eine Stufe des neuen Sichtbarkeitsschemas. */
data class AssignSecuritySchemeRequest(
    val schemeId: UUID,
    val defaultLevelId: UUID,
)

/** Projekte anlegen, bearbeiten und Schemata zuweisen (nur Administratoren, Modul `web`); die Liste zeigt alle Projekte. */
@RestController
@RequestMapping("/api/v1/admin/projects")
class AdminProjectController(
    private val projects: Projects,
) {
    @ApiDoc("Alle Projekte")
    @ApiErrors()
    @GetMapping
    fun list(): List<Project> = projects.list()

    @ApiDoc("Projekt anlegen")
    @ApiErrors(
        "project.keyInvalid",
        "project.keyTaken",
        "project.timeZoneInvalid",
        "project.leadRoleNotAdmin",
        "scheme.notFound",
        "group.notFound",
    )
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @RequestBody unread: UnreadBody<NewProjectBody>,
    ): Project {
        val body = unread.read(NewProjectBody)
        val lead = body[NewProjectBody.lead]?.let { Membership(it[ProjectLeadBody.roleId], it[ProjectLeadBody.groupId]) }
        return projects.create(
            NewProject(
                body[NewProjectBody.key],
                requireText(body[NewProjectBody.name]),
                body[NewProjectBody.timeZone],
                body[NewProjectBody.permissionSchemeId],
                body[NewProjectBody.securitySchemeId],
                lead,
            ),
        )
    }

    @ApiDoc("Name und Zeitzone eines Projekts ändern", description = "Ein fehlendes Feld und `null` ändern nichts.")
    @ApiErrors("project.timeZoneInvalid")
    @PatchMapping("/{key}")
    fun update(
        @PathVariable key: String,
        @RequestBody unread: UnreadBody<ProjectChangeBody>,
    ): Project {
        val body = unread.read(ProjectChangeBody)
        val name = body[ProjectChangeBody.name]?.let(::requireText)
        val timeZone = body[ProjectChangeBody.timeZone]
        val project = find(key)
        return projects.update(project.id, name ?: project.name, timeZone ?: project.timeZone)
    }

    @ApiDoc("Rechteschema zuweisen")
    @ApiErrors("scheme.notFound")
    @PutMapping("/{key}/permission-scheme")
    fun assignPermissionScheme(
        @PathVariable key: String,
        @RequestBody body: AssignPermissionSchemeRequest,
    ): Project = projects.assignPermissionScheme(find(key).id, body.schemeId)

    @ApiDoc("Sichtbarkeitsschema zuweisen")
    @ApiErrors("scheme.notFound", "project.hasWorkItems", "project.levelNotInScheme")
    @PutMapping("/{key}/security-scheme")
    fun assignSecurityScheme(
        @PathVariable key: String,
        @RequestBody body: AssignSecuritySchemeRequest,
    ): Project = projects.assignSecurityScheme(find(key).id, body.schemeId, body.defaultLevelId)

    private fun find(key: String): Project = projects.findByKey(key) ?: throw ProjectException("project.notFound", 404)
}
