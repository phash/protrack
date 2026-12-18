package org.protrack.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.protrack.identity.Account
import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter
import java.util.UUID

/**
 * Lädt bei jeder angemeldeten Anfrage das Konto frisch. Fehlt es oder ist es nicht `ACTIVE`, endet die Sitzung sofort
 * mit 401 `auth.required`; sonst liegt das Konto für die Zugriffsprüfung in [ACCOUNT_ATTRIBUTE].
 */
internal class ActiveAccountFilter(
    private val accounts: Accounts,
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
            Problems.write(response, HttpStatus.UNAUTHORIZED, Problems.AUTH_REQUIRED)
            return
        }
        request.setAttribute(ACCOUNT_ATTRIBUTE, account)
        chain.doFilter(request, response)
    }

    companion object {
        val ACCOUNT_ATTRIBUTE: String = ActiveAccountFilter::class.java.name + ".account"

        fun account(request: HttpServletRequest): Account? = request.getAttribute(ACCOUNT_ATTRIBUTE) as? Account
    }
}
