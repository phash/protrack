package org.protrack.identity.internal

import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.protrack.identity.IssuedLink
import org.protrack.identity.PasswordLinks
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.stereotype.Component

/**
 * Sorgt beim Start für einen Weg zum ersten Administrator (Spec 7.6): Fehlt ein aktiver Administrator, gibt es das
 * Konto `admin` und einen frischen Einladungslink im Log; ältere offene Links des Kontos werden dabei ungültig.
 */
@Component
class FirstAdminBootstrap(
    private val accounts: Accounts,
    private val links: PasswordLinks,
    @Value("\${protrack.base-url}") private val baseUrl: String,
) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        ensureAdmin()
    }

    fun ensureAdmin(): IssuedLink? {
        if (accounts.list().any { it.isAdmin && it.status == AccountStatus.ACTIVE }) return null
        val existing = accounts.findByLogin(LOGIN)
        if (existing != null && !existing.isAdmin) {
            throw IllegalStateException("Anmeldename $LOGIN ist belegt, aber kein Administrator; Start abgebrochen")
        }
        if (existing?.status == AccountStatus.LOCKED) {
            // Ein Link auf ein gesperrtes Konto wäre nicht einlösbar; Entsperren ist eine bewusste Entscheidung.
            log.error("Kein aktiver Administrator, und das Konto {} ist gesperrt. Es wurde kein Link erzeugt.", LOGIN)
            return null
        }
        val admin = existing ?: accounts.create(LOGIN, "Administrator", true)
        val link = links.issue(admin.id, null)
        log.warn("Kein aktiver Administrator. Einladungslink: {}", passwordLinkUrl(baseUrl, link.token))
        return link
    }

    private companion object {
        const val LOGIN = "admin"
        val log = LoggerFactory.getLogger(FirstAdminBootstrap::class.java)
    }
}
