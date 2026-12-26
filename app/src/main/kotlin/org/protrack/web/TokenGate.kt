package org.protrack.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.protrack.common.http.TokenAccess
import org.protrack.project.PermissionAction
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerExceptionResolver
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

/**
 * Tor für Tokens im Auftrag (Spec S1-7 4.3): Offen ist nur eine Methode mit [TokenAccess]; alles andere ist 403 `token.forbidden` mit
 * `cause: token`, auch unbekannte Pfade, Dateien und der Fehlerpfad. Es steht vor dem Lesen des Körpers. Die Pfade der Administration sperrt
 * schon die Filterkette, gleich wie sie gekennzeichnet sind ([SecurityConfig]).
 *
 * Findet Spring MVC keinen Endpunkt, weil Methode oder Medientyp nicht passen, wirft es vor jedem `HandlerInterceptor`; dafür ist das Tor auch
 * [HandlerExceptionResolver].
 */
@Component
internal class TokenGate(
    private val mappings: ObjectProvider<RequestMappingHandlerMapping>,
) : HandlerInterceptor,
    HandlerExceptionResolver,
    Ordered {
    override fun getOrder() = Ordered.HIGHEST_PRECEDENCE

    override fun preHandle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any,
    ): Boolean {
        if (!isTokenRequest(request) || (handler is HandlerMethod && isOpen(handler))) return true
        forbidToken(response)
        return false
    }

    /** 406 und 415 erfährt ein Token nur an einem Endpunkt, der ihm offen steht. */
    override fun resolveException(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any?,
        ex: Exception,
    ): ModelAndView? {
        if (handler != null || !isTokenRequest(request) || hasOpenEndpoint(request)) return null
        forbidToken(response)
        return ModelAndView()
    }

    /** Eine unbekannte oder für Agenten gesperrte Aktion öffnet nichts. */
    private fun isOpen(handler: HandlerMethod): Boolean {
        val mark = handler.getMethodAnnotation(TokenAccess::class.java) ?: return false
        return PermissionAction.fromKey(mark.action)?.agentBlocked == false
    }

    private fun hasOpenEndpoint(request: HttpServletRequest): Boolean =
        mappings.any { mapping ->
            mapping.handlerMethods.any { (info, handler) ->
                isOpen(handler) &&
                    info.methodsCondition.getMatchingCondition(request) != null &&
                    info.pathPatternsCondition?.getMatchingCondition(request) != null
            }
        }
}

/** Die Ursache `token` heißt: Der Token darf hier nichts, gleich welche Rechte sein Mensch hat. */
internal fun forbidToken(response: HttpServletResponse) =
    Problems.write(response, HttpStatus.FORBIDDEN, Problems.TOKEN_FORBIDDEN, cause = "token")

@Configuration(proxyBeanMethods = false)
internal class TokenGateConfig(
    private val gate: TokenGate,
) : WebMvcConfigurer {
    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(gate).order(Ordered.HIGHEST_PRECEDENCE)
    }
}
