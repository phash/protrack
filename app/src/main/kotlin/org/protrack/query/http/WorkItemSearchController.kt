package org.protrack.query.http

import org.protrack.common.Actor
import org.protrack.identity.CurrentAccount
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.ProjectException
import org.protrack.project.Projects
import org.protrack.query.WorkItemSearch
import org.protrack.query.internal.QueryParser
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode
import java.util.UUID

/**
 * Abfragen über Tickets (Spec S1-5 6.4), je Projekt und über alle Projekte, die der Aufrufer ansehen darf. `POST …/query` schreibt
 * nichts; der Körper trägt nur, was für eine Adresse zu lang ist und nicht in Protokolle gehört.
 *
 * Ein unsichtbares Projekt antwortet wie ein unbekannter Schlüssel, 404 `project.notFound`, auch einem Administrator: noch vor der
 * Prüfung des Körpers und ohne auf einen Platz zu warten. [WorkItemSearch] prüft das Recht in seiner Transaktion noch einmal.
 */
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class WorkItemSearchController(
    private val search: WorkItemSearch,
    private val projects: Projects,
    private val access: ProjectAccess,
    private val currentAccount: CurrentAccount,
) {
    @PostMapping("/work-items/query")
    fun query(
        @RequestBody node: JsonNode,
    ): SearchPageResponse = SearchPageResponse.of(search.search(actor(), null, QueryParser.parse(node)))

    @PostMapping("/projects/{key}/work-items/query")
    fun query(
        @PathVariable key: String,
        @RequestBody node: JsonNode,
    ): SearchPageResponse =
        inProject(key) { actor, projectId -> SearchPageResponse.of(search.search(actor, projectId, QueryParser.parse(node))) }

    @GetMapping("/work-items/query-fields")
    fun fields(): List<QueryFieldResponse> = search.fields(actor(), null).map(QueryFieldResponse::of)

    @GetMapping("/projects/{key}/work-items/query-fields")
    fun fields(
        @PathVariable key: String,
    ): List<QueryFieldResponse> = inProject(key) { actor, projectId -> search.fields(actor, projectId).map(QueryFieldResponse::of) }

    @GetMapping("/work-items/query-people")
    fun people(
        @RequestParam(required = false) text: String?,
    ): List<PersonResponse> = search.people(actor(), null, text).map(PersonResponse::of)

    @GetMapping("/projects/{key}/work-items/query-people")
    fun people(
        @PathVariable key: String,
        @RequestParam(required = false) text: String?,
    ): List<PersonResponse> = inProject(key) { actor, projectId -> search.people(actor, projectId, text).map(PersonResponse::of) }

    private fun actor(): Actor = Actor.human(currentAccount.require().id)

    private fun <T> inProject(
        key: String,
        use: (Actor, UUID) -> T,
    ): T {
        val actor = actor()
        val id = projects.findByKey(key)?.id?.takeIf { access.can(actor.principalId!!, it, PermissionAction.VIEW) }
        return use(actor, id ?: throw ProjectException("project.notFound", 404))
    }
}
