package org.protrack.query.http

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.http.TokenAccess
import org.protrack.project.CurrentActor
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.ProjectException
import org.protrack.project.Projects
import org.protrack.query.QueryException
import org.protrack.query.QueryProblem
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
 * Prüfung des Körpers und ohne auf einen Platz zu warten. Einem Token, dessen Mensch das Projekt sieht, nennt sie stattdessen die Ursache.
 * [WorkItemSearch] prüft das Recht in seiner Transaktion noch einmal.
 */
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class WorkItemSearchController(
    private val search: WorkItemSearch,
    private val projects: Projects,
    private val access: ProjectAccess,
    private val currentActor: CurrentActor,
) {
    @TokenAccess("view")
    @PostMapping("/work-items/query")
    fun query(
        @RequestBody node: JsonNode,
    ): SearchPageResponse {
        val actor = currentActor.require()
        return SearchPageResponse.of(search.search(actor, null, QueryParser.parse(node)) { currentActor.entered(actor, it) })
    }

    @TokenAccess("view")
    @PostMapping("/projects/{key}/work-items/query")
    fun query(
        @PathVariable key: String,
        @RequestBody node: JsonNode,
    ): SearchPageResponse =
        inProject(key) { actor, projectId -> SearchPageResponse.of(search.search(actor, projectId, QueryParser.parse(node))) }

    @TokenAccess("view")
    @GetMapping("/work-items/query-fields")
    fun fields(): List<QueryFieldResponse> {
        val actor = currentActor.require()
        return search.fields(actor, null) { currentActor.entered(actor, it) }.map(QueryFieldResponse::of)
    }

    @TokenAccess("view")
    @GetMapping("/projects/{key}/work-items/query-fields")
    fun fields(
        @PathVariable key: String,
    ): List<QueryFieldResponse> = inProject(key) { actor, projectId -> search.fields(actor, projectId).map(QueryFieldResponse::of) }

    @TokenAccess("view")
    @GetMapping("/work-items/query-people")
    fun people(
        @RequestParam(required = false) text: String?,
        @RequestParam(required = false) kind: String?,
    ): List<PersonResponse> = choice(currentActor.require(), null, text, kind)

    @TokenAccess("view")
    @GetMapping("/projects/{key}/work-items/query-people")
    fun people(
        @PathVariable key: String,
        @RequestParam(required = false) text: String?,
        @RequestParam(required = false) kind: String?,
    ): List<PersonResponse> = inProject(key) { actor, projectId -> choice(actor, projectId, text, kind) }

    /** [kind] `human` (Vorgabe) sind Konten, `agent` Tokens zu `changed.token`; die Namen sind die von `changed.by`. */
    private fun choice(
        actor: Actor,
        projectId: UUID?,
        text: String?,
        kind: String?,
    ): List<PersonResponse> {
        val onScope = { ids: Set<UUID> -> currentActor.entered(actor, ids) }
        return when (kind) {
            null, ActorKind.HUMAN.key -> search.people(actor, projectId, text, onScope).map(PersonResponse::of)
            ActorKind.AGENT.key -> search.agents(actor, projectId, text, onScope).map(PersonResponse::of)
            else -> throw QueryException("query.invalid", 400, "kind", QueryProblem.INVALID_VALUE)
        }
    }

    private fun notFound() = ProjectException("project.notFound", 404)

    private fun <T> inProject(
        key: String,
        use: (Actor, UUID) -> T,
    ): T {
        val actor = currentActor.require()
        val id = projects.findByKey(key)?.id ?: throw notFound()
        if (!access.can(actor, id, PermissionAction.VIEW)) throw access.refusal(actor, id, PermissionAction.VIEW) ?: notFound()
        currentActor.entered(actor, id)
        return use(actor, id)
    }
}
