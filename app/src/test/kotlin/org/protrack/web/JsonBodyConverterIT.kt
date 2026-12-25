package org.protrack.web

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.http.converter.HttpMessageConverter
import org.springframework.mock.http.MockHttpOutputMessage
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter

/** Platz des eigenen JSON-Konverters unter denen, mit denen Spring MVC Antworten schreibt. */
class JsonBodyConverterIT : PostgresTestBase() {
    @Autowired lateinit var adapter: RequestMappingHandlerAdapter

    /** Schreibt [body] wie Spring MVC mit dem ersten Konverter, der es als JSON kann. */
    @Suppress("UNCHECKED_CAST")
    private fun written(body: Any): String {
        val converter = adapter.messageConverters.first { it.canWrite(body.javaClass, MediaType.APPLICATION_JSON) }
        val output = MockHttpOutputMessage()
        (converter as HttpMessageConverter<Any>).write(body, MediaType.APPLICATION_JSON, output)
        return output.bodyAsString
    }

    @Test
    fun `finished JSON as text or bytes is not encoded a second time`() {
        val json = """{"a":1}"""

        assertThat(written(json)).isEqualTo(json)
        assertThat(written(json.toByteArray())).isEqualTo(json)
        assertThat(written(mapOf("a" to 1))).isEqualTo(json)
    }

    @Test
    fun `it replaces the JSON converter of Spring Boot instead of joining it`() {
        val converters = adapter.messageConverters.filter { it.canWrite(Map::class.java, MediaType.APPLICATION_JSON) }

        assertThat(converters.map { it.javaClass.simpleName }).containsExactly("JsonBodyConverter")
    }
}
