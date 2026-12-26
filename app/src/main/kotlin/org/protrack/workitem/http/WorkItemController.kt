package org.protrack.workitem.http

import com.fasterxml.jackson.annotation.JsonInclude
import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.Described
import org.protrack.common.http.PageLimit
import org.protrack.common.http.PlainId
import org.protrack.common.http.PlainNumber
import org.protrack.common.http.TokenAccess
import org.protrack.common.http.UnreadBody
import org.protrack.common.http.etag
import org.protrack.common.http.expectedRevision
import org.protrack.platform.Idempotency
import org.protrack.platform.PostRequest
import org.protrack.project.Projects
import org.protrack.workitem.ActivityEntry
import org.protrack.workitem.NewWorkItem
import org.protrack.workitem.WorkItem
import org.protrack.workitem.WorkItemChange
import org.protrack.workitem.WorkItemSummary
import org.protrack.workitem.WorkItems
import org.protrack.workitem.internal.ActivityField
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode
import java.time.Instant
import java.util.UUID

/**
 * Ticket in der API. [levelId] ist die Stufe des Sichtbarkeitsschemas, also dieselbe ID wie in `GET …/security-levels` und wie
 * sie `PUT …/security-level` erwartet; die interne Projektstufe kommt nicht vor. Null nur, wenn die Stufe zwischen dem Lesen
 * des Tickets und ihrem Nachschlagen gelöscht wurde. [fields] bildet die ID eines freien Felds auf seinen Wert ab; leere Felder
 * fehlen (Spec S1-2b 5).
 */
data class WorkItemResponse(
    val id: UUID,
    val number: Long,
    val typeId: UUID,
    val title: String,
    val description: String?,
    val descriptionHtml: String?,
    val parentId: UUID?,
    val parentNumber: Long?,
    val path: String,
    val ownerId: UUID?,
    val reporterId: UUID?,
    val priority: Int?,
    @Described("Stufe wie in `GET /api/v1/projects/{key}/security-levels`.")
    val levelId: UUID?,
    val revision: Long,
    @Described("Werte freier Felder nach Feld-ID; leere fehlen.")
    val fields: Map<UUID, JsonNode>,
) {
    companion object {
        fun of(
            w: WorkItem,
            schemeLevelIds: Map<UUID, UUID>,
        ) = WorkItemResponse(
            w.id,
            w.number,
            w.typeId,
            w.title,
            w.description,
            w.descriptionHtml,
            w.parentId,
            w.parentNumber,
            w.path,
            w.ownerId,
            w.reporterId,
            w.priority,
            schemeLevelIds[w.securityLevelId],
            w.revision,
            w.fields,
        )
    }
}

/** Ticket in einer Liste: [WorkItemResponse] ohne die Felder der Beschreibung (Spec S1-7 4.6). Den ganzen Stand liefert `GET …/{number}`. */
data class WorkItemSummaryResponse(
    val id: UUID,
    val number: Long,
    val typeId: UUID,
    val title: String,
    val parentId: UUID?,
    val parentNumber: Long?,
    val path: String,
    val ownerId: UUID?,
    val reporterId: UUID?,
    val priority: Int?,
    @Described("Stufe wie in `GET /api/v1/projects/{key}/security-levels`.")
    val levelId: UUID?,
    val revision: Long,
    @Described("Werte freier Felder nach Feld-ID; leere fehlen.")
    val fields: Map<UUID, JsonNode>,
) {
    companion object {
        fun of(
            w: WorkItemSummary,
            schemeLevelIds: Map<UUID, UUID>,
        ) = WorkItemSummaryResponse(
            w.id,
            w.number,
            w.typeId,
            w.title,
            w.parentId,
            w.parentNumber,
            w.path,
            w.ownerId,
            w.reporterId,
            w.priority,
            schemeLevelIds[w.securityLevelId],
            w.revision,
            w.fields,
        )
    }
}

/**
 * Eintrag der Historie in der API. Beim Feld `security_level` sind die Werte Stufen des Schemas wie [WorkItemResponse.levelId];
 * null steht dort für eine inzwischen gelöschte Stufe. Bei einem Agenten nennt [agent] die Namen. [truncated] sagt, dass mindestens einer
 * der beiden Werte ein Text über 1 000 Zeichen ist und hier nur mit den ersten 1 000 steht.
 */
data class ActivityResponse(
    val id: UUID,
    val createdAt: Instant,
    val actorKind: String,
    val principalId: UUID?,
    val tokenId: UUID?,
    val field: String,
    val oldValue: Any?,
    val newValue: Any?,
    val causeKind: String,
    val causeWorkItemId: UUID?,
    val commentId: UUID?,
    @Described("`oldValue` oder `newValue` ist ein Text über 1 000 Zeichen; hier stehen nur die ersten 1 000.")
    val truncated: Boolean,
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val agent: AgentResponse?,
) {
    companion object {
        fun of(
            e: ActivityEntry,
            schemeLevelIds: Map<UUID, UUID>,
            agents: Map<UUID, AgentResponse>,
        ): ActivityResponse {
            fun value(raw: Any?) = if (e.field == ActivityField.SECURITY_LEVEL.key) schemeLevelIds[UUID.fromString(raw as String)] else raw
            return ActivityResponse(
                e.id,
                e.createdAt,
                e.actorKind.key,
                e.principalId,
                e.tokenId,
                e.field,
                value(e.oldValue),
                value(e.newValue),
                e.causeKind,
                e.causeWorkItemId,
                e.commentId,
                e.truncated,
                e.tokenId?.let(agents::get),
            )
        }
    }
}

/**
 * Tickets eines Projekts (Spec S1-2a 7.8). Antworten mit einem Ticket tragen `ETag: "<revision>"`; `PATCH` und `PUT` verlangen
 * diesen Wert in `If-Match`. Alle Controller hier legen JSON als Antwort fest, damit eine Anfrage mit anderem `Accept` schon vor
 * dem Schreiben scheitert (406) und nicht danach. Rechte und Sichtbarkeit prüfen [ProjectScope] und [WorkItems].
 */
@RestController
@RequestMapping("/api/v1/projects/{key}/work-items", produces = [MediaType.APPLICATION_JSON_VALUE])
class WorkItemController(
    private val scope: ProjectScope,
    private val items: WorkItems,
    private val projects: Projects,
    private val agents: AgentNames,
    private val idempotency: Idempotency,
) {
    /** Oberste Tickets nach Nummer; die nächste Seite beginnt nach [afterNumber]. */
    @ApiDoc("Oberste Tickets nach Nummer, ohne Beschreibung")
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping
    fun roots(
        @PathVariable key: String,
        @Described("Nummer des letzten Tickets der vorigen Seite.")
        @RequestParam(required = false) afterNumber: PlainNumber?,
        @RequestParam(defaultValue = PageLimit.DEFAULT) limit: PageLimit,
    ): List<WorkItemSummaryResponse> =
        scope.tickets(key) { actor, projectId -> summaries(projectId, items.roots(actor, projectId, afterNumber?.value, limit.value)) }

    /** Wiederholbar mit `Idempotency-Key`, für Tokens Pflicht ([Idempotency]). */
    @ApiDoc("Ticket anlegen", status = 201, etag = true, repeatable = true)
    @ApiErrors(
        "auth.forbidden",
        "type.notFound",
        "workItem.notFound",
        "workItem.typeNotRoot",
        "workItem.typeNotAllowedHere",
        "workItem.levelNotVisible",
        "workItem.tooDeep",
        "workItem.titleInvalid",
        "workItem.descriptionTooLong",
        "workItem.priorityInvalid",
        "workItem.ownerCannotSee",
        "field.unknown",
        "field.valueInvalid",
        "field.required",
    )
    @TokenAccess("create")
    @PostMapping
    fun create(
        @PathVariable key: String,
        @RequestHeader headers: HttpHeaders,
        @RequestBody body: UnreadBody<NewWorkItemBody>,
    ): ResponseEntity<WorkItemResponse> =
        scope.tickets(key) { actor, projectId ->
            idempotency
                .post(
                    PostRequest(actor, projectId, "/work-items", headers, body.node),
                    HttpStatus.CREATED,
                    perform = { items.create(actor, projectId, newItem(body)) },
                    reference = { "${it.number}" },
                    reread = { items.find(actor, projectId, it.toLong()) },
                ).answer(::answer)
        }

    private fun newItem(unread: UnreadBody<NewWorkItemBody>): NewWorkItem {
        val body = unread.read(NewWorkItemBody)
        return NewWorkItem(
            typeId = body[NewWorkItemBody.typeId],
            title = body[NewWorkItemBody.title],
            description = body[NewWorkItemBody.description],
            parentNumber = body[NewWorkItemBody.parentNumber],
            ownerId = body[NewWorkItemBody.ownerId],
            priority = body[NewWorkItemBody.priority],
            fields = body[NewWorkItemBody.fields],
        )
    }

    @ApiDoc("Ein Ticket", etag = true)
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping("/{number}")
    fun get(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
    ): ResponseEntity<WorkItemResponse> = scope.tickets(key) { actor, projectId -> answer(items.find(actor, projectId, number.value)) }

    /**
     * Ein fehlendes Feld bleibt, `null` leert es; der Titel lässt sich nicht leeren. Für jedes freie Feld in `fields` gilt
     * dasselbe, `fields` selbst darf fehlen, aber nicht `null` sein.
     */
    @ApiDoc("Ticket ändern", description = "Ein fehlendes Feld bleibt, `null` leert es.", etag = true)
    @ApiErrors(
        "auth.forbidden",
        "workItem.revisionConflict",
        "workItem.titleInvalid",
        "workItem.descriptionTooLong",
        "workItem.priorityInvalid",
        "workItem.ownerCannotSee",
        "field.unknown",
        "field.valueInvalid",
        "field.required",
    )
    @TokenAccess("edit")
    @PatchMapping("/{number}")
    fun update(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody unread: UnreadBody<WorkItemChangeBody>,
    ): ResponseEntity<WorkItemResponse> =
        scope.tickets(key) { actor, projectId ->
            val revision = expectedRevision(ifMatch)
            val body = unread.read(WorkItemChangeBody)
            val change =
                WorkItemChange(
                    title = body.change(WorkItemChangeBody.title),
                    description = body.change(WorkItemChangeBody.description),
                    ownerId = body.change(WorkItemChangeBody.ownerId),
                    priority = body.change(WorkItemChangeBody.priority),
                    fields = body[WorkItemChangeBody.fields],
                )
            answer(items.update(actor, projectId, number.value, revision, change))
        }

    /** Direkte Kinder, in Seiten wie [roots]. */
    @ApiDoc("Direkte Kinder nach Nummer, ohne Beschreibung")
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping("/{number}/children")
    fun children(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @Described("Nummer des letzten Tickets der vorigen Seite.")
        @RequestParam(required = false) afterNumber: PlainNumber?,
        @RequestParam(defaultValue = PageLimit.DEFAULT) limit: PageLimit,
    ): List<WorkItemSummaryResponse> =
        scope.tickets(key) { actor, projectId ->
            summaries(projectId, items.children(actor, projectId, number.value, afterNumber?.value, limit.value))
        }

    /** `{"parentNumber": 12}` hängt unter Ticket 12, `{"parentNumber": null}` nach oben. */
    @ApiDoc(
        "Ticket mit seinem Teilbaum umhängen",
        description = "Ändert sich dadurch die Stufe, braucht es „verwalten“; Tokens ist das verwehrt.",
        etag = true,
    )
    @ApiErrors(
        "auth.forbidden",
        "workItem.revisionConflict",
        "workItem.moveIntoSubtree",
        "workItem.typeNotRoot",
        "workItem.typeNotAllowedHere",
        "workItem.tooDeep",
    )
    @TokenAccess("edit")
    @PutMapping("/{number}/parent")
    fun move(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody body: UnreadBody<MoveBody>,
    ): ResponseEntity<WorkItemResponse> =
        scope.tickets(key) { actor, projectId ->
            val revision = expectedRevision(ifMatch)
            answer(items.move(actor, projectId, number.value, revision, body.read(MoveBody)[MoveBody.parentNumber]))
        }

    /** `{"levelId": …}` nennt eine Stufe des Sichtbarkeitsschemas des Projekts. */
    @ApiDoc("Stufe eines obersten Containers setzen", etag = true)
    @ApiErrors(
        "auth.forbidden",
        "workItem.revisionConflict",
        "workItem.levelNotRootContainer",
        "workItem.levelUnknown",
        "workItem.levelNotVisible",
    )
    @PutMapping("/{number}/security-level")
    fun setSecurityLevel(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody body: UnreadBody<LevelBody>,
    ): ResponseEntity<WorkItemResponse> =
        scope.tickets(key) { actor, projectId ->
            val revision = expectedRevision(ifMatch)
            answer(items.setSecurityLevel(actor, projectId, number.value, revision, body.read(LevelBody)[LevelBody.levelId]))
        }

    /** Historie, neueste zuerst; [before] ist die ID des letzten Eintrags der vorigen Seite. */
    @ApiDoc("Historie eines Tickets, neueste zuerst")
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping("/{number}/activity")
    fun activity(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @Described("ID des letzten Eintrags der vorigen Seite.")
        @RequestParam(required = false) before: PlainId?,
        @RequestParam(defaultValue = PageLimit.DEFAULT) limit: PageLimit,
    ): List<ActivityResponse> =
        scope.tickets(key) { actor, projectId ->
            val entries = items.activity(actor, projectId, number.value, before?.value, limit.value)
            val levels = projects.schemeLevelIds(projectId)
            val names = agents.of(entries.map { it.tokenId to it.principalId })
            entries.map { ActivityResponse.of(it, levels, names) }
        }

    /** Hier wie in [answer] die Stufen erst nach den Tickets lesen: So fehlt keine, die gerade erst entstanden ist. */
    private fun summaries(
        projectId: UUID,
        found: List<WorkItemSummary>,
    ): List<WorkItemSummaryResponse> {
        val levels = projects.schemeLevelIds(projectId)
        return found.map { WorkItemSummaryResponse.of(it, levels) }
    }

    private fun answer(
        item: WorkItem,
        status: HttpStatus = HttpStatus.OK,
    ): ResponseEntity<WorkItemResponse> =
        ResponseEntity.status(status).eTag(etag(item.revision)).body(WorkItemResponse.of(item, projects.schemeLevelIds(item.projectId)))
}
