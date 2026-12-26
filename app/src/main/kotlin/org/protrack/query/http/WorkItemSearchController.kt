package org.protrack.query.http

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.Described
import org.protrack.common.http.TokenAccess
import org.protrack.common.http.UnreadBody
import org.protrack.project.CurrentActor
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.ProjectException
import org.protrack.project.Projects
import org.protrack.query.QueryException
import org.protrack.query.QueryProblem
import org.protrack.query.WorkItemSearch
import org.protrack.query.internal.QueryParser
import org.protrack.query.internal.SearchBody
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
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
    @ApiDoc("Tickets suchen in allen sichtbaren Projekten", description = "Schreibt nichts und braucht keinen `Idempotency-Key`.")
    @ApiErrors("query.invalid", "query.fieldUnknown", "query.textEmpty", "query.cursorInvalid", "query.tooMany", "query.tooSlow")
    @TokenAccess("view")
    @PostMapping("/work-items/query")
    fun query(
        @RequestBody body: UnreadBody<SearchBody>,
    ): SearchPageResponse {
        val actor = currentActor.require()
        return SearchPageResponse.of(search.search(actor, null, QueryParser.parse(body.node)) { currentActor.entered(actor, it) })
    }

    @ApiDoc("Tickets suchen in einem Projekt", description = "Schreibt nichts und braucht keinen `Idempotency-Key`.")
    @ApiErrors("query.invalid", "query.fieldUnknown", "query.textEmpty", "query.cursorInvalid", "query.tooMany", "query.tooSlow")
    @TokenAccess("view")
    @PostMapping("/projects/{key}/work-items/query")
    fun query(
        @PathVariable key: String,
        @RequestBody body: UnreadBody<SearchBody>,
    ): SearchPageResponse =
        inProject(key) { actor, projectId -> SearchPageResponse.of(search.search(actor, projectId, QueryParser.parse(body.node))) }

    @ApiDoc("Felder, Vergleiche und Auswahl für die Suche in allen sichtbaren Projekten")
    @ApiErrors("query.tooMany", "query.tooSlow")
    @TokenAccess("view")
    @GetMapping("/work-items/query-fields")
    fun fields(): List<QueryFieldResponse> {
        val actor = currentActor.require()
        return search.fields(actor, null) { currentActor.entered(actor, it) }.map(QueryFieldResponse::of)
    }

    @ApiDoc("Felder, Vergleiche und Auswahl für die Suche in einem Projekt")
    @ApiErrors("query.tooMany", "query.tooSlow")
    @TokenAccess("view")
    @GetMapping("/projects/{key}/work-items/query-fields")
    fun fields(
        @PathVariable key: String,
    ): List<QueryFieldResponse> = inProject(key) { actor, projectId -> search.fields(actor, projectId).map(QueryFieldResponse::of) }

    @ApiDoc("Personen oder Tokens zur Auswahl in der Suche in allen sichtbaren Projekten", description = "Höchstens 50, nach Name.")
    @ApiErrors("query.invalid", "query.tooMany", "query.tooSlow")
    @TokenAccess("view")
    @GetMapping("/work-items/query-people")
    fun people(
        @Described("Teil des Namens.")
        @RequestParam(required = false) text: String?,
        @Described("`human` (Vorgabe): Konten. `agent`: Tokens zu `changed.token`.")
        @RequestParam(required = false) kind: String?,
    ): List<PersonResponse> = choice(currentActor.require(), null, text, kind)

    @ApiDoc("Personen oder Tokens zur Auswahl in der Suche in einem Projekt", description = "Höchstens 50, nach Name.")
    @ApiErrors("query.invalid", "query.tooMany", "query.tooSlow")
    @TokenAccess("view")
    @GetMapping("/projects/{key}/work-items/query-people")
    fun people(
        @PathVariable key: String,
        @Described("Teil des Namens.")
        @RequestParam(required = false) text: String?,
        @Described("`human` (Vorgabe): Konten. `agent`: Tokens zu `changed.token`.")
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
