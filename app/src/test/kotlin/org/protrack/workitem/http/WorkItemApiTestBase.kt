package org.protrack.workitem.http

import jakarta.servlet.http.Cookie
import org.protrack.project.PermissionAction.ADMINISTER
import org.protrack.project.PermissionAction.CREATE
import org.protrack.project.PermissionAction.DEPLOY_WORKFLOW
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.TRANSITION
import org.protrack.project.PermissionAction.VIEW
import org.protrack.project.http.ApiTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.HttpMethod
import org.springframework.test.web.servlet.MvcResult
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

/** Projekte, Benutzer und Typen für die HTTP-Tests der Tickets und Typen. */
abstract class WorkItemApiTestBase : ApiTestBase() {
    @Autowired lateinit var mapper: JsonMapper

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    lateinit var mappings: RequestMappingHandlerMapping

    /**
     * Projekt `PT` mit den Stufen public und internal: `lea` darf alles und sieht beide Stufen, `mia` darf ansehen, anlegen,
     * bearbeiten und den Status ändern und `vic` nur ansehen, beide nur bis public. `otto` hat keine Rolle, `root` ist Administrator ohne
     * Mitgliedschaft.
     */
    protected inner class Setup {
        private val lead = data.role("lead")
        private val member = data.role("member")
        private val viewer = data.role("viewer")
        private val permissions =
            data.permissionScheme(
                "std",
                mapOf(
                    lead to setOf(VIEW, CREATE, EDIT, TRANSITION, DEPLOY_WORKFLOW, ADMINISTER),
                    member to setOf(VIEW, CREATE, EDIT, TRANSITION),
                    viewer to setOf(VIEW),
                ),
            )
        val security = data.securityScheme("std", listOf("public", "internal"), mapOf(lead to 1))
        val project = data.project("PT", permissions, security.id)
        val epic = data.type("epic", setOf("container"))
        val story = data.type("story", parents = setOf(epic))
        val subtask = data.type("subtask", setOf("subitem"), parents = setOf(story))
        val leaId = person("lea", lead)
        val miaId = person("mia", member)
        val vicId = person("vic", viewer)
        val lea = loggedIn("lea")
        val mia = loggedIn("mia")

        init {
            active("otto")
            active("root", isAdmin = true)
        }

        private fun person(
            login: String,
            role: UUID,
        ): UUID {
            val id = active(login).id
            val group = data.group("$login-g")
            data.groupMember(group, id)
            data.member(project.id, role, group)
            return id
        }

        /** Legt über die API ein Ticket an und liefert seine Nummer. */
        fun ticket(
            type: UUID = epic,
            parent: Long? = null,
            title: String = "T",
        ): Long {
            val result = call(HttpMethod.POST, ITEMS, lea, """{"typeId":"$type","title":"$title","parentNumber":$parent}""")
            check(result.status == 201) { result.json }
            return result.tree["number"].longValue()
        }

        /** Oberster Container mit einem Kind, beide auf internal; liefert die Nummer des Containers. */
        fun hiddenTicket(): Long {
            val number = ticket()
            ticket(story, number)
            val body = """{"levelId":"${security.levelIds[1]}"}"""
            check(call(HttpMethod.PUT, "$ITEMS/$number/security-level", lea, body, ifMatch = "\"1\"").status == 200)
            return number
        }
    }

    protected val MvcResult.tree: JsonNode get() = mapper.readTree(json)

    protected val MvcResult.etag: String? get() = response.getHeader("ETag")

    protected fun get(
        path: String,
        cookie: Cookie,
    ) = call(HttpMethod.GET, path, cookie)

    /** Alle Paare aus Methode und Pfadmuster der Anwendung, deren Muster mit [prefix] beginnt, ohne [prefix]. */
    protected fun mappedPaths(prefix: String): Set<Pair<HttpMethod, String>> =
        mappings.handlerMethods.keys
            .flatMap { info -> info.patternValues.flatMap { p -> info.methodsCondition.methods.map { it.asHttpMethod() to p } } }
            .filter { (_, pattern) -> pattern.startsWith(prefix) }
            .map { (method, pattern) -> method to pattern.removePrefix(prefix) }
            .toSet()

    protected companion object {
        const val ITEMS = "/api/v1/projects/PT/work-items"
    }
}
