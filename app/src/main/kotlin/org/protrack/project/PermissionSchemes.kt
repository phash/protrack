package org.protrack.project

import java.util.UUID

/** Rechteschema (Spec S1-1b 7.1); [grants] Rolle -> Aktionen, nur Rollen mit mindestens einer Aktion. */
data class PermissionScheme(
    val id: UUID,
    val key: String,
    val name: String,
    val agentLimitDefault: AgentLimitMode,
    val grants: Map<UUID, Set<PermissionAction>>,
)

interface PermissionSchemes {
    /** Sortiert nach Schlüssel. */
    fun list(): List<PermissionScheme>

    fun find(id: UUID): PermissionScheme?

    /** Ohne Rechte, Vorgabe der Agentengrenze `off`; `scheme.keyInvalid` 400, `scheme.keyTaken` 409. */
    fun create(
        key: String,
        name: String,
    ): PermissionScheme

    /**
     * Ändert Name und Vorgabe der Agentengrenze; die wirksame Grenze bestehender Projekte bleibt unverändert (Spec 7.1).
     * `scheme.notFound` 404.
     */
    fun update(
        id: UUID,
        name: String,
        agentLimitDefault: AgentLimitMode,
    ): PermissionScheme

    /** Ersetzt die Aktionen der Rolle im Schema; eine leere Menge entfernt die Rolle. `scheme.notFound`, `role.notFound` 404. */
    fun setGrants(
        id: UUID,
        roleId: UUID,
        actions: Set<PermissionAction>,
    ): PermissionScheme

    /** `scheme.inUse` 409, solange ein Projekt das Schema nutzt; `scheme.notFound` 404. */
    fun delete(id: UUID)
}
