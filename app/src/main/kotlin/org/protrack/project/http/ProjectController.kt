package org.protrack.project.http

import org.protrack.identity.CurrentAccount
import org.protrack.project.Membership
import org.protrack.project.PermissionAction
import org.protrack.project.Project
import org.protrack.project.ProjectAccess
import org.protrack.project.Projects
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/** Projekt aus Sicht des Benutzers; [canAdminister]: er darf Mitglieder, Vorgabestufe und Agentengrenze ändern. */
data class ProjectResponse(
    val id: UUID,
    val key: String,
    val name: String,
    val timeZone: String,
    val permissionSchemeId: UUID,
    val securitySchemeId: UUID,
    val defaultLevelId: UUID,
    val canAdminister: Boolean,
) {
    companion object {
        fun of(
            p: Project,
            canAdminister: Boolean,
        ) = ProjectResponse(p.id, p.key, p.name, p.timeZone, p.permissionSchemeId, p.securitySchemeId, p.defaultLevelId, canAdminister)
    }
}

/** [levelId] ist eine Stufe des Sichtbarkeitsschemas des Projekts. */
data class DefaultLevelRequest(
    val levelId: UUID,
)

/**
 * Projektpfade (Spec S1-1b 7.6): lesen mit „ansehen“, ändern mit „verwalten“ im Projekt; der Administrator darf alles, auch
 * ohne Mitgliedschaft. Die Regeln setzt [ProjectGuard] durch.
 */
@RestController
@RequestMapping("/api/v1/projects")
class ProjectController(
    private val projects: Projects,
    private val access: ProjectAccess,
    private val guard: ProjectGuard,
    private val currentAccount: CurrentAccount,
) {
    /** Projekte, in denen der Benutzer „ansehen“ hat; das Admin-Kennzeichen erweitert die Liste nicht (Spec 7.4). */
    @GetMapping
    fun list(): List<ProjectResponse> {
        val account = currentAccount.require()
        return access.visibleProjects(account.id).map {
            ProjectResponse.of(it, account.isAdmin || access.can(account.id, it.id, PermissionAction.ADMINISTER))
        }
    }

    @GetMapping("/{key}")
    fun get(
        @PathVariable key: String,
    ): ProjectResponse = guard.visible(key).let { (project, canAdminister) -> ProjectResponse.of(project, canAdminister) }

    @GetMapping("/{key}/members")
    fun members(
        @PathVariable key: String,
    ): List<Membership> = projects.members(guard.visible(key).first.id)

    @PostMapping("/{key}/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun addMember(
        @PathVariable key: String,
        @RequestBody body: Membership,
    ) = projects.addMember(guard.administrable(key).id, body)

    @DeleteMapping("/{key}/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun removeMember(
        @PathVariable key: String,
        @RequestParam roleId: UUID,
        @RequestParam groupId: UUID,
    ) = projects.removeMember(guard.administrable(key).id, Membership(roleId, groupId))

    @GetMapping("/{key}/agent-limit")
    fun agentLimit(
        @PathVariable key: String,
    ): AgentLimitBody = AgentLimitBody.of(projects.agentLimit(guard.visible(key).first.id))

    @PutMapping("/{key}/agent-limit")
    fun setAgentLimit(
        @PathVariable key: String,
        @RequestBody body: AgentLimitBody,
    ): AgentLimitBody {
        val project = guard.administrable(key)
        return AgentLimitBody.of(projects.setAgentLimit(project.id, body.toLimit()))
    }

    @PutMapping("/{key}/default-level")
    fun setDefaultLevel(
        @PathVariable key: String,
        @RequestBody body: DefaultLevelRequest,
    ): ProjectResponse = ProjectResponse.of(projects.setDefaultLevel(guard.administrable(key).id, body.levelId), true)
}
