package org.protrack.project

import java.util.UUID

/**
 * Rechteabfragen für Projekte (Spec S1-1b 7.4). Beide lesen `v_project_role_grant_v1` mit `v_identity_group_member_v1`, also
 * dieselbe Quelle wie die Rechteprüfung in SQL; das Admin-Kennzeichen zählt hier nicht.
 */
interface ProjectAccess {
    /** Projekte, in denen der Benutzer „ansehen“ hat, sortiert nach Schlüssel. */
    fun visibleProjects(userId: UUID): List<Project>

    /** Hat der Benutzer über eine seiner Gruppen eine Rolle mit [action] im Projekt? */
    fun can(
        userId: UUID,
        projectId: UUID,
        action: PermissionAction,
    ): Boolean
}
