package org.protrack.workitem.internal

import org.protrack.common.Actor
import org.protrack.common.UuidV7
import org.protrack.common.isEmptyText
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.Projects
import org.protrack.workitem.ActivityEntry
import org.protrack.workitem.Change
import org.protrack.workitem.NewWorkItem
import org.protrack.workitem.WorkItem
import org.protrack.workitem.WorkItemChange
import org.protrack.workitem.WorkItemCreated
import org.protrack.workitem.WorkItemException
import org.protrack.workitem.WorkItemNumbers
import org.protrack.workitem.WorkItemSummary
import org.protrack.workitem.WorkItems
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Tickets (Spec S1-2a 7.4, 7.5 und S1-2b 6.2). Sperren in dieser Reihenfolge (Spec S1-2b 7.1):
 *
 * - Anlegen, Umhängen und Ändern freier Felder sperren zuerst die Typzeile `FOR SHARE` ([lockType]), Anlegen und Ändern dann
 *   die freien Felder ([CustomValues.lockBound]). Typ und Projekt eines Tickets ändern sich nie; was vor der Sperre über sie
 *   gelesen wurde, gilt also danach noch. Käme der Typ beim Umhängen erst nach den Tickets, verklemmte es sich mit einem Binden,
 *   das den Typ hält und auf ein Feld wartet, dessen Schreiber auf eines dieser Tickets wartet.
 * - Wer den Baum ändert (anlegen, umhängen, Stufe setzen), sperrt danach die Zeile des Projekts in `work_item_number_seq`
 *   ([lockTree]). Solange sie gehalten wird, bleiben Elternteil, Pfad und Stufe aller Tickets des Projekts stehen.
 * - Danach `FOR SHARE` das Sichtbarkeitsschema und das Projekt ([Projects.lockSecurityScheme]), damit der Trigger
 *   `work_item_security_inheritance` nicht Ränge von vor und nach einer Änderung des Schemas vergleicht, dann beim Setzen der
 *   Stufe die Zielstufe und erst zuletzt Tickets, beim Umhängen und Setzen den ganzen Teilbaum ([SubtreeWriter.lock]).
 * - `project` geht in derselben Reihenfolge vor: Der Wechsel des Schemas sperrt Schemata, Projekt und Projektstufen, das
 *   Löschen einer Stufe Schema und Projektstufen; beide warten zuletzt auf Tickets.
 * - Wer keine freien Felder ändert (Titel, Beschreibung, Verantwortlicher, Priorität), sperrt allein die eigene Ticketzeile.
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
    private val tickets: TicketAccess,
    private val customValues: CustomValues,
    private val events: ApplicationEventPublisher,
) : WorkItems {
    override fun create(
        actor: Actor,
        projectId: UUID,
        new: NewWorkItem,
    ): WorkItem {
        val title = checkedTitle(new.title)
        checkDescription(new.description)
        checkPriority(new.priority)
        tickets.visibleLevels(actor, projectId)
        creatableLevels(actor, projectId)
        val html = new.description?.let(richText::render)

        val mayBeRoot = lockType(projectId, new.typeId)
        val bound = if (mayBeRoot == null) emptyList() else customValues.lockBound(projectId, new.typeId)
        lockTree(projectId)
        projects.lockSecurityScheme(projectId)
        val defaultLevelId = if (new.parentNumber == null) projects.defaultProjectLevel(projectId) else null
        val visible = tickets.visibleLevels(actor, projectId)
        val creatable = creatableLevels(actor, projectId)
        val parent = new.parentNumber?.let { tickets.visibleItem(projectId, it, visible) }
        checkPlacement(new.typeId, mayBeRoot, parent)
        val levelId = parent?.securityLevelId ?: checkNotNull(defaultLevelId)
        if (levelId !in visible) throw WorkItemException("workItem.levelNotVisible", 409)
        if (levelId !in creatable) throw tickets.refused(actor, projectId, PermissionAction.CREATE, levelId)
        checkDepth(parent, 1)
        new.ownerId?.let { checkOwner(it, projectId, levelId) }
        val fields = customValues.forNewItem(bound, new.fields) { sees(it, projectId, levelId) }

        val id = UuidV7.generate()
        val number = numbers.next(projectId)
        jdbc
            .sql(
                """
                INSERT INTO work_item (id, project_id, number, type_id, title, description, description_html, render_version,
                                       parent_id, path, owner_id, reporter_id, priority, security_level_id, custom)
                VALUES (:id, :projectId, :number, :typeId, :title, :description, :html, :renderVersion,
                        CAST(:parentId AS uuid), CAST(:path AS ltree), CAST(:ownerId AS uuid), CAST(:reporterId AS uuid),
                        CAST(:priority AS smallint), :levelId, CAST(:custom AS jsonb))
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
            .param("custom", customValues.toJson(fields))
            .update()
        activity.record(actor, id, ActivityField.CREATED)
        events.publishEvent(WorkItemCreated(id, projectId, new.typeId))
        return tickets.visibleItem(projectId, number, visible)
    }

    @Transactional(readOnly = true)
    override fun find(
        actor: Actor,
        projectId: UUID,
        number: Long,
    ): WorkItem = tickets.visibleItem(projectId, number, tickets.visibleLevels(actor, projectId))

    @Transactional(readOnly = true)
    override fun roots(
        actor: Actor,
        projectId: UUID,
        afterNumber: Long?,
        limit: Int,
    ): List<WorkItemSummary> {
        checkPage(limit)
        val visible = tickets.visibleLevels(actor, projectId)
        return jdbc
            .sql(
                """
                ${TicketAccess.SELECT_SUMMARY}
                 WHERE w.project_id = :projectId AND w.parent_id IS NULL AND w.number > :afterNumber
                   AND w.security_level_id IN (:visible)
                 ORDER BY w.number
                 LIMIT :limit
                """.trimIndent(),
            ).param("projectId", projectId)
            .param("afterNumber", afterNumber ?: 0)
            .param("visible", visible)
            .param("limit", limit)
            .query { rs, _ -> tickets.summary(rs) }
            .list()
    }

    @Transactional(readOnly = true)
    override fun children(
        actor: Actor,
        projectId: UUID,
        number: Long,
        afterNumber: Long?,
        limit: Int,
    ): List<WorkItemSummary> {
        checkPage(limit)
        val visible = tickets.visibleLevels(actor, projectId)
        val parent = tickets.visibleItem(projectId, number, visible)
        return jdbc
            .sql(
                """
                ${TicketAccess.SELECT_SUMMARY}
                 WHERE w.parent_id = :parentId AND w.number > :afterNumber AND w.security_level_id IN (:visible)
                 ORDER BY w.number
                 LIMIT :limit
                """.trimIndent(),
            ).param("parentId", parent.id)
            .param("afterNumber", afterNumber ?: 0)
            .param("visible", visible)
            .param("limit", limit)
            .query { rs, _ -> tickets.summary(rs) }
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
        val before = tickets.editableItem(actor, projectId, number)
        val newHtml = change.description.or(null)?.let(richText::render)

        val bound =
            if (change.fields.isEmpty()) {
                emptyList()
            } else {
                lockType(projectId, before.typeId)
                customValues.lockBound(projectId, before.typeId, change.fields.keys)
            }
        jdbc
            .sql("SELECT id FROM work_item WHERE id = :id FOR UPDATE")
            .param("id", before.id)
            .query(UUID::class.java)
            .single()
        val current = tickets.editableItem(actor, projectId, number)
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
        val fieldChanges =
            customValues.changes(bound, change.fields, current.fields) { sees(it, projectId, current.securityLevelId) }
        if (changes.isEmpty() && fieldChanges.isEmpty()) return current
        if (ownerId != null && ownerId != current.ownerId) checkOwner(ownerId, projectId, current.securityLevelId)

        write(current.id, title, ownerId, priority, (description to newHtml).takeIf { description != current.description }, fieldChanges)
        changes.forEach { (field, old, new) -> activity.record(actor, current.id, field, old, new) }
        fieldChanges.forEach { activity.recordCustom(actor, current.id, it) }
        return find(actor, projectId, number)
    }

    override fun move(
        actor: Actor,
        projectId: UUID,
        number: Long,
        expectedRevision: Long,
        newParentNumber: Long?,
    ): WorkItem {
        val typeId = tickets.editableItem(actor, projectId, number).typeId
        newParentNumber?.let { tickets.editableItem(actor, projectId, it) }

        val mayBeRoot = lockType(projectId, typeId)
        lockTree(projectId)
        projects.lockSecurityScheme(projectId)
        // Erst hier gelesen, steht der Pfad fest, der den Teilbaum bestimmt.
        subtrees.lock(tickets.editableItem(actor, projectId, number))
        val current = tickets.editableItem(actor, projectId, number)
        val parent = newParentNumber?.let { tickets.editableItem(actor, projectId, it) }
        checkRevision(current, expectedRevision)
        if (parent?.id == current.parentId) return current
        if (parent != null && "${parent.path}.".startsWith("${current.path}.")) throw WorkItemException("workItem.moveIntoSubtree", 409)
        checkPlacement(typeId, mayBeRoot, parent)
        val levelId = parent?.securityLevelId ?: current.securityLevelId
        // Sonst wäre Umhängen ein Umweg um das Setzen der Stufe (Spec 7.5).
        if (levelId != current.securityLevelId) tickets.requireAdminister(actor, projectId)
        checkDepth(parent, subtrees.height(current))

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
        tickets.administeredItem(actor, projectId, number)

        lockTree(projectId)
        projects.lockSecurityScheme(projectId)
        // Vor den Tickets, weil er die Stufe sperrt; ob sie fehlt, zählt erst nach den Prüfungen am Ticket.
        val target = projects.projectLevel(projectId, schemeLevelId)
        subtrees.lock(tickets.administeredItem(actor, projectId, number))
        val current = tickets.administeredItem(actor, projectId, number)
        checkRevision(current, expectedRevision)
        if (current.parentId != null || !isContainer(current.typeId)) throw WorkItemException("workItem.levelNotRootContainer", 409)
        val levelId = target ?: throw WorkItemException("workItem.levelUnknown", 400)
        if (levelId !in tickets.visibleLevels(actor, projectId)) throw WorkItemException("workItem.levelNotVisible", 409)
        if (levelId == current.securityLevelId) return current

        subtrees.setLevel(actor, current, levelId)
        return find(actor, projectId, number)
    }

    @Transactional(readOnly = true)
    override fun activity(
        actor: Actor,
        projectId: UUID,
        number: Long,
        before: UUID?,
        limit: Int,
    ): List<ActivityEntry> {
        checkPage(limit)
        val visible = tickets.visibleLevels(actor, projectId)
        return activity.entries(tickets.visibleItem(projectId, number, visible).id, visible, before, limit)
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

    /**
     * Schreibt alle Änderungen in einer Anweisung. Eine zweite Änderung derselben Zeile in derselben Transaktion prüfte jeden
     * Fremdschlüssel erneut und sperrte dabei das Elternteil; Umhängen und Stufe setzen sperren umgekehrt erst das Elternteil,
     * dann das Kind. [description] ist Quelltext und HTML, null = unverändert. Werte in `custom`, die nicht in [fields] stehen,
     * bleiben, auch die nicht gebundener Felder.
     */
    private fun write(
        id: UUID,
        title: String,
        ownerId: UUID?,
        priority: Int?,
        description: Pair<String?, String?>?,
        fields: List<ValueChange>,
    ) {
        jdbc
            .sql(
                """
                UPDATE work_item
                   SET title = :title, owner_id = CAST(:ownerId AS uuid), priority = CAST(:priority AS smallint),
                       description = CASE WHEN :newDescription THEN :description ELSE description END,
                       description_html = CASE WHEN :newDescription THEN :html ELSE description_html END,
                       render_version = CASE WHEN :newDescription THEN :renderVersion ELSE render_version END,
                       custom = CASE WHEN :newFields
                                     THEN (custom - CAST(string_to_array(:cleared, ',') AS text[])) || CAST(:fields AS jsonb)
                                     ELSE custom END,
                       revision = revision + 1
                 WHERE id = :id
                """.trimIndent(),
            ).param("title", title)
            .param("ownerId", ownerId)
            .param("priority", priority)
            .param("newDescription", description != null)
            .param("description", description?.first)
            .param("html", description?.second)
            .param("renderVersion", RichText.VERSION)
            .param("newFields", fields.isNotEmpty())
            .param("cleared", fields.filter { it.new == null }.joinToString(",") { "${it.fieldId}" })
            .param("fields", customValues.toJson(fields.mapNotNull { c -> c.new?.let { c.fieldId to it } }.toMap()))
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
     * Sperrt den Typ `FOR SHARE` und liefert, ob er oben stehen darf; null, wenn er im Projekt nicht nutzbar ist. Wartet auf eine
     * Änderung des Typs und seiner Bindungen und hält die nächste auf, bis das Ticket festgeschrieben ist (Gegenstücke in
     * [JdbcWorkItemTypes] und [JdbcFields]).
     */
    private fun lockType(
        projectId: UUID,
        typeId: UUID,
    ): Boolean? =
        jdbc
            .sql(
                "SELECT may_be_root FROM work_item_type " +
                    "WHERE id = :typeId AND (project_id IS NULL OR project_id = :projectId) FOR SHARE",
            ).param("typeId", typeId)
            .param("projectId", projectId)
            .query { rs, _ -> rs.getBoolean("may_be_root") }
            .optional()
            .orElse(null)

    /**
     * Typregeln für ein Ticket unter [parent], ohne Elternteil oben. [mayBeRoot] kommt aus [lockType]; dass ein Typ fehlt, meldet
     * erst diese Prüfung, nach der des Elternteils. Die erlaubten Eltern-Typen liest eine eigene Anweisung nach der Sperre, denn
     * die sperrende sähe sie nach dem Warten im alten Stand.
     */
    private fun checkPlacement(
        typeId: UUID,
        mayBeRoot: Boolean?,
        parent: WorkItem?,
    ) {
        if (mayBeRoot == null) throw WorkItemException("type.notFound", 404)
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

    /**
     * [levels] Ebenen unter [parent] halten die Grenze ein; nur unter [lockTree] und nach den Rechten aufrufen. Die Höhe eines
     * Teilbaums verrät nichts: Alle Nachfahren haben die Stufe seiner Wurzel, wer sie sieht, sieht auch jene.
     */
    private fun checkDepth(
        parent: WorkItem?,
        levels: Int,
    ) {
        val above = parent?.path?.split('.')?.size ?: 0
        if (above + levels > MAX_DEPTH) throw WorkItemException("workItem.tooDeep", 409)
    }

    private fun checkOwner(
        ownerId: UUID,
        projectId: UUID,
        levelId: UUID,
    ) {
        if (!sees(ownerId, projectId, levelId)) throw WorkItemException("workItem.ownerCannotSee", 409)
    }

    /** Ob das Konto Tickets dieser Stufe sieht; ein unbekanntes Konto sieht keine. */
    private fun sees(
        userId: UUID,
        projectId: UUID,
        levelId: UUID,
    ): Boolean = levelId in access.levelsVisibleTo(userId, projectId)

    /** Stufen, bis zu denen der Handelnde anlegen darf, nie leer. */
    private fun creatableLevels(
        actor: Actor,
        projectId: UUID,
    ): Set<UUID> =
        tickets.clearedLevels(actor, projectId, PermissionAction.CREATE).ifEmpty {
            throw tickets.refused(actor, projectId, PermissionAction.CREATE)
        }

    /**
     * Titel ohne Leerraum am Rand. Ein Titel nur aus Leerraum und Steuerzeichen ist leer; was davon als Leerraum gilt, sehen
     * Kotlin und der CHECK der Datenbank nicht in jedem Fall gleich.
     */
    private fun checkedTitle(raw: String): String {
        checkStorable(raw)
        val title = raw.trim()
        if (isEmptyText(title) || codePoints(title) > MAX_TITLE) {
            throw WorkItemException("workItem.titleInvalid", 400)
        }
        return title
    }

    private fun checkDescription(description: String?) {
        if (description == null) return
        checkStorable(description)
        if (codePoints(description) > MAX_DESCRIPTION) throw WorkItemException("workItem.descriptionTooLong", 400)
    }

    private fun checkPriority(priority: Int?) {
        if (priority != null && priority !in 1..LOWEST_PRIORITY) throw WorkItemException("workItem.priorityInvalid", 400)
    }

    private fun <T> Change<T>.or(current: T): T =
        when (this) {
            Change.Keep -> current
            is Change.Set -> value
        }

    private companion object {
        const val MAX_TITLE = 255
        const val MAX_DESCRIPTION = 100_000
        const val LOWEST_PRIORITY = 5

        /** Ebenen eines Baums, die Wurzel eingeschlossen; gleich dem CHECK `work_item_path_depth_check` (V0024). */
        const val MAX_DEPTH = 50
    }
}
