package org.protrack.identity.http

import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType
import org.protrack.identity.AccountStatus

/** Eigenes Schema: Nach einem Schreibfehler in [status] oder [isAdmin] bliebe ein Konto aktiv oder Administrator, und die Antwort wäre 200. */
object UserChangeBody : BodySchema("UserChange") {
    val displayName = optional("displayName", BodyType.TEXT)
    val status = optional("status", BodyType.oneOf(AccountStatus.entries.associateBy { it.name }))
    val isAdmin = optional("isAdmin", BodyType.FLAG)
}
