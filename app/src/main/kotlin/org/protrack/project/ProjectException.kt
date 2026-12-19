package org.protrack.project

/** Fachlicher Fehler des Moduls project; [key] ist der Katalogschlüssel, [status] der HTTP-Status. */
class ProjectException(
    val key: String,
    val status: Int,
) : RuntimeException(key)
