package org.protrack.project

import java.util.UUID

/**
 * Projekt (Spec S1-1b 7.1); [key] ist nach dem Anlegen unveränderlich, [defaultLevelId] ist eine [SchemeLevel.id] aus dem
 * Sichtbarkeitsschema des Projekts (Vorgabestufe für neue Arbeitspakete).
 */
data class Project(
    val id: UUID,
    val key: String,
    val name: String,
    val timeZone: String,
    val permissionSchemeId: UUID,
    val securitySchemeId: UUID,
    val defaultLevelId: UUID,
)

/** Mitgliedschaft: die Gruppe [groupId] hat im Projekt die Rolle [roleId]. */
data class Membership(
    val roleId: UUID,
    val groupId: UUID,
)

/** Daten zum Anlegen; [lead] optional, seine Rolle muss im Rechteschema „verwalten“ haben (Spec 7.3). */
data class NewProject(
    val key: String,
    val name: String,
    val timeZone: String,
    val permissionSchemeId: UUID,
    val securitySchemeId: UUID,
    val lead: Membership?,
)

/**
 * Projekte, Mitglieder, Vorgabestufe und Agentengrenze (Spec S1-1b 7.1, 7.3). Unbekannte Projekte melden
 * `project.notFound` 404, unbekannte Schemata `scheme.notFound` 404.
 */
interface Projects {
    /** Sortiert nach Schlüssel. */
    fun list(): List<Project>

    fun findByKey(key: String): Project?

    fun find(id: UUID): Project

    /**
     * Legt das Projekt mit einer Projektstufe je Stufe des Sichtbarkeitsschemas an; Vorgabestufe ist Rang 0, die Agentengrenze
     * ist der Vorgabewert des Rechteschemas ohne Aktionsliste. `project.keyInvalid` 400, `project.keyTaken` 409,
     * `project.timeZoneInvalid` 400, `project.leadRoleNotAdmin` 400, `group.notFound` 404 (identity).
     */
    fun create(p: NewProject): Project

    /** Ändert Name und Zeitzone; `project.timeZoneInvalid` 400. */
    fun update(
        id: UUID,
        name: String,
        timeZone: String,
    ): Project

    /** Wechselt das Rechteschema jederzeit; die Agentengrenze des Projekts bleibt unverändert (Spec 7.1). */
    fun assignPermissionScheme(
        id: UUID,
        schemeId: UUID,
    ): Project

    /**
     * Wechselt das Sichtbarkeitsschema, nur solange das Projekt keine Arbeitspakete hat (`project.hasWorkItems` 409); ersetzt
     * die Projektstufen. [defaultLevelId] muss im neuen Schema liegen (`project.levelNotInScheme` 400).
     */
    fun assignSecurityScheme(
        id: UUID,
        schemeId: UUID,
        defaultLevelId: UUID,
    ): Project

    /** `project.levelNotInScheme` 400, wenn [levelId] nicht im Sichtbarkeitsschema des Projekts liegt. */
    fun setDefaultLevel(
        id: UUID,
        levelId: UUID,
    ): Project

    /**
     * Projektstufe (`v_project_security_level_v1.id`) zur Vorgabestufe [Project.defaultLevelId]. Sperrt die Projektzeile bis
     * zum Ende der Transaktion gegen einen Wechsel von Vorgabestufe und Sichtbarkeitsschema.
     */
    fun defaultProjectLevel(id: UUID): UUID

    /**
     * Sperrt das Sichtbarkeitsschema des Projekts, dann die Projektzeile, beide bis zum Ende der Transaktion: Weder Stufen,
     * Ränge und Freigaben des Schemas noch Vorgabestufe und Schema des Projekts ändern sich, andere Leser laufen weiter. Wer
     * Arbeitspakete anlegt oder ihre Stufe ändert, ruft das vor der ersten Sperre auf Arbeitspaketen auf; Änderungen am
     * Schema sperren in derselben Reihenfolge und warten zuletzt auf Arbeitspakete.
     */
    fun lockSecurityScheme(id: UUID)

    /**
     * Projektstufe (`v_project_security_level_v1.id`) zur Stufe [schemeLevelId] ([SchemeLevel.id]) oder null, wenn sie nicht
     * im Sichtbarkeitsschema des Projekts liegt. Sperrt die Projektstufe bis zum Ende der Transaktion gegen Löschen;
     * wie [lockSecurityScheme] vor der ersten Sperre auf Arbeitspaketen aufrufen.
     */
    fun projectLevel(
        id: UUID,
        schemeLevelId: UUID,
    ): UUID?

    /** Umkehrung von [projectLevel] für alle Stufen des Projekts: Projektstufe -> [SchemeLevel.id]. */
    fun schemeLevelIds(id: UUID): Map<UUID, UUID>

    fun members(id: UUID): List<Membership>

    /**
     * Idempotent. Die Rolle muss im Rechteschema des Projekts mindestens eine Aktion haben (`member.roleNotInScheme` 400);
     * `group.notFound` 404 (identity).
     */
    fun addMember(
        id: UUID,
        m: Membership,
    )

    /** Idempotent; eine fehlende Mitgliedschaft ist kein Fehler. */
    fun removeMember(
        id: UUID,
        m: Membership,
    )

    fun agentLimit(id: UUID): AgentLimit

    /**
     * Aktionen der harten Sperre → `agentLimit.actionBlocked` 400; eine Aktionsliste bei einem anderen Modus als
     * [AgentLimitMode.READ_WRITE] → `agentLimit.actionsOnlyReadWrite` 400. Eine leere Liste ist bei `off` und `read` dasselbe
     * wie keine; bei `read_write` wäre sie mehrdeutig (keine oder alle Aktionen) und wird abgelehnt (`agentLimit.actionsEmpty`
     * 400).
     */
    fun setAgentLimit(
        id: UUID,
        limit: AgentLimit,
    ): AgentLimit
}
