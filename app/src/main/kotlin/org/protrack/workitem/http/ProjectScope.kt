package org.protrack.workitem.http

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
 * Projekt aus dem Pfad `/api/v1/projects/{key}` für Tickets, Typen und freie Felder (Spec S1-2a 7.5, S1-2b 6.3); Gegenstück zu
 * `project.http.ProjectGuard`, der außerhalb seines Moduls nicht sichtbar ist. Ein unsichtbares Projekt antwortet wie ein
 * unbekannter Schlüssel: 404 `project.notFound`, noch vor der Prüfung von Kopfzeilen und Körper. Das Admin-Kennzeichen
 * zählt nur für Typen und Felder, die dieselben Rechte haben. Warum ein Token das Projekt nicht sieht, sagt [ProjectAccess.refusal].
 */
@Component
class ProjectScope(
    private val projects: Projects,
    private val access: ProjectAccess,
    private val currentActor: CurrentActor,
) {
    /** Ruft [use] mit dem Handelnden und der Projekt-ID auf; die Rechte am Ticket prüfen die Dienste. */
    fun <T> tickets(
        key: String,
        use: (Actor, UUID) -> T,
    ): T {
        val actor = currentActor.require()
        return use(actor, project(key, actor) { access.can(actor, it, PermissionAction.VIEW) })
    }

    /** Projekt, dessen Typen und Felder der angemeldete Benutzer lesen darf, und ob er sie auch verwalten darf. */
    fun readableTypes(key: String): Pair<UUID, Boolean> {
        val (actor, isAdmin) = currentActor.caller()
        val id = project(key, actor) { isAdmin || access.can(actor, it, PermissionAction.VIEW) }
        // Agenten verwalten nie, gleich was die Rechteabfrage sagt (Spec S1-7 4.3).
        return id to (isAdmin || (actor.kind == ActorKind.HUMAN && access.can(actor, id, PermissionAction.ADMINISTER)))
    }

    /** Projekt, dessen Typen und Felder der angemeldete Benutzer verwalten darf; sonst 403 `auth.forbidden`. */
    fun manageableTypes(key: String): UUID {
        val (id, canManage) = readableTypes(key)
        if (!canManage) throw ProjectException("auth.forbidden", 403)
        return id
    }

    private fun project(
        key: String,
        actor: Actor,
        visible: (UUID) -> Boolean,
    ): UUID {
        val id = projects.findByKey(key)?.id ?: throw notFound()
        if (!visible(id)) throw access.refusal(actor, id, PermissionAction.VIEW) ?: notFound()
        currentActor.entered(actor, id)
        return id
    }

    private fun notFound() = ProjectException("project.notFound", 404)
}
