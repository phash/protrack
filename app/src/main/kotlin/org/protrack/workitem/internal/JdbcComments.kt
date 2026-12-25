package org.protrack.workitem.internal

import org.protrack.common.Actor
import org.protrack.common.UuidV7
import org.protrack.common.isEmptyText
import org.protrack.project.PermissionAction
import org.protrack.workitem.Comment
import org.protrack.workitem.Comments
import org.protrack.workitem.WorkItemException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.util.UUID

/**
 * Kommentare (Spec S1-2a 7.5). Wer schreibt, sperrt erst die Ticketzeile `FOR SHARE`, dann den Kommentar: So steht die Stufe
 * des Tickets fest, während Kommentare am selben Ticket einander nicht aufhalten. Wie in [JdbcWorkItems] gelten die Rechte vor
 * der Sperre, damit ein Unberechtigter nicht wartet, und maßgeblich danach.
 */
@Repository
@Transactional
class JdbcComments(
    private val jdbc: JdbcClient,
    private val tickets: TicketAccess,
    private val richText: RichText,
    private val activity: ActivityLog,
) : Comments {
    @Transactional(readOnly = true)
    override fun list(
        actor: Actor,
        projectId: UUID,
        number: Long,
    ): List<Comment> {
        val visible = tickets.visibleLevels(actor, projectId)
        val ticket = tickets.visibleItem(projectId, number, visible)
        // Die Stufe zählt noch einmal in derselben Anweisung wie der Text, damit ein Stufenwechsel nicht dazwischenkommt.
        return jdbc
            .sql(
                """
                $SELECT
                 WHERE work_item_id = (SELECT w.id FROM work_item w WHERE w.id = :workItemId AND w.security_level_id IN (:visible))
                 ORDER BY created_at, id
                """.trimIndent(),
            ).param("workItemId", ticket.id)
            .param("visible", visible)
            .query { rs, _ -> comment(rs) }
            .list()
    }

    override fun add(
        actor: Actor,
        projectId: UUID,
        number: Long,
        body: String,
    ): Comment {
        checkBody(body)
        val ticketId = tickets.editableItem(actor, projectId, number).id
        val html = richText.render(body)

        lockTicket(ticketId)
        tickets.editableItem(actor, projectId, number)
        val id = UuidV7.generate()
        // clock_timestamp: Wer auf die Sperre gewartet hat, steht auch in der Liste danach.
        jdbc
            .sql(
                """
                INSERT INTO work_item_comment (id, work_item_id, body, body_html, render_version, actor_kind, principal_id, token_id,
                                               created_at)
                VALUES (:id, :workItemId, :body, :html, :renderVersion, :actorKind, CAST(:principalId AS uuid),
                        CAST(:tokenId AS uuid), clock_timestamp())
                """.trimIndent(),
            ).param("id", id)
            .param("workItemId", ticketId)
            .param("body", body)
            .param("html", html)
            .param("renderVersion", RichText.VERSION)
            .param("actorKind", actor.kind.key)
            .param("principalId", actor.principalId)
            .param("tokenId", actor.tokenId)
            .update()
        activity.record(actor, ticketId, ActivityField.COMMENT_ADDED, commentId = id)
        return existing(ticketId, id)
    }

    override fun edit(
        actor: Actor,
        projectId: UUID,
        number: Long,
        id: UUID,
        expectedRevision: Long,
        body: String,
    ): Comment {
        checkBody(body)
        val ticketId = ownComment(actor, projectId, number, id).workItemId
        val html = richText.render(body)

        lockTicket(ticketId)
        lockComment(id)
        val current = ownComment(actor, projectId, number, id)
        checkRevision(current, expectedRevision)
        if (body == current.body) return current

        jdbc
            .sql(
                """
                UPDATE work_item_comment
                   SET body = :body, body_html = :html, render_version = :renderVersion, edited_at = clock_timestamp(),
                       revision = revision + 1
                 WHERE id = :id
                """.trimIndent(),
            ).param("body", body)
            .param("html", html)
            .param("renderVersion", RichText.VERSION)
            .param("id", id)
            .update()
        activity.record(actor, ticketId, ActivityField.COMMENT_EDITED, current.body, body, id)
        return existing(ticketId, id)
    }

    override fun delete(
        actor: Actor,
        projectId: UUID,
        number: Long,
        id: UUID,
        expectedRevision: Long,
    ) {
        val ticketId = deletableComment(actor, projectId, number, id).workItemId

        lockTicket(ticketId)
        lockComment(id)
        checkRevision(deletableComment(actor, projectId, number, id), expectedRevision)

        jdbc
            .sql(
                """
                UPDATE work_item_comment
                   SET body = NULL, body_html = NULL, deleted_at = clock_timestamp(),
                       deleted_by_principal_id = CAST(:principalId AS uuid), revision = revision + 1
                 WHERE id = :id
                """.trimIndent(),
            ).param("principalId", actor.principalId)
            .param("id", id)
            .update()
        activity.record(actor, ticketId, ActivityField.COMMENT_DELETED, commentId = id)
    }

    private fun lockTicket(id: UUID) {
        jdbc
            .sql("SELECT id FROM work_item WHERE id = :id FOR SHARE")
            .param("id", id)
            .query(UUID::class.java)
            .single()
    }

    private fun lockComment(id: UUID) {
        jdbc
            .sql("SELECT id FROM work_item_comment WHERE id = :id FOR UPDATE")
            .param("id", id)
            .query(UUID::class.java)
            .single()
    }

    /** Der Kommentar, wenn der Handelnde ihn bearbeiten darf: am Ticket „bearbeiten“ und selbst der Autor. */
    private fun ownComment(
        actor: Actor,
        projectId: UUID,
        number: Long,
        id: UUID,
    ): Comment {
        val comment = existing(tickets.editableItem(actor, projectId, number).id, id)
        if (!isAuthor(actor, comment)) throw forbidden()
        return comment
    }

    /** Der Kommentar, wenn der Handelnde ihn löschen darf. */
    private fun deletableComment(
        actor: Actor,
        projectId: UUID,
        number: Long,
        id: UUID,
    ): Comment {
        val ticket = tickets.visibleItem(projectId, number, tickets.visibleLevels(actor, projectId))
        val comment = existing(ticket.id, id)
        val own = isAuthor(actor, comment) && ticket.securityLevelId in tickets.clearedLevels(actor, projectId, PermissionAction.EDIT)
        if (!own && !tickets.administers(actor, projectId)) throw forbidden()
        return comment
    }

    private fun isAuthor(
        actor: Actor,
        comment: Comment,
    ) = actor.principalId != null && actor.principalId == comment.principalId

    /** Ein Kommentar eines anderen Tickets oder ein gelöschter antwortet wie ein fehlender. */
    private fun existing(
        ticketId: UUID,
        id: UUID,
    ): Comment =
        jdbc
            .sql("$SELECT WHERE id = :id AND work_item_id = :workItemId AND deleted_at IS NULL")
            .param("id", id)
            .param("workItemId", ticketId)
            .query { rs, _ -> comment(rs) }
            .optional()
            .orElseThrow { WorkItemException("comment.notFound", 404) }

    private fun checkRevision(
        current: Comment,
        expectedRevision: Long,
    ) {
        if (current.revision != expectedRevision) throw WorkItemException("comment.revisionConflict", 412)
    }

    private fun checkBody(body: String) {
        checkStorable(body)
        if (isEmptyText(body)) throw WorkItemException("comment.empty", 400)
        if (codePoints(body) > MAX_BODY) throw WorkItemException("comment.tooLong", 400)
    }

    private companion object {
        const val MAX_BODY = 50_000

        const val SELECT =
            """
            SELECT id, work_item_id, body, body_html, actor_kind, principal_id, token_id, created_at, edited_at, deleted_at, revision
              FROM work_item_comment
            """

        fun comment(rs: ResultSet) =
            Comment(
                id = rs.getObject("id", UUID::class.java),
                workItemId = rs.getObject("work_item_id", UUID::class.java),
                body = rs.getString("body"),
                bodyHtml = rs.getString("body_html"),
                actorKind = actorKind(rs),
                principalId = rs.getObject("principal_id", UUID::class.java),
                tokenId = rs.getObject("token_id", UUID::class.java),
                createdAt = rs.instant("created_at")!!,
                editedAt = rs.instant("edited_at"),
                deletedAt = rs.instant("deleted_at"),
                revision = rs.getLong("revision"),
            )
    }
}
