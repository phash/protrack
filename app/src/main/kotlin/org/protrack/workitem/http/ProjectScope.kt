package org.protrack.workitem.http

import org.protrack.common.Actor
import org.protrack.identity.Account
import org.protrack.identity.CurrentAccount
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
 * zählt nur für Typen und Felder, die dieselben Rechte haben.
 */
@Component
class ProjectScope(
    private val projects: Projects,
    private val access: ProjectAccess,
    private val currentAccount: CurrentAccount,
) {
    /** Ruft [use] mit dem Handelnden und der Projekt-ID auf; die Rechte am Ticket prüfen die Dienste. */
    fun <T> tickets(
        key: String,
        use: (Actor, UUID) -> T,
    ): T {
        val account = currentAccount.require()
        return use(Actor.human(account.id), project(key) { can(account, it, PermissionAction.VIEW) })
    }

    /** Projekt, dessen Typen und Felder der angemeldete Benutzer lesen darf, und ob er sie auch verwalten darf. */
    fun readableTypes(key: String): Pair<UUID, Boolean> {
        val account = currentAccount.require()
        val id = project(key) { account.isAdmin || can(account, it, PermissionAction.VIEW) }
        return id to (account.isAdmin || can(account, id, PermissionAction.ADMINISTER))
    }

    /** Projekt, dessen Typen und Felder der angemeldete Benutzer verwalten darf; sonst 403 `auth.forbidden`. */
    fun manageableTypes(key: String): UUID {
        val (id, canManage) = readableTypes(key)
        if (!canManage) throw ProjectException("auth.forbidden", 403)
        return id
    }

    private fun project(
        key: String,
        visible: (UUID) -> Boolean,
    ): UUID = projects.findByKey(key)?.id?.takeIf(visible) ?: throw ProjectException("project.notFound", 404)

    private fun can(
        account: Account,
        projectId: UUID,
        action: PermissionAction,
    ) = access.can(account.id, projectId, action)
}
