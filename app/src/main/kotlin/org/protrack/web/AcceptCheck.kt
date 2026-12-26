package org.protrack.web

import jakarta.servlet.DispatcherType
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.HttpMediaTypeNotAcceptableException
import org.springframework.web.accept.ContentNegotiationStrategy
import org.springframework.web.accept.HeaderContentNegotiationStrategy
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.HandlerMapping
import org.springframework.web.servlet.config.annotation.ContentNegotiationConfigurer
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import tools.jackson.databind.json.JsonMapper

/**
 * Was der Aufrufer annimmt, ohne das, was niemand schreiben kann. Ohne diesen Schritt passt `application/json;charset=ISO-8859-1` zu jedem
 * Endpunkt, der Dienst schreibt fest, und erst danach scheitert die Antwort mit 500 (Spec S1-7 4.6).
 *
 * Wer `application/problem+json` annimmt, nimmt auch JSON: Fehler kommen hier immer so, und manche Clients nennen nur diesen Typ.
 */
internal class WritableAccept(
    mapper: JsonMapper,
) : ContentNegotiationStrategy {
    private val header = HeaderContentNegotiationStrategy()
    private val converter = JsonBodyConverter(mapper)

    override fun resolveMediaTypes(request: NativeWebRequest): List<MediaType> {
        val accepted = header.resolveMediaTypes(request).filter { it.qualityValue > 0 && !hasForeignCharset(it) }
        if (accepted.isEmpty()) throw HttpMediaTypeNotAcceptableException(listOf(MediaType.APPLICATION_JSON))
        val takesJson = accepted.any { it.includes(MediaType.APPLICATION_JSON) }
        return if (!takesJson && accepted.any { it.includes(MediaType.APPLICATION_PROBLEM_JSON) }) {
            accepted + MediaType.APPLICATION_JSON
        } else {
            accepted
        }
    }

    /** Den Typ selbst schreibt der Konverter, nur nicht in diesem Zeichensatz. */
    private fun hasForeignCharset(type: MediaType): Boolean {
        if (!type.isConcrete || type.charset == null) return false
        return converter.canWrite(Map::class.java, MediaType(type.type, type.subtype)) && !converter.canWrite(Map::class.java, type)
    }
}

/**
 * Lehnt vor dem Dienst ab, was sonst erst beim Schreiben der Antwort auffiele. Nennt ein Endpunkt seinen Typ mit `produces`, hat Spring MVC
 * schon verglichen; für alle anderen gilt JSON. So fällt auch jeder spätere Endpunkt darunter; wer etwas anderes liefert, muss es nennen.
 */
@Component
internal class AcceptCheck(
    mapper: JsonMapper,
) : HandlerInterceptor {
    private val accept = WritableAccept(mapper)

    override fun preHandle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any,
    ): Boolean {
        val isCall = request.dispatcherType == DispatcherType.REQUEST && request.method != HttpMethod.OPTIONS.name()
        if (handler !is HandlerMethod || !isCall) return true
        if (request.getAttribute(HandlerMapping.PRODUCIBLE_MEDIA_TYPES_ATTRIBUTE) != null) return true
        if (accept.resolveMediaTypes(ServletWebRequest(request)).none { it.isCompatibleWith(MediaType.APPLICATION_JSON) }) {
            throw HttpMediaTypeNotAcceptableException(listOf(MediaType.APPLICATION_JSON))
        }
        request.setAttribute(HandlerMapping.PRODUCIBLE_MEDIA_TYPES_ATTRIBUTE, setOf(MediaType.APPLICATION_JSON))
        return true
    }
}

@Configuration(proxyBeanMethods = false)
internal class AcceptConfig(
    private val mapper: JsonMapper,
) : WebMvcConfigurer {
    override fun configureContentNegotiation(configurer: ContentNegotiationConfigurer) {
        configurer.strategies(listOf(WritableAccept(mapper)))
    }
}
