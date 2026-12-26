package org.protrack.web

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.common.http.TokenAccess
import org.protrack.project.PermissionAction
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.web.servlet.HandlerMapping
import org.springframework.web.servlet.mvc.method.RequestMappingInfo
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

/**
 * Jeder Endpunkt des Servers steht in `token-endpoints.txt`, auch die geschlossenen: Wer einen hinzufügt, entscheidet dort sichtbar, ob ein
 * Token ihn aufrufen darf (Spec S1-7 4.3).
 */
class TokenEndpointListTest : PostgresTestBase() {
    @Autowired lateinit var handlerMappings: Map<String, HandlerMapping>

    @Autowired lateinit var mappings: List<RequestMappingHandlerMapping>

    @Test
    fun `every endpoint is in the checked-in list with its access for tokens`() {
        assertThat(endpoints(mappings).map { it.line })
            .describedAs("token-endpoints.txt")
            .containsExactlyElementsOf(checkedInEndpoints())
    }

    /** Jede Art, Endpunkte anzumelden, muss bekannt sein: Diese Liste und die der Endpunkte sehen nur, was über eine von ihnen läuft. */
    @Test
    fun `every way to register a handler is known`() {
        assertThat(handlerMappings.keys).containsExactlyInAnyOrder(
            "requestMappingHandlerMapping",
            "beanNameHandlerMapping",
            "routerFunctionMapping",
            "resourceHandlerMapping",
            "welcomePageHandlerMapping",
            "welcomePageNotAcceptableHandlerMapping",
        )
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
    val handler: String,
    val conditions: List<String>,
) {
    val line = (listOf(method, path, action ?: "closed", handler) + conditions).joinToString(" ")
}

/** Ein Eintrag je Methode und Pfad; Handler mit gleichem Pfad unterscheiden sich im Namen und in den Bedingungen. */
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
                    Endpoint(
                        method,
                        it,
                        handler.getMethodAnnotation(TokenAccess::class.java)?.action,
                        "${handler.beanType.simpleName}.${handler.method.name}",
                        conditions(info),
                    )
                }
            }
        }.sortedWith(compareBy({ it.path }, { it.method }, { it.line }))

private fun conditions(info: RequestMappingInfo): List<String> =
    listOf(
        "consumes" to info.consumesCondition.expressions,
        "produces" to info.producesCondition.expressions,
        "params" to info.paramsCondition.expressions,
    ).filter { (_, values) -> values.isNotEmpty() }
        .map { (name, values) -> "$name=" + values.map { "$it" }.sorted().joinToString(",") }

internal fun checkedInEndpoints(): List<String> =
    TokenAccess::class.java
        .getResource("/token-endpoints.txt")!!
        .readText()
        .lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
