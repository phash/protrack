package org.protrack.workitem.internal

import org.protrack.common.Actor
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.workitem.WorkItem
import org.protrack.workitem.WorkItemException
import org.protrack.workitem.WorkItemSummary
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.sql.ResultSet
import java.util.UUID

/**
 * Tickets lesen mit den Rechten eines Handelnden (Spec S1-2a 7.5), gemeinsam für Tickets und Kommentare. Läuft in der
 * Transaktion des Aufrufers.
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class TicketAccess(
    private val jdbc: JdbcClient,
    private val access: ProjectAccess,
    private val json: JsonMapper,
) {
    /**
     * Stufen, die der Handelnde sieht, nie leer; ohne „ansehen“ antwortet das Projekt wie ein fehlendes. Hier und unten erfährt ein Agent
     * stattdessen, woran es liegt ([ProjectAccess.refusal]).
     */
    fun visibleLevels(
        actor: Actor,
        projectId: UUID,
    ): Set<UUID> =
        clearedLevels(actor, projectId, PermissionAction.VIEW).ifEmpty {
            throw access.refusal(actor, projectId, PermissionAction.VIEW) ?: WorkItemException("project.notFound", 404)
        }

    fun clearedLevels(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ): Set<UUID> = access.clearedLevels(actor, projectId, action)

    /** Das Ticket, wenn der Handelnde es sieht (sonst 404) und bearbeiten darf (sonst 403). */
    fun editableItem(
        actor: Actor,
        projectId: UUID,
        number: Long,
    ): WorkItem = permittedItem(actor, projectId, number, PermissionAction.EDIT)

    /** Das Ticket, wenn der Handelnde es sieht (sonst 404) und an ihm [action] darf (sonst 403). */
    fun permittedItem(
        actor: Actor,
        projectId: UUID,
        number: Long,
        action: PermissionAction,
    ): WorkItem {
        val item = visibleItem(projectId, number, visibleLevels(actor, projectId))
        if (item.securityLevelId !in clearedLevels(actor, projectId, action)) {
            throw refused(actor, projectId, action, item.securityLevelId)
        }
        return item
    }

    /** Das Ticket, wenn der Handelnde es sieht (sonst 404) und das Projekt verwalten darf (sonst 403). */
    fun administeredItem(
        actor: Actor,
        projectId: UUID,
        number: Long,
    ): WorkItem {
        val item = visibleItem(projectId, number, visibleLevels(actor, projectId))
        requireAdminister(actor, projectId)
        return item
    }

    fun requireAdminister(
        actor: Actor,
        projectId: UUID,
    ) {
        if (!administers(actor, projectId)) throw refused(actor, projectId, PermissionAction.ADMINISTER)
    }

    /** Dem Handelnden fehlt [action], an der Stufe [levelId] oder an jeder: `auth.forbidden` 403, für Agenten mit Ursache. */
    fun refused(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
        levelId: UUID? = null,
    ): RuntimeException = access.refusal(actor, projectId, action, levelId) ?: forbidden()

    fun administers(
        actor: Actor,
        projectId: UUID,
    ): Boolean = access.can(actor, projectId, PermissionAction.ADMINISTER)

    /** Ein Ticket mit einer Stufe außerhalb von [visible] antwortet wie ein fehlendes. */
    fun visibleItem(
        projectId: UUID,
        number: Long,
        visible: Set<UUID>,
    ): WorkItem =
        jdbc
            .sql("$SELECT WHERE w.project_id = :projectId AND w.number = :number AND w.security_level_id IN (:visible)")
            .param("projectId", projectId)
            .param("number", number)
            .param("visible", visible)
            .query { rs, _ -> workItem(rs) }
            .optional()
            .orElseThrow { WorkItemException("workItem.notFound", 404) }

    /** Ticket aus einer Zeile von [SELECT]. */
    fun workItem(rs: ResultSet) =
        with(summary(rs)) {
            WorkItem(
                id = id,
                projectId = projectId,
                number = number,
                typeId = typeId,
                title = title,
                description = rs.getString("description"),
                descriptionHtml = rs.getString("description_html"),
                parentId = parentId,
                parentNumber = parentNumber,
                path = path,
                ownerId = ownerId,
                reporterId = reporterId,
                priority = priority,
                securityLevelId = securityLevelId,
                revision = revision,
                fields = fields,
            )
        }

    /** Ticket aus einer Zeile von [SELECT_SUMMARY]. */
    fun summary(rs: ResultSet) =
        WorkItemSummary(
            id = rs.getObject("id", UUID::class.java),
            projectId = rs.getObject("project_id", UUID::class.java),
            number = rs.getLong("number"),
            typeId = rs.getObject("type_id", UUID::class.java),
            title = rs.getString("title"),
            parentId = rs.getObject("parent_id", UUID::class.java),
            parentNumber = rs.getObject("parent_number", Long::class.javaObjectType),
            path = rs.getString("path"),
            ownerId = rs.getObject("owner_id", UUID::class.java),
            reporterId = rs.getObject("reporter_id", UUID::class.java),
            priority = rs.getObject("priority", Int::class.javaObjectType),
            securityLevelId = rs.getObject("security_level_id", UUID::class.java),
            revision = rs.getLong("revision"),
            fields = rs.getString("fields")?.let(::fields).orEmpty(),
        )

    private fun fields(raw: String): Map<UUID, JsonNode> =
        json.readTree(raw).properties().associate { (id, value) -> UUID.fromString(id) to value }

    companion object {
        /** `fields` enthält nur Werte von Feldern, die am Typ im Projekt gebunden sind (Spec S1-2b 6.2). */
        const val SELECT_SUMMARY =
            """
            SELECT w.id, w.project_id, w.number, w.type_id, w.title, w.parent_id, p.number AS parent_number, w.path::text AS path,
                   w.owner_id, w.reporter_id, w.priority, w.security_level_id, w.revision,
                   (SELECT jsonb_object_agg(v.key, v.value)
                      FROM jsonb_each(w.custom) v
                      JOIN field_binding b ON b.type_id = w.type_id AND b.field_id::text = v.key
                     WHERE b.project_id IS NULL OR b.project_id = w.project_id)::text AS fields
              FROM work_item w
              LEFT JOIN work_item p ON p.id = w.parent_id
            """

        const val SELECT =
            """
            SELECT w.id, w.project_id, w.number, w.type_id, w.title, w.description, w.description_html, w.parent_id,
                   p.number AS parent_number, w.path::text AS path, w.owner_id, w.reporter_id, w.priority,
                   w.security_level_id, w.revision,
                   (SELECT jsonb_object_agg(v.key, v.value)
                      FROM jsonb_each(w.custom) v
                      JOIN field_binding b ON b.type_id = w.type_id AND b.field_id::text = v.key
                     WHERE b.project_id IS NULL OR b.project_id = w.project_id)::text AS fields
              FROM work_item w
              LEFT JOIN work_item p ON p.id = w.parent_id
            """
    }
}
