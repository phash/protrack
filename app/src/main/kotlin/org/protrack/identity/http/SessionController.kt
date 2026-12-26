package org.protrack.identity.http

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.protrack.identity.Account
import org.protrack.identity.AccountPrincipal
import org.protrack.identity.Accounts
import org.protrack.identity.CurrentAccount
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

data class LoginRequest(
    val login: String,
    val password: String,
)

data class ChangePasswordRequest(
    val oldPassword: String,
    val newPassword: String,
)

data class SessionAccount(
    val id: UUID,
    val login: String,
    val displayName: String,
    val isAdmin: Boolean,
) {
    companion object {
        fun of(account: Account) = SessionAccount(account.id, account.login, account.displayName, account.isAdmin)
    }
}

/**
 * Anmelden, eigenes Konto, Passwort ändern. Abmelden (`DELETE /api/v1/session`) erledigt der Logout-Filter von Spring
 * Security. Fehlgeschlagene Anmeldung: jede `AuthenticationException` wird zu 401 `auth.invalid`.
 */
@RestController
@RequestMapping("/api/v1/session")
class SessionController(
    private val authenticationManager: AuthenticationManager,
    private val sessionStrategy: SessionAuthenticationStrategy,
    private val contextRepository: SecurityContextRepository,
    private val accounts: Accounts,
    private val currentAccount: CurrentAccount,
) {
    @PostMapping
    fun login(
        @RequestBody body: LoginRequest,
        request: HttpServletRequest,
        response: HttpServletResponse,
    ): SessionAccount {
        val authentication =
            authenticationManager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(body.login, body.password))
        // Neue Sitzungs-ID (Schutz vor Fixierung) und neues CSRF-Token, dann den Kontext in der Sitzung speichern.
        sessionStrategy.onAuthentication(authentication, request, response)
        save(authentication, request, response)
        return SessionAccount.of(currentAccount.require())
    }

    @GetMapping
    fun get(): SessionAccount = SessionAccount.of(currentAccount.require())

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun changePassword(
        @RequestBody body: ChangePasswordRequest,
        request: HttpServletRequest,
        response: HttpServletResponse,
    ) {
        val account = currentAccount.require()
        val version = accounts.changePassword(account.id, body.oldPassword, body.newPassword)
        if (request.getSession(false) == null) return
        // Diese Sitzung bleibt und hat das neue Passwort gerade gesetzt: Sie bekommt den neuen Stand der Anmeldedaten.
        val principal = AccountPrincipal(account.id, passwordHash = "", isActive = true, version)
        val authorities = SecurityContextHolder.getContext().authentication!!.authorities
        save(UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities), request, response)
        request.changeSessionId()
    }

    private fun save(
        authentication: Authentication,
        request: HttpServletRequest,
        response: HttpServletResponse,
    ) {
        val holder = SecurityContextHolder.getContextHolderStrategy()
        val context = holder.createEmptyContext()
        context.authentication = authentication
        holder.context = context
        contextRepository.saveContext(context, request, response)
    }
}
