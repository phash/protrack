package org.protrack.workitem

/** Fachlicher Fehler des Moduls workitem; [key] ist der Katalogschlüssel, [status] der HTTP-Status. */
class WorkItemException(
    val key: String,
    val status: Int,
) : RuntimeException(key)
