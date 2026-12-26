package org.protrack.identity

import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import java.util.UUID

/** Das angemeldete Konto der laufenden Anfrage, frisch aus der Datenbank; Prinzipal der Sitzung ist die Konto-ID. */
@Component
class CurrentAccount(
    private val accounts: Accounts,
) {
    /** Fehlt die Anmeldung, das Konto oder ist es nicht `ACTIVE`: `auth.required` (401). */
    fun require(): Account {
        val authentication = SecurityContextHolder.getContext().authentication
        val name =
            authentication
                ?.takeIf { it.isAuthenticated && it !is AnonymousAuthenticationToken }
                ?.name
                ?: throw required()
        val id = runCatching { UUID.fromString(name) }.getOrNull() ?: throw required()
        val account = accounts.find(id)
        if (account == null || account.status != AccountStatus.ACTIVE) throw required()
        return account
    }

    /** Stand der Anmeldedaten, mit denen die Sitzung entstand; null ohne Anmeldung und bei Sitzungen von vor V0031. */
    fun credentialVersion(): Long? = (principal() as? AccountPrincipal)?.credentialVersion

    /** Prinzipal der laufenden Anfrage, null ohne Anmeldung. Andere Module erkennen daran eigene Arten der Anmeldung, die kein Konto sind. */
    fun principal(): Any? =
        SecurityContextHolder
            .getContext()
            .authentication
            ?.takeIf { it.isAuthenticated }
            ?.principal

    private fun required() = IdentityException("auth.required", 401)
}
