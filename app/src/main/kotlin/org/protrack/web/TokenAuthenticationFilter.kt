package org.protrack.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import jakarta.servlet.http.HttpSession
import org.protrack.project.AccessTokens
import org.protrack.project.TokenPrincipal
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.web.filter.OncePerRequestFilter

/** Anfrage eines Programms: Sie trägt `Authorization`, gleich mit welchem Inhalt. Sie wird nie über eine Sitzung angemeldet. */
internal fun isTokenRequest(request: HttpServletRequest): Boolean = request.getHeader(HttpHeaders.AUTHORIZATION) != null

/**
 * Meldet eine Anfrage mit einem Token im Auftrag an (Spec S1-7 4.3). Alles außer genau einer Kopfzeile `Authorization: Bearer <Token>` mit
 * einem gültigen Token ist 401 `token.invalid`, immer dieselbe Antwort. Der Klartext verlässt diese Klasse nur zur Prüfung; die Anmeldung
 * trägt ihn nicht.
 *
 * Läuft auch im Fehlerpfad und bei einer späteren Antwort (`ASYNC`): Dort gilt die Anmeldung vom Beginn der Anfrage aus [contexts], und nur
 * wenn es keine gibt (etwa nach einer Ablehnung vor der Filterkette), wird geprüft.
 */
internal class TokenAuthenticationFilter(
    private val tokens: AccessTokens,
    private val contexts: SecurityContextRepository,
) : OncePerRequestFilter() {
    override fun shouldNotFilterErrorDispatch() = false

    override fun shouldNotFilterAsyncDispatch() = false

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        val holder = SecurityContextHolder.getContextHolderStrategy()
        if (holder.context.authentication?.principal !is TokenPrincipal) {
            // Scheiterte schon die Prüfung selbst, etwa an der Datenbank, scheiterte sie hier wieder und die Antwort käme von Tomcat.
            if (isServerError(request)) {
                failToken(response)
                return
            }
            val principal = secret(request)?.let(tokens::authenticate)
            if (principal == null) {
                refuseToken(response)
                return
            }
            val context = holder.createEmptyContext()
            context.authentication = PreAuthenticatedAuthenticationToken(principal, null, emptyList())
            holder.context = context
            contexts.saveContext(context, request, response)
        }
        chain.doFilter(WithoutSession(request), response)
    }

    private fun secret(request: HttpServletRequest): String? {
        val header = request.getHeaders(HttpHeaders.AUTHORIZATION).toList().singleOrNull() ?: return null
        return BEARER.matchEntire(header)?.groupValues?.get(1)
    }

    /**
     * Spring MVC fragt nach jeder Anfrage nach der Sitzung; schon das läse und verlängerte eine, deren Cookie neben dem Token mitkommt.
     */
    private class WithoutSession(
        request: HttpServletRequest,
    ) : HttpServletRequestWrapper(request) {
        override fun getSession(): HttpSession = getSession(true)!!

        override fun getSession(create: Boolean): HttpSession? =
            if (create) throw IllegalStateException("A request with a token has no session") else null

        override fun changeSessionId(): String = throw IllegalStateException("A request with a token has no session")

        override fun getRequestedSessionId(): String? = null

        override fun isRequestedSessionIdValid() = false
    }

    private companion object {
        /** RFC 9110 11.1, 11.4: Das Schema unterscheidet keine Groß- und Kleinschreibung, danach folgen ein oder mehr Leerzeichen. */
        val BEARER = Regex("[Bb][Ee][Aa][Rr][Ee][Rr] +([^ ]+)")
    }
}

/** RFC 9110 11.6.1: Jede Antwort 401 nennt das Schema. */
internal fun refuseToken(response: HttpServletResponse) {
    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
    Problems.write(response, HttpStatus.UNAUTHORIZED, Problems.TOKEN_INVALID)
}
