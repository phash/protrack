package org.protrack.workitem.internal

import org.protrack.common.Actor
import org.protrack.common.UuidV7
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.Projects
import org.protrack.workitem.Change
import org.protrack.workitem.NewWorkItem
import org.protrack.workitem.WorkItem
import org.protrack.workitem.WorkItemChange
import org.protrack.workitem.WorkItemException
import org.protrack.workitem.WorkItemNumbers
import org.protrack.workitem.WorkItems
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.util.UUID

/**
 * Tickets (Spec S1-2a 7.4, 7.5). Sperren:
 *
 * - Wer den Baum ändert (anlegen, umhängen, Stufe setzen), sperrt zuerst die Zeile des Projekts in `work_item_number_seq`
 *   ([lockTree]). Solange sie gehalten wird, bleiben Elternteil, Pfad und Stufe aller Tickets des Projekts stehen. Umhängen
 *   und Stufe setzen sperren danach die Zeilen des Teilbaums ([SubtreeWriter.lock]).
 * - Wer nur Felder ändert, sperrt allein die eigene Ticketzeile.
 *
 * Rechte werden zweimal geprüft: vor der Sperre, damit ein Unberechtigter weder sperrt noch an der Wartezeit ein
 * unsichtbares Ticket erkennt, und maßgeblich danach. Stufe und Revision zählen erst nach der Sperre, jeweils in einer
 * eigenen Anweisung gelesen: Nur sie sieht, was während des Wartens festgeschrieben wurde. Markdown wird zwischen Vorprüfung
 * und Sperre umgewandelt, damit ein langer Text keine Sperre verlängert.
 */
@Repository
@Transactional
class JdbcWorkItems(
    private val jdbc: JdbcClient,
    private val access: ProjectAccess,
    private val projects: Projects,
    private val numbers: WorkItemNumbers,
    private val richText: RichText,
    private val activity: ActivityLog,
    private val subtrees: SubtreeWriter,
) : WorkItems {
    override fun create(
        actor: Actor,
        projectId: UUID,
        new: NewWorkItem,
    ): WorkItem {
        val title = checkedTitle(new.title)
        checkDescription(new.description)
        checkPriority(new.priority)
        visibleLevels(actor, projectId)
        creatableLevels(actor, projectId)
        val html = new.description?.let(richText::render)

        lockTree(projectId)
        val defaultLevelId = if (new.parentNumber == null) projects.defaultProjectLevel(projectId) else null
        val visible = visibleLevels(actor, projectId)
        val creatable = creatableLevels(actor, projectId)
        val parent = new.parentNumber?.let { visibleItem(projectId, it, visible) }
        checkPlacement(projectId, new.typeId, parent)
        val levelId = parent?.securityLevelId ?: checkNotNull(defaultLevelId)
        if (levelId !in visible) throw WorkItemException("workItem.levelNotVisible", 409)
        if (levelId !in creatable) throw forbidden()
        new.ownerId?.let { checkOwner(it, projectId, levelId) }

        val id = UuidV7.generate()
        val number = numbers.next(projectId)
        jdbc
            .sql(
                """
                INSERT INTO work_item (id, project_id, number, type_id, title, description, description_html, render_version,
                                       parent_id, path, owner_id, reporter_id, priority, security_level_id)
                VALUES (:id, :projectId, :number, :typeId, :title, :description, :html, :renderVersion,
                        CAST(:parentId AS uuid), CAST(:path AS ltree), CAST(:ownerId AS uuid), CAST(:reporterId AS uuid),
                        CAST(:priority AS smallint), :levelId)
                """.trimIndent(),
            ).param("id", id)
            .param("projectId", projectId)
            .param("number", number)
            .param("typeId", new.typeId)
            .param("title", title)
            .param("description", new.description)
            .param("html", html)
            .param("renderVersion", RichText.VERSION)
            .param("parentId", parent?.id)
            .param("path", if (parent == null) "$number" else "${parent.path}.$number")
            .param("ownerId", new.ownerId)
            .param("reporterId", actor.principalId)
            .param("priority", new.priority)
            .param("levelId", levelId)
            .update()
        activity.record(actor, id, ActivityField.CREATED)
        return visibleItem(projectId, number, visible)
    }

    @Transactional(readOnly = true)
    override fun find(
        actor: Actor,
        projectId: UUID,
        number: Long,
    ): WorkItem = visibleItem(projectId, number, visibleLevels(actor, projectId))

    @Transactional(readOnly = true)
    override fun roots(
        actor: Actor,
        projectId: UUID,
        afterNumber: Long?,
        limit: Int,
    ): List<WorkItem> {
        if (limit !in 1..MAX_PAGE) throw requestInvalid()
        val visible = visibleLevels(actor, projectId)
        return jdbc
            .sql(
                """
                $SELECT
                 WHERE w.project_id = :projectId AND w.parent_id IS NULL AND w.number > :afterNumber
                   AND w.security_level_id IN (:visible)
                 ORDER BY w.number
                 LIMIT :limit
                """.trimIndent(),
            ).param("projectId", projectId)
            .param("afterNumber", afterNumber ?: 0)
            .param("visible", visible)
            .param("limit", limit)
            .query { rs, _ -> workItem(rs) }
            .list()
    }

    @Transactional(readOnly = true)
    override fun children(
        actor: Actor,
        projectId: UUID,
        number: Long,
    ): List<WorkItem> {
        val visible = visibleLevels(actor, projectId)
        val parent = visibleItem(projectId, number, visible)
        return jdbc
            .sql("$SELECT WHERE w.parent_id = :parentId AND w.security_level_id IN (:visible) ORDER BY w.number")
            .param("parentId", parent.id)
            .param("visible", visible)
            .query { rs, _ -> workItem(rs) }
            .list()
    }

    override fun update(
        actor: Actor,
        projectId: UUID,
        number: Long,
        expectedRevision: Long,
        change: WorkItemChange,
    ): WorkItem {
        val newTitle = (change.title as? Change.Set)?.let { checkedTitle(it.value) }
        checkDescription(change.description.or(null))
        checkPriority(change.priority.or(null))
        val id = editableItem(actor, projectId, number).id
        val newHtml = change.description.or(null)?.let(richText::render)

        jdbc
            .sql("SELECT id FROM work_item WHERE id = :id FOR UPDATE")
            .param("id", id)
            .query(UUID::class.java)
            .single()
        val current = editableItem(actor, projectId, number)
        checkRevision(current, expectedRevision)

        val title = newTitle ?: current.title
        val description = change.description.or(current.description)
        val ownerId = change.ownerId.or(current.ownerId)
        val priority = change.priority.or(current.priority)
        val changes =
            listOf(
                Triple(ActivityField.TITLE, current.title, title),
                Triple(ActivityField.DESCRIPTION, current.description, description),
                Triple(ActivityField.OWNER, current.ownerId, ownerId),
                Triple(ActivityField.PRIORITY, current.priority, priority),
            ).filter { (_, old, new) -> old != new }
        if (changes.isEmpty()) return current
        if (ownerId != null && ownerId != current.ownerId) checkOwner(ownerId, projectId, current.securityLevelId)

        jdbc
            .sql(
                """
                UPDATE work_item
                   SET title = :title, owner_id = CAST(:ownerId AS uuid), priority = CAST(:priority AS smallint),
                       revision = revision + 1
                 WHERE id = :id
                """.trimIndent(),
            ).param("title", title)
            .param("ownerId", ownerId)
            .param("priority", priority)
            .param("id", current.id)
            .update()
        if (description != current.description) writeDescription(current.id, description, newHtml)
        changes.forEach { (field, old, new) -> activity.record(actor, current.id, field, old, new) }
        return find(actor, projectId, number)
    }

    override fun move(
        actor: Actor,
        projectId: UUID,
        number: Long,
        expectedRevision: Long,
        newParentNumber: Long?,
    ): WorkItem {
        editableItem(actor, projectId, number)
        newParentNumber?.let { editableItem(actor, projectId, it) }

        lockTree(projectId)
        // Erst hier gelesen, steht der Pfad fest, der den Teilbaum bestimmt.
        subtrees.lock(editableItem(actor, projectId, number))
        val current = editableItem(actor, projectId, number)
        val parent = newParentNumber?.let { editableItem(actor, projectId, it) }
        checkRevision(current, expectedRevision)
        if (parent?.id == current.parentId) return current
        if (parent != null && "${parent.path}.".startsWith("${current.path}.")) throw WorkItemException("workItem.moveIntoSubtree", 409)
        checkPlacement(projectId, current.typeId, parent)
        val levelId = parent?.securityLevelId ?: current.securityLevelId
        // Sonst wäre Umhängen ein Umweg um das Setzen der Stufe (Spec 7.5).
        if (levelId != current.securityLevelId) requireAdminister(actor, projectId)

        subtrees.move(actor, current, parent, levelId)
        return find(actor, projectId, number)
    }

    override fun setSecurityLevel(
        actor: Actor,
        projectId: UUID,
        number: Long,
        expectedRevision: Long,
        schemeLevelId: UUID,
    ): WorkItem {
        administeredItem(actor, projectId, number)

        lockTree(projectId)
        subtrees.lock(administeredItem(actor, projectId, number))
        val current = administeredItem(actor, projectId, number)
        checkRevision(current, expectedRevision)
        if (current.parentId != null || !isContainer(current.typeId)) throw WorkItemException("workItem.levelNotRootContainer", 409)
        val levelId = projects.projectLevel(projectId, schemeLevelId) ?: throw WorkItemException("workItem.levelUnknown", 400)
        if (levelId !in visibleLevels(actor, projectId)) throw WorkItemException("workItem.levelNotVisible", 409)
        if (levelId == current.securityLevelId) return current

        subtrees.setLevel(actor, current, levelId)
        return find(actor, projectId, number)
    }

    private fun checkRevision(
        current: WorkItem,
        expectedRevision: Long,
    ) {
        if (current.revision != expectedRevision) throw WorkItemException("workItem.revisionConflict", 412)
    }

    private fun isContainer(typeId: UUID): Boolean =
        jdbc
            .sql("SELECT 'container' = ANY (capabilities) FROM work_item_type WHERE id = :typeId")
            .param("typeId", typeId)
            .query(Boolean::class.java)
            .single()

    private fun writeDescription(
        id: UUID,
        description: String?,
        html: String?,
    ) {
        jdbc
            .sql(
                "UPDATE work_item SET description = :description, description_html = :html, render_version = :renderVersion WHERE id = :id",
            ).param("description", description)
            .param("html", html)
            .param("renderVersion", RichText.VERSION)
            .param("id", id)
            .update()
    }

    /** Sperrt den Baum des Projekts; legt den Zähler an, falls es noch keinen gibt. */
    private fun lockTree(projectId: UUID) {
        jdbc
            .sql("INSERT INTO work_item_number_seq (project_id) VALUES (:projectId) ON CONFLICT DO NOTHING")
            .param("projectId", projectId)
            .update()
        jdbc
            .sql("SELECT next_number FROM work_item_number_seq WHERE project_id = :projectId FOR UPDATE")
            .param("projectId", projectId)
            .query(Long::class.java)
            .single()
    }

    /**
     * Typregeln für ein Ticket unter [parent], ohne Elternteil oben. `FOR SHARE` wartet auf eine Änderung des Typs und hält
     * die nächste auf, bis das Ticket festgeschrieben ist (Gegenstück in [JdbcWorkItemTypes]). Die erlaubten Eltern-Typen
     * liest erst die nächste Anweisung: Die sperrende sähe nach dem Warten zwar die neue Typzeile, die Eltern-Typen aber im
     * alten Stand.
     */
    private fun checkPlacement(
        projectId: UUID,
        typeId: UUID,
        parent: WorkItem?,
    ) {
        val mayBeRoot =
            jdbc
                .sql(
                    "SELECT may_be_root FROM work_item_type " +
                        "WHERE id = :typeId AND (project_id IS NULL OR project_id = :projectId) FOR SHARE",
                ).param("typeId", typeId)
                .param("projectId", projectId)
                .query(Boolean::class.java)
                .optional()
                .orElseThrow { WorkItemException("type.notFound", 404) }
        if (parent == null) {
            if (!mayBeRoot) throw WorkItemException("workItem.typeNotRoot", 409)
            return
        }
        val allowed =
            jdbc
                .sql(
                    "SELECT EXISTS (SELECT 1 FROM work_item_type_parent WHERE type_id = :typeId AND parent_type_id = :parentTypeId)",
                ).param("typeId", typeId)
                .param("parentTypeId", parent.typeId)
                .query(Boolean::class.java)
                .single()
        if (!allowed) throw WorkItemException("workItem.typeNotAllowedHere", 409)
    }

    private fun checkOwner(
        ownerId: UUID,
        projectId: UUID,
        levelId: UUID,
    ) {
        if (levelId !in access.clearedLevels(ownerId, projectId, PermissionAction.VIEW)) {
            throw WorkItemException("workItem.ownerCannotSee", 409)
        }
    }

    /** Stufen, die der Auftraggeber sieht, nie leer; ohne „ansehen“ antwortet das Projekt wie ein fehlendes. */
    private fun visibleLevels(
        actor: Actor,
        projectId: UUID,
    ): Set<UUID> = clearedLevels(actor, projectId, PermissionAction.VIEW).ifEmpty { throw WorkItemException("project.notFound", 404) }

    private fun clearedLevels(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ): Set<UUID> = actor.principalId?.let { access.clearedLevels(it, projectId, action) }.orEmpty()

    /** Stufen, bis zu denen der Auftraggeber anlegen darf, nie leer. */
    private fun creatableLevels(
        actor: Actor,
        projectId: UUID,
    ): Set<UUID> = clearedLevels(actor, projectId, PermissionAction.CREATE).ifEmpty { throw forbidden() }

    /** Das Ticket, wenn der Auftraggeber es sieht (sonst 404) und bearbeiten darf (sonst 403). */
    private fun editableItem(
        actor: Actor,
        projectId: UUID,
        number: Long,
    ): WorkItem {
        val item = visibleItem(projectId, number, visibleLevels(actor, projectId))
        if (item.securityLevelId !in clearedLevels(actor, projectId, PermissionAction.EDIT)) throw forbidden()
        return item
    }

    /** Das Ticket, wenn der Auftraggeber es sieht (sonst 404) und das Projekt verwalten darf (sonst 403). */
    private fun administeredItem(
        actor: Actor,
        projectId: UUID,
        number: Long,
    ): WorkItem {
        val item = visibleItem(projectId, number, visibleLevels(actor, projectId))
        requireAdminister(actor, projectId)
        return item
    }

    private fun requireAdminister(
        actor: Actor,
        projectId: UUID,
    ) {
        if (actor.principalId?.let { access.can(it, projectId, PermissionAction.ADMINISTER) } != true) throw forbidden()
    }

    /** Ein Ticket mit einer Stufe außerhalb von [visible] antwortet wie ein fehlendes. */
    private fun visibleItem(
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

    /**
     * Titel ohne Leerraum am Rand. Ein Titel nur aus Leerraum und Steuerzeichen ist leer; was davon als Leerraum gilt, sehen
     * Kotlin und der CHECK der Datenbank nicht in jedem Fall gleich.
     */
    private fun checkedTitle(raw: String): String {
        checkStorable(raw)
        val title = raw.trim()
        if (title.all { it.isWhitespace() || it.isISOControl() } || length(title) > MAX_TITLE) {
            throw WorkItemException("workItem.titleInvalid", 400)
        }
        return title
    }

    private fun checkDescription(description: String?) {
        if (description == null) return
        checkStorable(description)
        if (length(description) > MAX_DESCRIPTION) throw WorkItemException("workItem.descriptionTooLong", 400)
    }

    private fun checkPriority(priority: Int?) {
        if (priority != null && priority !in 1..LOWEST_PRIORITY) throw WorkItemException("workItem.priorityInvalid", 400)
    }

    /** PostgreSQL speichert U+0000 nicht. */
    private fun checkStorable(text: String) {
        if ('\u0000' in text) throw requestInvalid()
    }

    /** Zeichen wie `char_length` in PostgreSQL, nicht UTF-16-Einheiten. */
    private fun length(text: String) = text.codePointCount(0, text.length)

    private fun <T> Change<T>.or(current: T): T =
        when (this) {
            Change.Keep -> current
            is Change.Set -> value
        }

    private fun forbidden() = WorkItemException("auth.forbidden", 403)

    private fun requestInvalid() = WorkItemException("request.invalid", 400)

    private companion object {
        const val MAX_TITLE = 255
        const val MAX_DESCRIPTION = 100_000
        const val LOWEST_PRIORITY = 5
        const val MAX_PAGE = 100

        const val SELECT =
            """
            SELECT w.id, w.project_id, w.number, w.type_id, w.title, w.description, w.description_html, w.parent_id,
                   p.number AS parent_number, w.path::text AS path, w.owner_id, w.reporter_id, w.priority,
                   w.security_level_id, w.revision
              FROM work_item w
              LEFT JOIN work_item p ON p.id = w.parent_id
            """

        fun workItem(rs: ResultSet) =
            WorkItem(
                id = rs.getObject("id", UUID::class.java),
                projectId = rs.getObject("project_id", UUID::class.java),
                number = rs.getLong("number"),
                typeId = rs.getObject("type_id", UUID::class.java),
                title = rs.getString("title"),
                description = rs.getString("description"),
                descriptionHtml = rs.getString("description_html"),
                parentId = rs.getObject("parent_id", UUID::class.java),
                parentNumber = rs.getObject("parent_number", Long::class.javaObjectType),
                path = rs.getString("path"),
                ownerId = rs.getObject("owner_id", UUID::class.java),
                reporterId = rs.getObject("reporter_id", UUID::class.java),
                priority = rs.getObject("priority", Int::class.javaObjectType),
                securityLevelId = rs.getObject("security_level_id", UUID::class.java),
                revision = rs.getLong("revision"),
            )
    }
}
