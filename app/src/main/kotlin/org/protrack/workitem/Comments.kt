package org.protrack.workitem

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import java.time.Instant
import java.util.UUID

/**
 * Kommentar an einem Ticket (Spec S1-2a 7.1). [body] ist der Markdown-Quelltext, [bodyHtml] das daraus bereinigte HTML; bei
 * einem gelöschten Kommentar ([deletedAt] gesetzt) sind beide null. [actorKind], [principalId] und [tokenId] nennen, wer ihn
 * geschrieben hat; spätere Bearbeiter stehen in der Historie.
 */
data class Comment(
    val id: UUID,
    val workItemId: UUID,
    val body: String?,
    val bodyHtml: String?,
    val actorKind: ActorKind,
    val principalId: UUID?,
    val tokenId: UUID?,
    val createdAt: Instant,
    val editedAt: Instant?,
    val deletedAt: Instant?,
    val revision: Long,
)

/**
 * Kommentare (Spec S1-2a 7.5). Projekt und Ticket antworten wie in [WorkItems]: `project.notFound` und `workItem.notFound`
 * 404, `auth.forbidden` 403. Autor ist der Auftraggeber: Ein Mensch bearbeitet und löscht auch, was seine Agenten schrieben, und sie bleiben
 * als Verfasser stehen. Ein Agent bearbeitet und löscht nur Kommentare desselben Tokens; „verwalten“ hilft ihm nie (Spec S1-7 4.3).
 *
 * Texte: `comment.empty` 400 (nur Leerraum), `comment.tooLong` 400 (über 50 000 Zeichen), `request.invalid` 400
 * (U+0000 oder ein halbes Ersatzpaar). `comment.notFound` 404: kein Kommentar dieses Tickets oder schon gelöscht.
 * `comment.revisionConflict` 412.
 */
interface Comments {
    /**
     * Kommentare, auch gelöschte (ohne Text), die ältesten zuerst; braucht „ansehen“ am Ticket. [after] ist die ID des letzten Kommentars der
     * vorigen Seite, auch eines inzwischen gelöschten; mit einer ID, die kein Kommentar dieses Tickets ist, bleibt die Liste leer. [after] ist zum
     * Blättern da, nicht um neuen Kommentaren zu folgen: Zwei gleichzeitige Transaktionen können in anderer Reihenfolge sichtbar werden, als
     * ihre Kommentare hier stehen. [limit] 1 bis 100, sonst `request.invalid` 400.
     */
    fun list(
        actor: Actor,
        projectId: UUID,
        number: Long,
        after: UUID?,
        limit: Int,
    ): List<Comment>

    /** Ein nicht gelöschter Kommentar des Tickets, sonst `comment.notFound` 404; braucht „ansehen“ am Ticket. */
    fun find(
        actor: Actor,
        projectId: UUID,
        number: Long,
        id: UUID,
    ): Comment

    /** Braucht „bearbeiten“ am Ticket. Die Revision des Tickets bleibt. */
    fun add(
        actor: Actor,
        projectId: UUID,
        number: Long,
        body: String,
    ): Comment

    /** Nur der Autor, mit „bearbeiten“ am Ticket. Derselbe Text ändert nichts. */
    fun edit(
        actor: Actor,
        projectId: UUID,
        number: Long,
        id: UUID,
        expectedRevision: Long,
        body: String,
    ): Comment

    /** Der Autor mit „bearbeiten“ am Ticket oder wer das Projekt verwaltet. Die Zeile bleibt ohne Text. */
    fun delete(
        actor: Actor,
        projectId: UUID,
        number: Long,
        id: UUID,
        expectedRevision: Long,
    )
}
