package org.protrack.project

import java.util.UUID

/**
 * Rechteabfragen für Projekte (Spec S1-1b 7.4). Alle lesen `v_project_role_grant_v1` mit `v_identity_group_member_v1`, also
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

    /**
     * Projektstufen (`v_project_security_level_v1.id`), an denen der Benutzer [action] hat; leer, wenn er sie im Projekt gar
     * nicht hat. Gleiche Bedingung wie die Rechteprüfung in SQL (`query.AccessPredicate`), für Module, die einzelne Zeilen
     * prüfen.
     */
    fun clearedLevels(
        userId: UUID,
        projectId: UUID,
        action: PermissionAction,
    ): Set<UUID>

    /** Schlüssel der globalen Rollen, die der Benutzer über seine Gruppen im Projekt hat, unabhängig von deren Rechten. */
    fun roleKeys(
        userId: UUID,
        projectId: UUID,
    ): Set<String>
}
