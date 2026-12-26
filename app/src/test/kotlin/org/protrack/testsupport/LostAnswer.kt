package org.protrack.testsupport

import org.springframework.boot.test.context.TestComponent
import org.springframework.core.MethodParameter
import org.springframework.http.MediaType
import org.springframework.http.converter.HttpMessageConverter
import org.springframework.http.server.ServerHttpRequest
import org.springframework.http.server.ServerHttpResponse
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice

/**
 * Lässt die Antwort auf eine Anfrage mit der Kopfzeile [HEADER] erst scheitern, wenn sie geschrieben werden soll: Der Dienst ist fertig, seine
 * Transaktion festgeschrieben, und der Aufrufer bekommt 500. Nur in Tests, die es mit `@Import` nennen.
 */
@TestComponent
@ControllerAdvice
class LostAnswer : ResponseBodyAdvice<Any> {
    override fun supports(
        returnType: MethodParameter,
        converterType: Class<out HttpMessageConverter<*>>,
    ) = true

    override fun beforeBodyWrite(
        body: Any?,
        returnType: MethodParameter,
        selectedContentType: MediaType,
        selectedConverterType: Class<out HttpMessageConverter<*>>,
        request: ServerHttpRequest,
        response: ServerHttpResponse,
    ): Any? {
        check(HEADER !in request.headers.headerNames()) { "answer lost on purpose" }
        return body
    }

    companion object {
        const val HEADER = "X-Test-Lose-Answer"
    }
}
