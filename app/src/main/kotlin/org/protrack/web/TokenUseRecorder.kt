package org.protrack.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.protrack.project.AccessTokens
import org.protrack.project.TokenUse
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.handler.MappedInterceptor

/**
 * Hält nach der Anfrage fest, dass der Token in den Projekten gewirkt hat, in die ihn `CurrentActor.entered` ließ, gleich mit welchem
 * Status sie endet (Spec S1-7 4.9). Die Transaktion der Anfrage ist da schon zu Ende, ihre Verbindung zurückgegeben. Zuerst geht die Antwort
 * hinaus: Weder ein Fehler noch eine Sperre hier erreicht den Aufrufer, nur seine nächste Anfrage auf derselben Verbindung zum Server
 * wartete. Eine unbehandelte Ausnahme beantwortet erst danach der Fehlerpfad; diese Antwort wartet mit.
 */
internal class TokenUseRecorder(
    private val tokens: AccessTokens,
) : HandlerInterceptor {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun afterCompletion(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any,
        ex: Exception?,
    ) {
        val use = request.getAttribute(TokenUse.ATTRIBUTE) as? TokenUse ?: return
        // Der Fehlerpfad läuft mit derselben Anfrage noch einmal hier durch.
        request.removeAttribute(TokenUse.ATTRIBUTE)
        // Nach `sendError` schließt Tomcat hier nichts; die Antwort des Fehlerpfads kommt noch.
        if (ex == null) {
            try {
                response.outputStream.close()
            } catch (e: Exception) {
                log.debug("Answer could not be closed before recording the use of a token", e)
            }
        }
        try {
            val leftOut = tokens.recordUse(use.actor, use.projectIds)
            if (leftOut.isNotEmpty()) log.warn("Use of token {} was not recorded in locked projects {}", use.actor.tokenId, leftOut)
        } catch (e: Exception) {
            log.warn("Use of token {} was not recorded in {} projects", use.actor.tokenId, use.projectIds.size, e)
        }
    }
}

@Configuration(proxyBeanMethods = false)
internal class TokenUseConfig {
    @Bean
    fun tokenUseInProjects(tokens: AccessTokens) = MappedInterceptor(null, TokenUseRecorder(tokens))
}
