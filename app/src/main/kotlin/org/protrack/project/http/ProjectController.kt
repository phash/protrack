package org.protrack.project.http

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.Described
import org.protrack.common.http.TokenAccess
import org.protrack.common.http.UnreadBody
import org.protrack.identity.Groups
import org.protrack.project.AgentLimit
import org.protrack.project.CurrentActor
import org.protrack.project.Membership
import org.protrack.project.PermissionAction
import org.protrack.project.PermissionSchemes
import org.protrack.project.Project
import org.protrack.project.ProjectAccess
import org.protrack.project.Projects
import org.protrack.project.Role
import org.protrack.project.Roles
import org.protrack.project.SchemeLevel
import org.protrack.project.SecuritySchemes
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

/**
 * Projekt aus Sicht des Benutzers; [canAdminister]: er darf Mitglieder, Vorgabestufe und Agentengrenze ändern. [canDeployWorkflows]: er
 * darf Workflows des Projekts ändern; anders als [canAdminister] nie allein durch das Admin-Kennzeichen (Spec S1-3 6.6). Ein Token darf
 * beides nie und bekommt die Schemata nicht genannt: Sie gehören zur Verwaltung.
 */
data class ProjectResponse(
    val id: UUID,
    val key: String,
    val name: String,
    val timeZone: String,
    @Described("Bei Aufrufen mit Token immer `null`.")
    val permissionSchemeId: UUID?,
    @Described("Bei Aufrufen mit Token immer `null`.")
    val securitySchemeId: UUID?,
    val defaultLevelId: UUID,
    val canAdminister: Boolean,
    val canDeployWorkflows: Boolean,
) {
    companion object {
        fun of(
            p: Project,
            actor: Actor,
            canAdminister: Boolean,
            canDeployWorkflows: Boolean,
        ) = ProjectResponse(
            p.id,
            p.key,
            p.name,
            p.timeZone,
            p.permissionSchemeId.takeIf { actor.kind == ActorKind.HUMAN },
            p.securitySchemeId.takeIf { actor.kind == ActorKind.HUMAN },
            p.defaultLevelId,
            canAdminister,
            canDeployWorkflows,
        )
    }
}

/** Gruppe ohne Mitgliederliste, für die Auswahl beim Hinzufügen von Mitgliedern. */
data class GroupResponse(
    val id: UUID,
    val key: String,
    val name: String,
)

/** [levelId] ist eine Stufe des Sichtbarkeitsschemas des Projekts. */
data class DefaultLevelRequest(
    val levelId: UUID,
)

/**
 * Projektpfade (Spec S1-1b 7.6): lesen mit „ansehen“, ändern mit „verwalten“ im Projekt; Mitglieder gehören zu den
 * Einstellungen des Projektverwalters (7.7) und brauchen auch lesend „verwalten“. Der Administrator darf alles, auch ohne
 * Mitgliedschaft. Die Regeln setzt [ProjectGuard] durch.
 */
@RestController
@RequestMapping("/api/v1/projects")
class ProjectController(
    private val projects: Projects,
    private val access: ProjectAccess,
    private val guard: ProjectGuard,
    private val currentActor: CurrentActor,
    private val roles: Roles,
    private val permissionSchemes: PermissionSchemes,
    private val securitySchemes: SecuritySchemes,
    private val groups: Groups,
) {
    /** Projekte, in denen der Benutzer „ansehen“ hat; das Admin-Kennzeichen erweitert die Liste nicht (Spec 7.4). */
    @ApiDoc("Projekte, die der Aufrufer ansehen darf")
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping
    fun list(): List<ProjectResponse> {
        val caller = currentActor.caller()
        // „Ansehen“ steht für jedes Projekt der Liste schon fest.
        return access.visibleProjects(caller.actor).map {
            ProjectResponse.of(
                it,
                caller.actor,
                canAdminister = guard.administers(caller, it.id),
                canDeployWorkflows = guard.deploysWorkflows(caller.actor, it.id),
            )
        }
    }

    @ApiDoc("Ein Projekt")
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping("/{key}")
    fun get(
        @PathVariable key: String,
    ): ProjectResponse = guard.visible(key).let { (project, canAdminister) -> answer(project, canAdminister) }

    @ApiDoc("Mitglieder eines Projekts")
    @ApiErrors("auth.forbidden")
    @GetMapping("/{key}/members")
    fun members(
        @PathVariable key: String,
    ): List<Membership> = projects.members(guard.administrable(key).id)

    @ApiDoc("Gruppe mit einer Rolle aufnehmen")
    @ApiErrors("auth.forbidden", "member.roleNotInScheme", "group.notFound")
    @PostMapping("/{key}/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun addMember(
        @PathVariable key: String,
        @RequestBody body: Membership,
    ) = projects.addMember(guard.administrable(key).id, body)

    @ApiDoc("Mitgliedschaft einer Gruppe beenden")
    @ApiErrors("auth.forbidden")
    @DeleteMapping("/{key}/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun removeMember(
        @PathVariable key: String,
        @RequestParam roleId: UUID,
        @RequestParam groupId: UUID,
    ) = projects.removeMember(guard.administrable(key).id, Membership(roleId, groupId))

    @ApiDoc("Agentengrenze eines Projekts")
    @ApiErrors()
    @GetMapping("/{key}/agent-limit")
    fun agentLimit(
        @PathVariable key: String,
    ): AgentLimitResponse = AgentLimitResponse.of(projects.agentLimit(guard.visible(key).first.id))

    @ApiDoc("Agentengrenze setzen")
    @ApiErrors("auth.forbidden", "agentLimit.actionBlocked", "agentLimit.actionsEmpty", "agentLimit.actionsOnlyReadWrite")
    @PutMapping("/{key}/agent-limit")
    fun setAgentLimit(
        @PathVariable key: String,
        @RequestBody unread: UnreadBody<AgentLimitBody>,
    ): AgentLimitResponse {
        val project = guard.administrable(key)
        val body = unread.read(AgentLimitBody)
        val limit = AgentLimit(body[AgentLimitBody.mode], body[AgentLimitBody.actions]?.toSet())
        return AgentLimitResponse.of(projects.setAgentLimit(project.id, limit))
    }

    @ApiDoc("Vorgabestufe neuer Tickets setzen")
    @ApiErrors("auth.forbidden", "project.levelNotInScheme")
    @PutMapping("/{key}/default-level")
    fun setDefaultLevel(
        @PathVariable key: String,
        @RequestBody body: DefaultLevelRequest,
    ): ProjectResponse = answer(projects.setDefaultLevel(guard.administrable(key).id, body.levelId), canAdminister = true)

    /** Stufen des Sichtbarkeitsschemas nach Rang; `id` ist die Schemastufe, wie sie `PUT …/default-level` erwartet. */
    @ApiDoc("Stufen des Projekts nach Rang", description = "Deutet `levelId` an Tickets.")
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping("/{key}/security-levels")
    fun securityLevels(
        @PathVariable key: String,
    ): List<SchemeLevel> {
        val project = guard.visible(key).first
        return securitySchemes
            .find(project.securitySchemeId)
            ?.levels
            .orEmpty()
            .sortedBy { it.rank }
    }

    /** Rollen mit mindestens einer Aktion im Rechteschema des Projekts, nach Schlüssel. */
    @ApiDoc("Rollen mit Rechten im Projekt")
    @ApiErrors()
    @GetMapping("/{key}/roles")
    fun roles(
        @PathVariable key: String,
    ): List<Role> {
        val project = guard.visible(key).first
        val granted =
            permissionSchemes
                .find(project.permissionSchemeId)
                ?.grants
                ?.keys
                .orEmpty()
        return roles.list().filter { it.id in granted }
    }

    /** Alle Gruppen ohne Mitglieder, nach Schlüssel; nur für Projektverwalter und Administratoren. */
    @ApiDoc("Alle Gruppen, zur Auswahl von Mitgliedern")
    @ApiErrors("auth.forbidden")
    @GetMapping("/{key}/groups")
    fun groups(
        @PathVariable key: String,
    ): List<GroupResponse> {
        guard.administrable(key)
        return groups.list().map { GroupResponse(it.id, it.key, it.name) }.sortedBy { it.key }
    }

    /** Für ein einzelnes Projekt, das ein Administrator auch ohne „ansehen“ erreicht; die Workflow-Pfade antworten ihm dann mit 404. */
    private fun answer(
        project: Project,
        canAdminister: Boolean,
    ): ProjectResponse {
        val actor = currentActor.require()
        val canDeployWorkflows =
            guard.deploysWorkflows(actor, project.id) && access.can(actor, project.id, PermissionAction.VIEW)
        return ProjectResponse.of(project, actor, canAdminister, canDeployWorkflows)
    }
}
