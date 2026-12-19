package org.protrack.project

import java.util.UUID

/** Stufe eines Sichtbarkeitsschemas; Rang 0 ist die offenste Stufe, höherer Rang ist restriktiver. */
data class SchemeLevel(
    val id: UUID,
    val key: String,
    val name: String,
    val rank: Int,
)

/**
 * Sichtbarkeitsschema (Spec S1-1b 7.1); [levels] nach Rang aufsteigend, [clearances] Rolle -> Freigabestufe. Eine Rolle ohne
 * Freigabe sieht genau Rang 0.
 */
data class SecurityScheme(
    val id: UUID,
    val key: String,
    val name: String,
    val levels: List<SchemeLevel>,
    val clearances: Map<UUID, UUID>,
)

interface SecuritySchemes {
    /** Sortiert nach Schlüssel. */
    fun list(): List<SecurityScheme>

    fun find(id: UUID): SecurityScheme?

    /** Mit genau einer Stufe (Rang 0); `scheme.keyInvalid` 400, `level.keyInvalid` 400, `scheme.keyTaken` 409. */
    fun create(
        key: String,
        name: String,
        firstLevelKey: String,
        firstLevelName: String,
    ): SecurityScheme

    fun rename(
        id: UUID,
        name: String,
    ): SecurityScheme

    /**
     * Fügt die Stufe direkt nach [afterLevelId] ein und nummeriert die Ränge lückenlos neu; die Reihenfolge bestehender Stufen
     * bleibt. Jedes Projekt mit diesem Schema erhält eine Projektstufe dazu. Vor Rang 0 lässt sich nichts einfügen (Ruling
     * S1-1b: Rang 0 bleibt die offenste Stufe, die jede Rolle sieht). `level.keyInvalid` 400, `level.keyTaken` 409, `level.notFound` 404.
     */
    fun addLevel(
        id: UUID,
        key: String,
        name: String,
        afterLevelId: UUID,
    ): SecurityScheme

    fun renameLevel(
        id: UUID,
        levelId: UUID,
        name: String,
    ): SecurityScheme

    /**
     * Löscht die Stufe und schließt die Ranglücke. Rang 0 nie (`level.firstFixed` 409); `level.inUse` 409, solange ein
     * Arbeitspaket, eine Freigabe oder die Vorgabestufe eines Projekts darauf zeigt.
     */
    fun deleteLevel(
        id: UUID,
        levelId: UUID,
    ): SecurityScheme

    /** [levelId] null löscht die Freigabe; die Rolle sieht dann genau Rang 0. `role.notFound`, `level.notFound` 404. */
    fun setClearance(
        id: UUID,
        roleId: UUID,
        levelId: UUID?,
    ): SecurityScheme

    /** `scheme.inUse` 409, solange ein Projekt das Schema nutzt; `scheme.notFound` 404. */
    fun delete(id: UUID)
}
