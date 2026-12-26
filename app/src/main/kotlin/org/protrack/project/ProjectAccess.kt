package org.protrack.project

import org.protrack.common.Actor
import java.util.UUID

/** Projekt mit den Aktionen, die der Handelnde dort an mindestens einer Stufe hat; leer, wenn seinem Token dort alles fehlt. */
data class ProjectActions(
    val project: Project,
    val actions: Set<PermissionAction>,
)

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

    /**
     * Projekte, die der Mensch sieht, mit den wirksamen Aktionen des Handelnden, sortiert nach Schlüssel. Für einen Agenten nur die seines
     * Zuschnitts, anders als bei [visibleProjects] auch die, in denen Agentengrenze oder Sperre ihm nichts lassen.
     */
    fun effectiveActions(actor: Actor): List<ProjectActions>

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
     * Warum einem Agenten [action] fehlt, als Ausnahme zum Werfen, in der Reihenfolge aus Spec S1-7 4.4: [TokenInvalidException],
     * `project.notFound` 404, wenn sein Mensch das Projekt nicht sieht, sonst [TokenForbiddenException]. [levelId] ist die Projektstufe des
     * Tickets, null fragt nach irgendeiner Stufe. Für Menschen und das System null: Sie bekommen die Antwort des Aufrufers.
     *
     * Kostet eigene Abfragen und gehört deshalb nur hinter eine Ablehnung. Fehlt inzwischen nichts mehr, bleibt sie eine Ablehnung.
     */
    fun refusal(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
        levelId: UUID? = null,
    ): RuntimeException?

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
