package org.protrack.web

import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.springframework.security.core.userdetails.User
import org.springframework.security.core.userdetails.UserDetails
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.core.userdetails.UsernameNotFoundException
import org.springframework.security.crypto.password.PasswordEncoder
import java.security.SecureRandom
import java.util.Base64

/**
 * Lädt ein Konto per Anmeldename (ohne Rücksicht auf Groß-/Kleinschreibung). Benutzername der Sitzung ist die Konto-ID;
 * aktiviert ist nur `ACTIVE`. Konten ohne Passwort erhalten einen Hash, zu dem kein Passwort bekannt ist, damit jeder
 * Anmeldeversuch einen bcrypt-Vergleich kostet.
 */
internal class AccountUserDetailsService(
    private val accounts: Accounts,
    encoder: PasswordEncoder,
) : UserDetailsService {
    private val unusableHash: String by lazy {
        val random = ByteArray(RANDOM_BYTES).also(SecureRandom()::nextBytes)
        encoder.encode(Base64.getUrlEncoder().withoutPadding().encodeToString(random))!!
    }

    override fun loadUserByUsername(username: String): UserDetails {
        val account = accounts.findByLogin(username) ?: throw UsernameNotFoundException("unknown")
        return User
            .withUsername(account.id.toString())
            .password(accounts.passwordHash(account.id) ?: unusableHash)
            .disabled(account.status != AccountStatus.ACTIVE)
            .authorities(emptyList())
            .build()
    }

    private companion object {
        const val RANDOM_BYTES = 32
    }
}
