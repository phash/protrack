package org.protrack.identity.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.identity.Account
import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.protrack.identity.CurrentAccount
import org.protrack.identity.IdentityException
import org.protrack.identity.PasswordLinks
import org.protrack.identity.internal.passwordLinkUrl
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

data class CreateUserRequest(
    val login: String,
    val displayName: String,
    val isAdmin: Boolean,
)

/** Fehlende Felder bleiben unverändert. */
data class UpdateUserRequest(
    val displayName: String? = null,
    val status: AccountStatus? = null,
    val isAdmin: Boolean? = null,
)

/** Die URL mit dem Klartext-Token gibt es nur in dieser Antwort. */
data class PasswordLinkResponse(
    val url: String,
    val expiresAt: Instant,
)

/** Konten verwalten; den Zugriff nur für Administratoren regelt die Sicherheitskonfiguration im Modul `web`. */
@RestController
@RequestMapping("/api/v1/admin/users")
class AdminUserController(
    private val accounts: Accounts,
    private val links: PasswordLinks,
    private val currentAccount: CurrentAccount,
    @Value("\${protrack.base-url}") private val baseUrl: String,
) {
    @ApiDoc("Alle Konten")
    @ApiErrors()
    @GetMapping
    fun list(): List<Account> = accounts.list()

    @ApiDoc("Konto anlegen")
    @ApiErrors("user.loginTaken")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @RequestBody body: CreateUserRequest,
    ): Account {
        requireText(body.login)
        requireText(body.displayName)
        return accounts.create(body.login.trim(), body.displayName.trim(), body.isAdmin)
    }

    @ApiDoc("Konto ändern", description = "Ein fehlendes Feld bleibt, wie es ist.")
    @ApiErrors("user.notFound", "user.invalidTransition", "user.lastAdmin")
    @PatchMapping("/{id}")
    fun update(
        @PathVariable id: UUID,
        @RequestBody body: UpdateUserRequest,
    ): Account {
        body.displayName?.let(::requireText)
        return accounts.update(id, body.displayName?.trim(), body.status, body.isAdmin)
    }

    @ApiDoc(
        "Link zum Setzen des Passworts ausstellen",
        description = "Die Adresse mit dem Klartext steht nur in dieser Antwort. Offene Links des Kontos werden ungültig.",
    )
    @ApiErrors("user.notFound", "user.invalidTransition")
    @PostMapping("/{id}/password-links")
    @ResponseStatus(HttpStatus.CREATED)
    fun issueLink(
        @PathVariable id: UUID,
    ): PasswordLinkResponse {
        val link = links.issue(id, currentAccount.require().id)
        return PasswordLinkResponse(passwordLinkUrl(baseUrl, link.token), link.expiresAt)
    }
}

/** Leere oder nur aus Leerzeichen bestehende Namen weist die API ab: 400 `request.invalid`. */
internal fun requireText(value: String) {
    if (value.isBlank()) throw IdentityException("request.invalid", 400)
}
