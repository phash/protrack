package org.protrack.project

import java.util.UUID

/** Globale Rolle (Spec S1-1b 7.1); [key] ist nach dem Anlegen unveränderlich. */
data class Role(
    val id: UUID,
    val key: String,
    val name: String,
)

interface Roles {
    /** Sortiert nach Schlüssel. */
    fun list(): List<Role>

    /** Schlüssel nach derselben Regel wie Gruppenschlüssel; `role.keyInvalid` 400, `role.keyTaken` 409. */
    fun create(
        key: String,
        name: String,
    ): Role

    /** Ändert nur den Namen; `role.notFound` 404. */
    fun rename(
        id: UUID,
        name: String,
    ): Role

    /** `role.inUse` 409, solange ein Recht, eine Freigabe oder eine Mitgliedschaft auf die Rolle zeigt; `role.notFound` 404. */
    fun delete(id: UUID)
}
