package org.protrack.project

import org.protrack.common.Actor
import java.util.UUID

/**
 * Rechteabfragen für Projekte (Spec S1-1b 7.4). Alle lesen `v_project_role_grant_v1` mit `v_identity_group_member_v1`, also
 * dieselbe Quelle wie die Rechteprüfung in SQL; das Admin-Kennzeichen zählt hier nicht.
 *
 * Abfragen über den Aufrufer nehmen den Handelnden, nie eine Konto-ID (Spec S1-7 4.2). Ein Agent hat ein Recht nur, wenn sein
 * Auftraggeber es hat und sein gültiger Token es im Projekt nutzen darf; beides prüft dieselbe Anweisung. Das System hat keine Rechte.
 */
interface ProjectAccess {
    /** Projekte, in denen der Handelnde „ansehen“ hat, sortiert nach Schlüssel. */
    fun visibleProjects(actor: Actor): List<Project>

    /** Hat der Handelnde über eine seiner Gruppen eine Rolle mit [action] im Projekt? */
    fun can(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ): Boolean

    /**
     * Projektstufen (`v_project_security_level_v1.id`), an denen der Handelnde [action] hat; leer, wenn er sie im Projekt gar
     * nicht hat. Gleiche Bedingung wie die Rechteprüfung in SQL (`query.AccessPredicate`), für Module, die einzelne Zeilen
     * prüfen.
     */
    fun clearedLevels(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ): Set<UUID>

    /**
     * Projektstufen, die ein drittes Konto sieht, etwa ein Verantwortlicher. Es zählen seine eigenen Rechte als Mensch, nie die des
     * Aufrufers; für den Aufrufer selbst gilt [clearedLevels].
     */
    fun levelsVisibleTo(
        userId: UUID,
        projectId: UUID,
    ): Set<UUID>

    /**
     * Schlüssel der globalen Rollen, die der Benutzer über seine Gruppen im Projekt hat, unabhängig von deren Rechten. Handelt ein
     * Agent, zählen die Rollen seines Auftraggebers.
     */
    fun roleKeys(
        userId: UUID,
        projectId: UUID,
    ): Set<String>
}
