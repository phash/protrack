package org.protrack.web

import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.apache.tomcat.util.http.InvalidParameterException
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.tomcat.ConfigurableTomcatWebServerFactory
import org.springframework.boot.tomcat.TomcatContextCustomizer
import org.springframework.boot.web.server.WebServerFactoryCustomizer
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.http.HttpStatus
import org.springframework.util.unit.DataSize
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.servlet.HandlerExceptionResolver
import org.springframework.web.servlet.ModelAndView
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader

/**
 * Größter Körper einer Anfrage (Spec S1-7 4.6): darüber 413 `request.tooLarge`. Steht vor der Anmeldung und vor beiden Filterketten. Nennt die
 * Anfrage ihre Länge, wird sie ungelesen abgelehnt; sonst zählt [LimitedRequest] beim Lesen mit.
 *
 * Formulare liest Tomcat an [LimitedRequest] vorbei, sobald jemand nach einem Parameter fragt. Dort gilt dieselbe Grenze aus `application.yaml`.
 */
internal class BodyLimitFilter(
    private val limit: Long,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        if (request.contentLengthLong > limit) return refuseBody(response)
        try {
            chain.doFilter(LimitedRequest(request, limit), response)
        } catch (e: Exception) {
            // Vor Spring MVC, etwa wenn die Prüfung auf CSRF nach einem Parameter fragt.
            if (response.isCommitted || !isTooLarge(request, e)) throw e
            refuseBody(response)
        }
    }
}

/** Der Körper ist länger als erlaubt. */
private class BodyTooLargeException : IOException("request body too large")

private val EXCEEDED: String = BodyLimitFilter::class.java.name + ".exceeded"

private class LimitedRequest(
    request: HttpServletRequest,
    private val limit: Long,
) : HttpServletRequestWrapper(request) {
    private val body by lazy { LimitedBody(super.getInputStream()) }
    private val text by lazy { BufferedReader(InputStreamReader(body, characterEncoding ?: Charsets.ISO_8859_1.name())) }

    override fun getInputStream(): ServletInputStream = body

    override fun getReader(): BufferedReader = text

    /** Einmal über der Grenze, scheitert jedes weitere Lesen auch: Wer den Fehler fängt, bekommt keinen Rest. */
    private inner class LimitedBody(
        private val source: ServletInputStream,
    ) : ServletInputStream() {
        private var seen = 0L

        private fun count(read: Int) {
            seen += read
            if (seen > limit) {
                setAttribute(EXCEEDED, true)
                throw BodyTooLargeException()
            }
        }

        override fun read(): Int {
            count(0)
            return source.read().also { if (it >= 0) count(1) }
        }

        override fun read(
            target: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            count(0)
            return source.read(target, offset, length).also { if (it > 0) count(it) }
        }

        override fun available() = source.available()

        override fun close() = source.close()

        override fun isFinished() = source.isFinished

        override fun isReady() = source.isReady

        override fun setReadListener(listener: ReadListener) = source.setReadListener(listener)
    }
}

/**
 * Das Kennzeichen an der Anfrage gilt auch, wenn jemand den Fehler anders verpackt hat: Jackson macht beim Binden an ein Objekt einen eigenen
 * daraus, und der hieße 400.
 */
private fun isTooLarge(
    request: HttpServletRequest,
    e: Exception,
) = request.getAttribute(EXCEEDED) == true ||
    generateSequence<Throwable>(e) { it.cause }.any {
        it is MaxUploadSizeExceededException ||
            (it is InvalidParameterException && it.errorCode == HttpStatus.CONTENT_TOO_LARGE.value())
    }

private fun refuseBody(response: HttpServletResponse) {
    response.resetBuffer()
    Problems.write(response, HttpStatus.CONTENT_TOO_LARGE, Problems.REQUEST_TOO_LARGE)
}

/** Vor [ProblemHandler], der dieselben Fehler für ungültige Eingaben hält. */
internal class BodyLimitResolver :
    HandlerExceptionResolver,
    Ordered {
    override fun getOrder() = Ordered.HIGHEST_PRECEDENCE

    override fun resolveException(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any?,
        ex: Exception,
    ): ModelAndView? {
        if (response.isCommitted || !isTooLarge(request, ex)) return null
        refuseBody(response)
        return ModelAndView()
    }
}

@Configuration(proxyBeanMethods = false)
internal class BodyLimitConfig {
    @Bean
    fun bodyLimitFilter(
        @Value("\${protrack.max-body-size}") limit: DataSize,
    ) = FilterRegistrationBean(BodyLimitFilter(limit.toBytes())).apply { order = Ordered.HIGHEST_PRECEDENCE }

    @Bean
    fun bodyLimitResolver() = BodyLimitResolver()

    /** Sonst bräche Tomcat die Verbindung nach einem zu großen Formular ab, statt den Rest bis `max-swallow-size` anzunehmen. */
    @Bean
    fun readableRefusal() =
        WebServerFactoryCustomizer<ConfigurableTomcatWebServerFactory> { factory ->
            factory.addContextCustomizers(TomcatContextCustomizer { it.swallowAbortedUploads = true })
        }
}
