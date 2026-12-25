package org.protrack.web

import org.springframework.core.ResolvableType
import org.springframework.http.HttpInputMessage
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * Liest und schreibt JSON wie der Konverter von Spring Boot, dessen Platz er einnimmt. Zusätzlich gilt eine Zahl, deren Exponent
 * nicht in `BigDecimal` passt (`1e2147483648`), als unlesbarer Körper und damit als 400: Jackson wirft dort eine rohe
 * [NumberFormatException], wenn es Kommazahlen als `BigDecimal` liest, und Spring übersetzt nur Fehler von Jackson.
 */
@Component
class JsonBodyConverter(
    mapper: JsonMapper,
) : JacksonJsonHttpMessageConverter(mapper) {
    override fun read(
        type: ResolvableType,
        inputMessage: HttpInputMessage,
        hints: MutableMap<String, Any>?,
    ): Any = readable(inputMessage) { super.read(type, inputMessage, hints) }

    override fun readInternal(
        clazz: Class<*>,
        inputMessage: HttpInputMessage,
    ): Any = readable(inputMessage) { super.readInternal(clazz, inputMessage) }

    private fun <T> readable(
        inputMessage: HttpInputMessage,
        read: () -> T,
    ): T =
        try {
            read()
        } catch (e: NumberFormatException) {
            throw HttpMessageNotReadableException("JSON number out of range", e, inputMessage)
        }
}
