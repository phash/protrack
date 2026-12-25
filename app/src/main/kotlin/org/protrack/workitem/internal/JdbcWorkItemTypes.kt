package org.protrack.workitem.internal

import org.protrack.common.UuidV7
import org.protrack.common.isEmptyText
import org.protrack.workitem.Capability
import org.protrack.workitem.TypeChange
import org.protrack.workitem.TypeDraft
import org.protrack.workitem.WorkItemException
import org.protrack.workitem.WorkItemType
import org.protrack.workitem.WorkItemTypeDeleting
import org.protrack.workitem.WorkItemTypes
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** Schlüssel freier Typen: dieselbe Regel wie `project.internal.KEY`, nachgebildet, weil sie dort intern ist. */
private val KEY = Regex("^[a-z][a-z0-9-]{1,31}$")

/**
 * Feste und freie Typen (Spec S1-2a 7.3). Zwei Sperren sichern die Prüfungen:
 *
 * - Jede Änderung sperrt zuerst die Tabelle gegen andere Änderungen ([lockTypes]). So entstehen globaler und
 *   Projektschlüssel nicht gleichzeitig, genannte Eltern-Typen verschwinden nicht, und zwei Typen, die einander als Eltern
 *   nennen, sperren sich nicht gegenseitig aus. Lesen und das Anlegen von Arbeitspaketen (`FOR SHARE`) laufen weiter.
 * - Ändern und Löschen sperren dann die Typzeile (`FOR UPDATE`) und warten damit auf Arbeitspakete, die gerade mit diesem
 *   Typ entstehen; erst danach wird geprüft, ob der Typ genutzt ist. Dieselbe Zeile sperren [JdbcFields] beim Binden
 *   und andere Module über [lockForBinding].
 */
@Repository
@Transactional
class JdbcWorkItemTypes(
    private val jdbc: JdbcClient,
    private val events: ApplicationEventPublisher,
) : WorkItemTypes {
    @Transactional(readOnly = true)
    override fun global(): List<WorkItemType> = load("t.project_id IS NULL")

    @Transactional(readOnly = true)
    override fun usableIn(projectId: UUID): List<WorkItemType> =
        load("t.project_id IS NULL OR t.project_id = :projectId", "projectId" to projectId)

    override fun create(
        projectId: UUID?,
        draft: TypeDraft,
    ): WorkItemType {
        if (!KEY.matches(draft.key)) throw WorkItemException("type.keyInvalid", 400)
        val name = checkedName(draft.name)
        checkIcon(draft.icon)
        checkCapabilities(draft.capabilities, draft.mayBeRoot)
        lockTypes()
        checkParents(projectId, draft.parentTypeIds)
        checkKeyFree(projectId, draft.key)
        val id = UuidV7.generate()
        jdbc
            .sql(
                """
                INSERT INTO work_item_type (id, key, name, icon, capabilities, may_be_root, project_id)
                VALUES (:id, :key, :name, :icon, string_to_array(:capabilities, ','), :mayBeRoot, CAST(:projectId AS uuid))
                """.trimIndent(),
            ).param("id", id)
            .param("key", draft.key)
            .param("name", name)
            .param("icon", draft.icon)
            .param("capabilities", joined(draft.capabilities))
            .param("mayBeRoot", draft.mayBeRoot)
            .param("projectId", projectId)
            .update()
        insertParents(id, draft.parentTypeIds)
        return find(id)
    }

    override fun update(
        projectId: UUID?,
        id: UUID,
        change: TypeChange,
    ): WorkItemType {
        val name = checkedName(change.name)
        checkIcon(change.icon)
        val current = lockType(projectId, id)
        val capabilitiesChanged = change.capabilities != current.capabilities
        val parentsChanged = change.parentTypeIds != current.parentTypeIds
        if (current.isFixed && (capabilitiesChanged || parentsChanged || change.mayBeRoot != current.mayBeRoot)) throw typeFixed()
        checkCapabilities(change.capabilities, change.mayBeRoot)
        if (capabilitiesChanged && current.inUse) throw typeInUse()
        if (parentsChanged) checkParents(projectId, change.parentTypeIds)
        jdbc
            .sql(
                """
                UPDATE work_item_type
                   SET name = :name, icon = :icon, capabilities = string_to_array(:capabilities, ','), may_be_root = :mayBeRoot
                 WHERE id = :id
                """.trimIndent(),
            ).param("name", name)
            .param("icon", change.icon)
            .param("capabilities", joined(change.capabilities))
            .param("mayBeRoot", change.mayBeRoot)
            .param("id", id)
            .update()
        if (parentsChanged) {
            deleteParents(id)
            insertParents(id, change.parentTypeIds)
        }
        return find(id)
    }

    override fun delete(
        projectId: UUID?,
        id: UUID,
    ) {
        val current = lockType(projectId, id)
        if (current.isFixed) throw typeFixed()
        if (current.inUse) throw typeInUse()
        val usedAsParent =
            jdbc
                .sql("SELECT EXISTS (SELECT 1 FROM work_item_type_parent WHERE parent_type_id = :id AND type_id <> :id)")
                .param("id", id)
                .query(Boolean::class.java)
                .single()
        if (usedAsParent) throw WorkItemException("type.usedAsParent", 409)
        // Nennt der Typ sich selbst als Eltern-Typ, hielte ihn sonst sein eigener Verweis (ON DELETE RESTRICT) fest.
        deleteParents(id)
        // Bindungen halten den Typ nicht (Spec S1-2b 6.1). Die Felder brauchen keine Sperre: Ohne Ticket dieses Typs schreibt
        // niemand einen Wert nach diesen Bindungen, und Binden und Lösen warten auf die Typzeile.
        jdbc.sql("DELETE FROM field_binding WHERE type_id = :id").param("id", id).update()
        events.publishEvent(WorkItemTypeDeleting(id))
        jdbc.sql("DELETE FROM work_item_type WHERE id = :id").param("id", id).update()
    }

    @Transactional(propagation = Propagation.MANDATORY)
    override fun lockForBinding(
        projectId: UUID?,
        typeId: UUID,
    ): WorkItemType {
        jdbc
            .sql(
                "SELECT id FROM work_item_type " +
                    "WHERE id = :id AND (project_id IS NULL OR project_id = CAST(:projectId AS uuid)) FOR UPDATE",
            ).param("id", typeId)
            .param("projectId", projectId)
            .query(UUID::class.java)
            .optional()
            .orElseThrow { WorkItemException("type.notFound", 404) }
        return find(typeId)
    }

    private fun lockTypes() {
        jdbc.sql("LOCK TABLE work_item_type IN SHARE ROW EXCLUSIVE MODE").update()
    }

    /**
     * Sperrt den Typ [id] im Bereich [projectId] und liest ihn danach in einer eigenen Anweisung: Nur sie sieht Arbeitspakete,
     * die während des Wartens festgeschrieben wurden.
     */
    private fun lockType(
        projectId: UUID?,
        id: UUID,
    ): WorkItemType {
        lockTypes()
        jdbc
            .sql(
                "SELECT id FROM work_item_type " +
                    "WHERE id = :id AND project_id IS NOT DISTINCT FROM CAST(:projectId AS uuid) FOR UPDATE",
            ).param("id", id)
            .param("projectId", projectId)
            .query(UUID::class.java)
            .optional()
            .orElseThrow { WorkItemException("type.notFound", 404) }
        return find(id)
    }

    private fun checkedName(raw: String): String {
        checkStorable(raw)
        val name = raw.trim()
        if (isEmptyText(name) || codePoints(name) > MAX_NAME) throw WorkItemException("type.nameInvalid", 400)
        return name
    }

    private fun checkIcon(icon: String) {
        if (icon !in WorkItemTypes.ICONS) throw WorkItemException("type.iconUnknown", 400)
    }

    private fun checkCapabilities(
        capabilities: Set<Capability>,
        mayBeRoot: Boolean,
    ) {
        val subitemAtRoot = Capability.SUBITEM in capabilities && mayBeRoot
        val milestoneContainer = Capability.MILESTONE in capabilities && Capability.CONTAINER in capabilities
        if (subitemAtRoot || milestoneContainer) throw WorkItemException("type.capabilitiesConflict", 400)
    }

    /** Global ist der Schlüssel vergeben, wenn ihn irgendein Typ trägt; im Projekt, wenn ihn ein nutzbarer Typ trägt. */
    private fun checkKeyFree(
        projectId: UUID?,
        key: String,
    ) {
        val taken =
            jdbc
                .sql(
                    """
                    SELECT EXISTS (SELECT 1 FROM work_item_type
                                    WHERE key = :key AND (CAST(:projectId AS uuid) IS NULL OR project_id IS NULL OR project_id = :projectId))
                    """.trimIndent(),
                ).param("key", key)
                .param("projectId", projectId)
                .query(Boolean::class.java)
                .single()
        if (taken) throw WorkItemException("type.keyTaken", 409)
    }

    /** Ein Projekttyp nennt globale Typen und Typen desselben Projekts, ein globaler Typ nur globale. */
    private fun checkParents(
        projectId: UUID?,
        parentTypeIds: Set<UUID>,
    ) {
        if (parentTypeIds.isEmpty()) return
        val allowed =
            jdbc
                .sql(
                    "SELECT count(*) FROM work_item_type " +
                        "WHERE id IN (:ids) AND (project_id IS NULL OR project_id = CAST(:projectId AS uuid))",
                ).param("ids", parentTypeIds)
                .param("projectId", projectId)
                .query(Int::class.java)
                .single()
        if (allowed != parentTypeIds.size) throw WorkItemException("type.parentInvalid", 400)
    }

    private fun insertParents(
        id: UUID,
        parentTypeIds: Set<UUID>,
    ) {
        if (parentTypeIds.isEmpty()) return
        jdbc
            .sql("INSERT INTO work_item_type_parent (type_id, parent_type_id) SELECT :id, id FROM work_item_type WHERE id IN (:ids)")
            .param("id", id)
            .param("ids", parentTypeIds)
            .update()
    }

    private fun deleteParents(id: UUID) {
        jdbc.sql("DELETE FROM work_item_type_parent WHERE type_id = :id").param("id", id).update()
    }

    private fun joined(capabilities: Set<Capability>) = capabilities.joinToString(",") { it.key }

    private fun find(id: UUID): WorkItemType = load("t.id = :id", "id" to id).single()

    private fun load(
        condition: String,
        vararg params: Pair<String, Any>,
    ): List<WorkItemType> =
        jdbc
            .sql(
                """
                SELECT t.id, t.key, t.name, t.icon, t.project_id, t.is_fixed, t.may_be_root, t.capabilities,
                       ARRAY(SELECT p.parent_type_id FROM work_item_type_parent p WHERE p.type_id = t.id) AS parent_type_ids,
                       EXISTS (SELECT 1 FROM work_item w WHERE w.type_id = t.id) AS in_use
                  FROM work_item_type t WHERE $condition ORDER BY t.key
                """.trimIndent(),
            ).params(params.toMap())
            .query { rs, _ ->
                WorkItemType(
                    id = rs.getObject("id", UUID::class.java),
                    key = rs.getString("key"),
                    name = rs.getString("name"),
                    icon = rs.getString("icon"),
                    projectId = rs.getObject("project_id", UUID::class.java),
                    isFixed = rs.getBoolean("is_fixed"),
                    mayBeRoot = rs.getBoolean("may_be_root"),
                    capabilities =
                        (rs.getArray("capabilities").array as Array<*>)
                            .map { checkNotNull(Capability.fromKey(it as String)) { "unknown capability $it" } }
                            .toSet(),
                    parentTypeIds = (rs.getArray("parent_type_ids").array as Array<*>).map { it as UUID }.toSet(),
                    inUse = rs.getBoolean("in_use"),
                )
            }.list()

    private fun typeFixed() = WorkItemException("type.fixed", 409)

    private fun typeInUse() = WorkItemException("type.inUse", 409)

    private companion object {
        const val MAX_NAME = 100
    }
}
