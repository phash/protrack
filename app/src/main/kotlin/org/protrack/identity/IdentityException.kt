package org.protrack.identity

/** Fachlicher Fehler; [key] ist der Katalogschlüssel, [status] der HTTP-Status. */
class IdentityException(
    val key: String,
    val status: Int,
) : RuntimeException(key)
