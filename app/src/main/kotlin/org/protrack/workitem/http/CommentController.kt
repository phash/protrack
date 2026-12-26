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
import org.protrack.workitem.Comment
import org.protrack.workitem.Comments
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

/**
 * Kommentar in der API; [actorKind], [principalId] und [tokenId] nennen den Autor, bei einem Agenten [agent] dazu die Namen. Gelöscht: ohne
 * [body] und [bodyHtml].
 */
data class CommentResponse(
    val id: UUID,
    @Described("Markdown; `null` bei einem gelöschten Kommentar.")
    val body: String?,
    val bodyHtml: String?,
    val actorKind: String,
    val principalId: UUID?,
    val tokenId: UUID?,
    val createdAt: Instant,
    val editedAt: Instant?,
    val deletedAt: Instant?,
    val revision: Long,
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val agent: AgentResponse?,
) {
    companion object {
        fun of(
            c: Comment,
            agents: Map<UUID, AgentResponse>,
        ) = CommentResponse(
            c.id,
            c.body,
            c.bodyHtml,
            c.actorKind.key,
            c.principalId,
            c.tokenId,
            c.createdAt,
            c.editedAt,
            c.deletedAt,
            c.revision,
            c.tokenId?.let(agents::get),
        )
    }
}

/**
 * Kommentare eines Tickets (Spec S1-2a 7.5, 7.8). Antworten mit einem Kommentar tragen `ETag: "<revision>"` des Kommentars,
 * nicht des Tickets; `PATCH` und `DELETE` verlangen diesen Wert in `If-Match`.
 */
@RestController
@RequestMapping("/api/v1/projects/{key}/work-items/{number}/comments", produces = [MediaType.APPLICATION_JSON_VALUE])
class CommentController(
    private val scope: ProjectScope,
    private val comments: Comments,
    private val agents: AgentNames,
    private val idempotency: Idempotency,
) {
    /** Kommentare, die ältesten zuerst; [after] ist die ID des letzten Kommentars der vorigen Seite. */
    @ApiDoc("Kommentare eines Tickets, die ältesten zuerst")
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping
    fun list(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @Described(
            "ID des letzten Kommentars der vorigen Seite. Nur zum Blättern: Wer damit auf neue Kommentare wartet, verpasst welche, denn " +
                "ein gleichzeitig geschriebener kann davor einsortiert sein.",
        )
        @RequestParam(required = false) after: PlainId?,
        @RequestParam(defaultValue = PageLimit.DEFAULT) limit: PageLimit,
    ): List<CommentResponse> =
        scope.tickets(key) { actor, projectId ->
            responses(comments.list(actor, projectId, number.value, after?.value, limit.value))
        }

    /** Wiederholbar mit `Idempotency-Key`, für Tokens Pflicht ([Idempotency]). */
    @ApiDoc("Kommentar schreiben", status = 201, etag = true, repeatable = true)
    @ApiErrors("auth.forbidden", "comment.empty", "comment.tooLong", "comment.notFound")
    @TokenAccess("edit")
    @PostMapping
    fun add(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @RequestHeader headers: HttpHeaders,
        @RequestBody body: UnreadBody<CommentBody>,
    ): ResponseEntity<CommentResponse> =
        scope.tickets(key) { actor, projectId ->
            idempotency
                .post(
                    PostRequest(actor, projectId, "/work-items/${number.value}/comments", headers, body.node),
                    HttpStatus.CREATED,
                    perform = { comments.add(actor, projectId, number.value, text(body)) },
                    reference = { "${it.id}" },
                    reread = { comments.find(actor, projectId, number.value, UUID.fromString(it)) },
                ).answer(::answer)
        }

    @ApiDoc("Kommentar ändern", description = "Ein Token ändert nur eigene Kommentare.", etag = true)
    @ApiErrors("auth.forbidden", "comment.notFound", "comment.revisionConflict", "comment.empty", "comment.tooLong")
    @TokenAccess("edit")
    @PatchMapping("/{id}")
    fun edit(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody body: UnreadBody<CommentBody>,
    ): ResponseEntity<CommentResponse> =
        scope.tickets(key) { actor, projectId ->
            answer(comments.edit(actor, projectId, number.value, id.value, expectedRevision(ifMatch), text(body)))
        }

    @ApiDoc("Kommentar löschen", description = "Ein Token löscht nur eigene Kommentare. Der Platz in der Liste bleibt, ohne Text.")
    @ApiErrors("auth.forbidden", "comment.notFound", "comment.revisionConflict")
    @TokenAccess("edit")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
    ) = scope.tickets(key) { actor, projectId -> comments.delete(actor, projectId, number.value, id.value, expectedRevision(ifMatch)) }

    private fun text(body: UnreadBody<CommentBody>) = body.read(CommentBody)[CommentBody.body]

    private fun answer(
        comment: Comment,
        status: HttpStatus = HttpStatus.OK,
    ): ResponseEntity<CommentResponse> {
        val body = responses(listOf(comment)).single()
        return ResponseEntity.status(status).eTag(etag(comment.revision)).body(body)
    }

    private fun responses(found: List<Comment>): List<CommentResponse> {
        val names = agents.of(found.map { it.tokenId to it.principalId })
        return found.map { CommentResponse.of(it, names) }
    }
}
