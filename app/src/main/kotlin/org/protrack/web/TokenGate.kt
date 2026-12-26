package org.protrack.web

import jakarta.servlet.DispatcherType
import jakarta.servlet.RequestDispatcher
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.protrack.common.http.TokenAccess
import org.protrack.project.PermissionAction
import org.protrack.project.RefusalCause
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.ErrorResponse
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerExceptionResolver
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.handler.MappedInterceptor
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

/**
 * Tor für Tokens im Auftrag (Spec S1-7 4.3): Offen ist nur eine Methode mit [TokenAccess]; alles andere ist 403 `token.forbidden` mit
 * `cause: token`, auch unbekannte Pfade und Dateien. Es steht vor dem Lesen des Körpers. Die Pfade der Administration sperrt
 * schon die Filterkette, gleich wie sie gekennzeichnet sind ([SecurityConfig]).
 *
 * Findet Spring MVC keinen Endpunkt, weil Methode oder Medientyp nicht passen, wirft es vor jedem `HandlerInterceptor`; dafür ist das Tor auch
 * [HandlerExceptionResolver].
 *
 * Im Fehlerpfad antwortet immer das Tor selbst, ohne Einzelheiten: Ein Fehler des Servers bleibt 500, ein Fehler der Anfrage an einem offenen
 * Endpunkt behält seinen Status. Sonst hielte ein Agent beides für ein fehlendes Recht.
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
        if (!isTokenRequest(request)) return true
        when {
            request.dispatcherType == DispatcherType.ERROR -> {
                answerError(request, response)
            }

            handler is HandlerMethod && isOpen(handler) -> {
                request.setAttribute(PASSED, true)
                return true
            }

            else -> {
                forbidToken(response)
            }
        }
        return false
    }

    private fun answerError(
        request: HttpServletRequest,
        response: HttpServletResponse,
    ) = when {
        isServerError(request) -> failToken(response)

        request.getAttribute(
            PASSED,
        ) == true -> Problems.write(response, HttpStatus.valueOf(errorStatus(request)!!), Problems.REQUEST_INVALID)

        else -> forbidToken(response)
    }

    /**
     * 405, 406, 415 und fehlende Parameter erfährt ein Token nur an einem Endpunkt, der ihm offen steht. Andere Ausnahmen sind Fehler des
     * Servers und gehen weiter.
     */
    override fun resolveException(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any?,
        ex: Exception,
    ): ModelAndView? {
        val isAboutRequest = (ex as? ErrorResponse)?.statusCode?.is4xxClientError == true
        if (handler != null || !isAboutRequest || !isTokenRequest(request)) return null
        if (hasOpenEndpoint(request)) {
            request.setAttribute(PASSED, true)
            return null
        }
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

    private companion object {
        /** Die Anfrage erreichte einen Endpunkt, der ihr offen steht. */
        val PASSED: String = TokenGate::class.java.name + ".passed"
    }
}

private fun errorStatus(request: HttpServletRequest): Int? =
    (request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) as? Int)?.takeIf { HttpStatus.resolve(it)?.is4xxClientError == true }

/** Fehlerpfad (`ERROR`) nach einem Fehler des Servers, dazu zählt jeder unbekannte Status. */
internal fun isServerError(request: HttpServletRequest): Boolean =
    request.dispatcherType == DispatcherType.ERROR && errorStatus(request) == null

internal fun failToken(response: HttpServletResponse) = Problems.write(response, HttpStatus.INTERNAL_SERVER_ERROR, Problems.SERVER_ERROR)

/** Vom Tor: Der Token darf hier nichts, gleich welche Rechte sein Mensch hat. Eine Aktion, die ihm fehlte, gibt es dann nicht. */
internal fun forbidToken(
    response: HttpServletResponse,
    reason: RefusalCause = RefusalCause.TOKEN,
    action: String? = null,
) = Problems.write(response, HttpStatus.FORBIDDEN, Problems.TOKEN_FORBIDDEN, reason.key, action)

@Configuration(proxyBeanMethods = false)
internal class TokenGateConfig {
    /**
     * Als [MappedInterceptor] ohne Muster findet jedes `HandlerMapping` von Spring das Tor selbst, auch ein eigenes. `WebMvcConfigurer` erreichte
     * nur die, die Spring MVC und Spring Boot anlegen. Nicht erfasst sind eigene Servlets und Filter, die selbst antworten: Vor ihnen steht für
     * Tokens nur die Filterkette, und die lässt jeden gültigen durch.
     *
     * [AcceptCheck] steckt mit darin, weil es erst nach dem Tor fragen darf: Ein gesperrter Endpunkt antwortet einem Token auf alles mit 403.
     */
    @Bean
    fun tokenGateEverywhere(
        gate: TokenGate,
        accept: AcceptCheck,
    ): MappedInterceptor {
        val both =
            object : HandlerInterceptor {
                override fun preHandle(
                    request: HttpServletRequest,
                    response: HttpServletResponse,
                    handler: Any,
                ) = gate.preHandle(request, response, handler) && accept.preHandle(request, response, handler)
            }
        return MappedInterceptor(null, null, both)
    }
}
