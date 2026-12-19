package org.protrack.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.protrack.identity.Account
import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.authority.AuthorityUtils
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.util.matcher.RequestMatcher
import org.springframework.web.filter.OncePerRequestFilter
import java.util.UUID

/**
 * Lädt bei jeder angemeldeten Anfrage das Konto frisch. Fehlt es oder ist es nicht `ACTIVE`, endet die Sitzung sofort:
 * auf den offenen Pfaden [openPaths] (Anmelden, Link einlösen) läuft die Anfrage danach unangemeldet weiter, damit eine
 * veraltete Sitzung etwa die Anmeldung eines anderen Kontos nicht blockiert; sonst gibt es 401 `auth.required`. Ein
 * aktives Konto liegt für die Zugriffsprüfung in [ACCOUNT_ATTRIBUTE].
 */
internal class ActiveAccountFilter(
    private val accounts: Accounts,
    private val openPaths: RequestMatcher,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        val holder = SecurityContextHolder.getContextHolderStrategy()
        val authentication = holder.context.authentication
        if (authentication == null || !authentication.isAuthenticated || authentication is AnonymousAuthenticationToken) {
            chain.doFilter(request, response)
            return
        }
        val account = runCatching { UUID.fromString(authentication.name) }.getOrNull()?.let(accounts::find)
        if (account == null || account.status != AccountStatus.ACTIVE) {
            request.getSession(false)?.invalidate()
            holder.clearContext()
            if (!openPaths.matches(request)) {
                Problems.write(response, HttpStatus.UNAUTHORIZED, Problems.AUTH_REQUIRED)
                return
            }
            // Die Zugriffsprüfung verlangt eine Authentifizierung; unangemeldet heißt hier wie sonst auch anonym.
            holder.context =
                holder.createEmptyContext().also {
                    it.authentication = AnonymousAuthenticationToken(ANONYMOUS_KEY, "anonymousUser", ANONYMOUS_AUTHORITIES)
                }
            chain.doFilter(request, response)
            return
        }
        request.setAttribute(ACCOUNT_ATTRIBUTE, account)
        chain.doFilter(request, response)
    }

    companion object {
        val ACCOUNT_ATTRIBUTE: String = ActiveAccountFilter::class.java.name + ".account"

        private val ANONYMOUS_KEY: String = UUID.randomUUID().toString()
        private val ANONYMOUS_AUTHORITIES = AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")

        fun account(request: HttpServletRequest): Account? = request.getAttribute(ACCOUNT_ATTRIBUTE) as? Account
    }
}
