package org.protrack.web

import jakarta.servlet.DispatcherType
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.protrack.project.AccessTokens
import org.protrack.project.CurrentActor
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.HandlerMapping
import org.springframework.web.servlet.handler.MappedInterceptor

/**
 * Hält nach einer gelungenen Anfrage fest, dass der Token im Projekt des Pfads gewirkt hat (Spec S1-7 4.9). Die Transaktion der Anfrage ist da
 * schon zu Ende, ihre Verbindung zurückgegeben. Zuerst geht die Antwort ganz hinaus: Weder ein Fehler noch eine Sperre hier erreicht den
 * Aufrufer, nur seine nächste Anfrage auf derselben Verbindung zum Server wartete.
 */
internal class TokenUse(
    private val tokens: AccessTokens,
    private val currentActor: CurrentActor,
) : HandlerInterceptor {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun afterCompletion(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any,
        ex: Exception?,
    ) {
        if (!isTokenRequest(request) || request.dispatcherType == DispatcherType.ERROR) return
        if (ex != null || response.status !in 200..299) return
        val key = (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) as? Map<*, *>)?.get("key") as? String ?: return
        try {
            response.outputStream.close()
        } catch (e: Exception) {
            log.debug("Answer could not be closed before recording the use of a token", e)
        }
        try {
            tokens.recordUse(currentActor.require(), key)
        } catch (e: Exception) {
            log.warn("Use of a token was not recorded", e)
        }
    }
}

@Configuration(proxyBeanMethods = false)
internal class TokenUseConfig {
    /** `{key}` heißt in diesen Pfaden überall der Schlüssel des Projekts. */
    @Bean
    fun tokenUseInProjects(
        tokens: AccessTokens,
        currentActor: CurrentActor,
    ) = MappedInterceptor(arrayOf("/api/v1/projects/{key}/**"), TokenUse(tokens, currentActor))
}
