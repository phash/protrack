package org.protrack.project.internal

/** `WHERE`-Klausel auf den Parameter `:id`, wenn [id] gesetzt ist; sonst leer (alle Zeilen). */
internal fun filter(
    id: Any?,
    column: String,
): String = if (id == null) "" else " WHERE $column = :id"
