package org.protrack.openapi

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.OpenApiFile
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.errorStatus
import org.protrack.testsupport.rootDir
import org.springdoc.webmvc.api.OpenApiWebMvcResource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.test.context.TestPropertySource
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import tools.jackson.core.util.DefaultIndenter
import tools.jackson.core.util.DefaultPrettyPrinter
import tools.jackson.databind.json.JsonMapper
import java.util.Locale
import kotlin.io.path.createParentDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** `docs/api/openapi.json` entspricht dem Code (Spec S1-7 4.7). */
@TestPropertySource(properties = ["springdoc.use-fqn=true"])
class OpenApiFileTest : PostgresTestBase() {
    @Autowired lateinit var springdoc: OpenApiWebMvcResource

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    lateinit var mappings: RequestMappingHandlerMapping

    @Test
    fun `the checked-in description matches the code`() {
        val current = rootDir.resolve("app/build/openapi.json")
        current.createParentDirectories().writeText(generated())

        val isCurrent = OpenApiFile.path.exists() && OpenApiFile.path.readText() == current.readText()
        assertThat(isCurrent)
            .describedAs(
                "docs/api/openapi.json is out of date. This run wrote the current one; take it over with\n" +
                    "  ./gradlew :app:openApiTest; cp app/build/openapi.json docs/api/openapi.json",
            ).isTrue()
    }

    @Test
    fun `a second run gives the same text`() {
        assertThat(generated()).isEqualTo(generated())
    }

    private fun generated(): String {
        val raw = springdoc.openapiJson(MockHttpServletRequest("GET", "/v3/api-docs"), "/v3/api-docs", Locale.ROOT)
        val mapper = JsonMapper()
        val document = OpenApiDocument(mapper.readTree(raw), mappings.handlerMethods, errorStatus).build()
        val lines = DefaultPrettyPrinter().withObjectIndenter(DefaultIndenter("  ", "\n"))
        return mapper.writer().with(lines).writeValueAsString(document) + "\n"
    }
}
