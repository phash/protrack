package org.protrack.workflow.http

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.project.CurrentActor
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.ProjectException
import org.protrack.project.Projects
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Handelnder und Projekt aus dem Pfad `/api/v1/projects/{key}` für Workflows (Spec S1-3 6.6). Das Admin-Kennzeichen zählt im Projekt
 * nie; deshalb antwortet es auch dem Administrator ohne „ansehen“ wie ein unbekannter Schlüssel: 404 `project.notFound`, noch vor der
 * Prüfung von Kopfzeilen und Körper. Warum ein Token das Projekt nicht sieht, sagt [ProjectAccess.refusal]. Schreibende Dienste prüfen
 * die Rechte unter ihren Sperren noch einmal.
 */
@Component
class WorkflowScope(
    private val projects: Projects,
    private val access: ProjectAccess,
    private val currentActor: CurrentActor,
) {
    data class InProject(
        val actor: Actor,
        val projectId: UUID,
    )

    /** Der angemeldete Benutzer; auf `/api/v1/admin` ein Administrator, dafür sorgt das Modul `web`. */
    fun actor(): Actor = currentActor.require()

    fun visible(key: String): InProject {
        val actor = actor()
        val id = projects.findByKey(key)?.id ?: throw notFound()
        if (!can(actor, id, PermissionAction.VIEW)) throw access.refusal(actor, id, PermissionAction.VIEW) ?: notFound()
        currentActor.entered(actor, id)
        return InProject(actor, id)
    }

    private fun notFound() = ProjectException("project.notFound", 404)

    /** Projekt, in dem der angemeldete Benutzer Workflows deployen darf; sonst 403 `auth.forbidden`. */
    fun deployable(key: String): InProject = visible(key).also { if (!canDeploy(it)) throw ProjectException("auth.forbidden", 403) }

    /** Agenten deployen nie, gleich was die Rechteabfrage sagt (Spec S1-7 4.3). */
    fun canDeploy(scope: InProject): Boolean =
        scope.actor.kind == ActorKind.HUMAN && can(scope.actor, scope.projectId, PermissionAction.DEPLOY_WORKFLOW)

    private fun can(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ) = access.can(actor, projectId, action)
}
