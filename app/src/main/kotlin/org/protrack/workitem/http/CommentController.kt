package org.protrack.workitem.http

import org.protrack.common.http.JsonBody
import org.protrack.common.http.PlainId
import org.protrack.common.http.PlainNumber
import org.protrack.common.http.etag
import org.protrack.common.http.expectedRevision
import org.protrack.workitem.Comment
import org.protrack.workitem.Comments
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
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode
import java.time.Instant
import java.util.UUID

/** Kommentar in der API; [actorKind], [principalId] und [tokenId] nennen den Autor. Gelöscht: ohne [body] und [bodyHtml]. */
data class CommentResponse(
    val id: UUID,
    val body: String?,
    val bodyHtml: String?,
    val actorKind: String,
    val principalId: UUID?,
    val tokenId: UUID?,
    val createdAt: Instant,
    val editedAt: Instant?,
    val deletedAt: Instant?,
    val revision: Long,
) {
    companion object {
        fun of(c: Comment) =
            CommentResponse(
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
) {
    /** Alle Kommentare, die ältesten zuerst. */
    @GetMapping
    fun list(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
    ): List<CommentResponse> =
        scope.tickets(key) { actor, projectId -> comments.list(actor, projectId, number.value).map(CommentResponse::of) }

    @PostMapping
    fun add(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @RequestBody node: JsonNode,
    ): ResponseEntity<CommentResponse> =
        scope.tickets(key) { actor, projectId -> answer(comments.add(actor, projectId, number.value, text(node)), HttpStatus.CREATED) }

    @PatchMapping("/{id}")
    fun edit(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody node: JsonNode,
    ): ResponseEntity<CommentResponse> =
        scope.tickets(key) { actor, projectId ->
            answer(comments.edit(actor, projectId, number.value, id.value, expectedRevision(ifMatch), text(node)))
        }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable key: String,
        @PathVariable number: PlainNumber,
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
    ) = scope.tickets(key) { actor, projectId -> comments.delete(actor, projectId, number.value, id.value, expectedRevision(ifMatch)) }

    private fun text(node: JsonNode) = JsonBody(node, setOf("body")).text("body")

    private fun answer(
        comment: Comment,
        status: HttpStatus = HttpStatus.OK,
    ): ResponseEntity<CommentResponse> = ResponseEntity.status(status).eTag(etag(comment.revision)).body(CommentResponse.of(comment))
}
