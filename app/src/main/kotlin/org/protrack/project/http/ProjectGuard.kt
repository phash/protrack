package org.protrack.project.http

import org.protrack.identity.CurrentAccount
import org.protrack.project.PermissionAction
import org.protrack.project.Project
import org.protrack.project.ProjectAccess
import org.protrack.project.ProjectException
import org.protrack.project.Projects
import org.springframework.stereotype.Component

/**
 * Zugriff auf `/api/v1/projects/{key}` (Spec S1-1b 7.4, 7.6). Ohne „ansehen“ und ohne Admin-Kennzeichen antwortet ein
 * Projekt wie ein fehlendes (404 `project.notFound`); ändern braucht „verwalten“ oder das Admin-Kennzeichen (403
 * `auth.forbidden`). Das Admin-Kennzeichen kommt frisch aus der Datenbank ([CurrentAccount]).
 */
@Component
class ProjectGuard(
    private val projects: Projects,
    private val access: ProjectAccess,
    private val currentAccount: CurrentAccount,
) {
    /** Projekt, das der angemeldete Benutzer sehen darf, und ob er es verwalten darf. */
    fun visible(key: String): Pair<Project, Boolean> {
        val account = currentAccount.require()
        val project = projects.findByKey(key) ?: throw notFound()
        if (account.isAdmin) return project to true
        if (!access.can(account.id, project.id, PermissionAction.VIEW)) throw notFound()
        return project to access.can(account.id, project.id, PermissionAction.ADMINISTER)
    }

    /** Projekt, das der angemeldete Benutzer verwalten darf. */
    fun administrable(key: String): Project {
        val (project, canAdminister) = visible(key)
        if (!canAdminister) throw ProjectException("auth.forbidden", 403)
        return project
    }

    private fun notFound() = ProjectException("project.notFound", 404)
}
