package org.protrack.identity

import java.time.Instant
import java.util.UUID

enum class LinkPurpose { INVITE, RESET }

/** Das Klartext-Token existiert nur hier; gespeichert wird allein der SHA-256-Hash. */
data class IssuedLink(
    val token: String,
    val expiresAt: Instant,
)

data class LinkInfo(
    val login: String,
    val purpose: LinkPurpose,
)

interface PasswordLinks {
    /** `INVITE` ohne Passwort, sonst `RESET`; offene Links des Kontos werden ungültig. Gesperrte Konten: `user.invalidTransition`. */
    fun issue(
        userId: UUID,
        createdBy: UUID?,
    ): IssuedLink

    /** Unbekannt, abgelaufen, benutzt oder Konto gesperrt: `link.invalid` (410). */
    fun inspect(token: String): LinkInfo

    /** Setzt das Passwort, aktiviert `INVITED`-Konten und veröffentlicht [AccountSecured] und [SessionsRevoked]. */
    fun redeem(
        token: String,
        newPassword: String,
    ): Account
}
