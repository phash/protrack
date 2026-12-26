package org.protrack.web

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.common.http.TokenAccess
import org.protrack.project.PermissionAction
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

/**
 * Jeder Endpunkt des Servers steht in `token-endpoints.txt`, auch die geschlossenen: Wer einen hinzufügt, entscheidet dort sichtbar, ob ein
 * Token ihn aufrufen darf (Spec S1-7 4.3).
 */
class TokenEndpointListTest : PostgresTestBase() {
    @Autowired lateinit var mappings: List<RequestMappingHandlerMapping>

    @Test
    fun `every endpoint is in the checked-in list with its access for tokens`() {
        assertThat(endpoints(mappings).map { it.line })
            .describedAs("token-endpoints.txt")
            .containsExactlyElementsOf(checkedInEndpoints())
    }

    @Test
    fun `a marked endpoint names an action a token can have and is not an administration path`() {
        for (endpoint in endpoints(mappings).filter { it.action != null }) {
            assertThat(PermissionAction.fromKey(endpoint.action!!)?.agentBlocked).describedAs(endpoint.line).isFalse()
            assertThat(endpoint.path).doesNotStartWith("/api/v1/admin")
        }
    }
}

internal data class Endpoint(
    val method: String,
    val path: String,
    val action: String?,
) {
    val line = "$method $path ${action ?: "closed"}"
}

/** Ein Eintrag je Methode und Pfad; zwei Handler mit gleichem Pfad (etwa nach `Accept`) ergeben zwei gleiche Zeilen. */
internal fun endpoints(mappings: List<RequestMappingHandlerMapping>): List<Endpoint> =
    mappings
        .flatMap { it.handlerMethods.entries }
        .flatMap { (info, handler) ->
            val methods =
                info.methodsCondition.methods
                    .map { it.name }
                    .ifEmpty { listOf("ANY") }
            methods.flatMap { method ->
                info.pathPatternsCondition!!.patternValues.map {
                    Endpoint(method, it, handler.getMethodAnnotation(TokenAccess::class.java)?.action)
                }
            }
        }.sortedWith(compareBy({ it.path }, { it.method }, { it.action }))

internal fun checkedInEndpoints(): List<String> =
    TokenAccess::class.java
        .getResource("/token-endpoints.txt")!!
        .readText()
        .lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
