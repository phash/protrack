package org.protrack.project.http

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.project.CurrentActor
import org.protrack.project.PermissionAction
import org.protrack.project.Project
import org.protrack.project.ProjectAccess
import org.protrack.project.ProjectException
import org.protrack.project.Projects
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Zugriff auf `/api/v1/projects/{key}` (Spec S1-1b 7.4, 7.6). Ohne „ansehen“ und ohne Admin-Kennzeichen antwortet ein
 * Projekt wie ein fehlendes (404 `project.notFound`); ändern braucht „verwalten“ oder das Admin-Kennzeichen (403
 * `auth.forbidden`). Das Admin-Kennzeichen kommt frisch aus der Datenbank ([CurrentActor])
 * und zählt nur für Menschen. Warum ein Token das Projekt nicht sieht, sagt [ProjectAccess.refusal].
 */
@Component
class ProjectGuard(
    private val projects: Projects,
    private val access: ProjectAccess,
    private val currentActor: CurrentActor,
) {
    /** Projekt, das der angemeldete Benutzer sehen darf, und ob er es verwalten darf. */
    fun visible(key: String): Pair<Project, Boolean> {
        val caller = currentActor.caller()
        val project = projects.findByKey(key) ?: throw notFound()
        if (!caller.isAdmin && !access.can(caller.actor, project.id, PermissionAction.VIEW)) {
            throw access.refusal(caller.actor, project.id, PermissionAction.VIEW) ?: notFound()
        }
        currentActor.entered(caller.actor, project.id)
        return project to administers(caller, project.id)
    }

    /** Agenten verwalten nie, gleich was die Rechteabfrage sagt (Spec S1-7 4.3). */
    fun administers(
        caller: CurrentActor.Caller,
        projectId: UUID,
    ): Boolean =
        caller.isAdmin ||
            (caller.actor.kind == ActorKind.HUMAN && access.can(caller.actor, projectId, PermissionAction.ADMINISTER))

    /** Ob der Handelnde Workflows des Projekts deployen darf; Agenten nie, wie bei [administers]. */
    fun deploysWorkflows(
        actor: Actor,
        projectId: UUID,
    ): Boolean = actor.kind == ActorKind.HUMAN && access.can(actor, projectId, PermissionAction.DEPLOY_WORKFLOW)

    /** Projekt, das der angemeldete Benutzer verwalten darf. */
    fun administrable(key: String): Project {
        val (project, canAdminister) = visible(key)
        if (!canAdminister) throw ProjectException("auth.forbidden", 403)
        return project
    }

    private fun notFound() = ProjectException("project.notFound", 404)
}
