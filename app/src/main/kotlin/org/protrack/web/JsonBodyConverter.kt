package org.protrack.web

import org.springframework.boot.http.converter.autoconfigure.ServerHttpMessageConvertersCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.ResolvableType
import org.springframework.http.HttpInputMessage
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import tools.jackson.databind.json.JsonMapper

/**
 * Liest und schreibt JSON wie der Konverter von Spring Boot, den er ersetzt ([JsonBodyConfig]). Zusätzlich gilt eine Zahl, deren Exponent
 * nicht in `BigDecimal` passt (`1e2147483648`), als unlesbarer Körper und damit als 400: Jackson wirft dort eine rohe
 * [NumberFormatException], wenn es Kommazahlen als `BigDecimal` liest, und Spring übersetzt nur Fehler von Jackson.
 */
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

/**
 * Setzt [JsonBodyConverter] an die Stelle des Konverters von Spring Boot, dessen Anpassung (`@Order(0)`) vorher läuft. Als Bean
 * stünde er vor den Konvertern für `String` und `byte[]` und kodierte fertiges JSON ein zweites Mal.
 */
@Configuration(proxyBeanMethods = false)
class JsonBodyConfig {
    @Bean
    fun jsonBodyConverterCustomizer(mapper: JsonMapper) =
        ServerHttpMessageConvertersCustomizer { it.withJsonConverter(JsonBodyConverter(mapper)) }
}
