package org.protrack.workflow.internal

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.UuidV7
import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.Role
import org.protrack.workflow.BindingSource
import org.protrack.workflow.ConditionProblem
import org.protrack.workflow.ConditionViolation
import org.protrack.workflow.EffectiveBinding
import org.protrack.workflow.StatusCategory
import org.protrack.workflow.StatusDef
import org.protrack.workflow.StatusKey
import org.protrack.workflow.TransitionDef
import org.protrack.workflow.Workflow
import org.protrack.workflow.WorkflowDraft
import org.protrack.workflow.WorkflowException
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowRules
import org.protrack.workflow.WorkflowStatus
import org.protrack.workflow.Workflows
import org.protrack.workflow.expression.CheckResult
import org.protrack.workflow.expression.ExpressionChecker
import org.protrack.workitem.WorkItemTypes
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.text.Collator
import java.util.Locale
import java.util.UUID

/** Dieselbe Regel wie bei Typen und Feldern; die Datenbank prüft sie nicht, weil Messdaten andere Schlüssel tragen (V0026). */
private val KEY = Regex("^[a-z][a-z0-9-]{1,31}$")

/** Zeile gilt im Bereich `:projectId`; ohne Projekt trifft der Vergleich nie zu und es bleiben die globalen. */
private const val USABLE = "(d.project_id IS NULL OR d.project_id = CAST(:projectId AS uuid))"

/**
 * Definitionen und Bindungen (Spec S1-3, 6.1, 6.2). Sperren nach Spec 7.3, Typ vor Definition:
 *
 * - Anlegen sperrt die Tabelle gegen andere Änderungen, damit globaler und Projektschlüssel nicht gleichzeitig entstehen.
 * - Speichern und Löschen sperren die Definition `FOR UPDATE` und warten damit auf Tickets, die gerade auf ihr beginnen. Erst danach,
 *   in einer eigenen Anweisung, wird gelesen und geprüft, ob sie benutzt ist.
 * - Binden und Lösen sperren zuerst den Typ `FOR UPDATE` (über workitem), dann die Definition `FOR SHARE`. Wer den Typ hält, liest also
 *   eine Bindung, die bis zum Ende seiner Transaktion gilt ([modelFor]).
 *
 * Rechte werden vor der Sperre geprüft und danach noch einmal: Sie können während des Wartens entfallen sein.
 */
@Repository
@Transactional
class JdbcWorkflows(
    private val jdbc: JdbcClient,
    private val registry: WorkflowModelRegistry,
    private val types: WorkItemTypes,
    private val access: ProjectAccess,
    private val accounts: Accounts,
    private val checker: ExpressionChecker,
    private val conditions: ConditionRules,
) : Workflows {
    /** Definition mit ihrer neuesten Version. */
    private data class Row(
        val id: UUID,
        val key: String,
        val name: String,
        val projectId: UUID?,
        val isFixed: Boolean,
        val revision: Long,
        val versionId: UUID,
        val version: Int,
    )

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun global(): List<Workflow> {
        val rows = load(USABLE, null)
        return workflows(rows, usedOf(rows.map { it.id }))
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun usableIn(
        projectId: UUID,
        withUsage: Boolean,
    ): List<Workflow> {
        val rows = load(USABLE, projectId)
        return workflows(rows, usedOf(rows.filter { withUsage && it.projectId != null }.map { it.id }))
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun find(
        projectId: UUID?,
        id: UUID,
        withUsage: Boolean,
    ): Workflow {
        val rows = load("d.id = :id AND $USABLE", projectId, id)
        val used = usedOf(rows.filter { withUsage && it.projectId == projectId }.map { it.id })
        return workflows(rows, used).singleOrNull() ?: throw notFound()
    }

    override fun create(
        actor: Actor,
        projectId: UUID?,
        draft: WorkflowDraft,
    ): Workflow {
        checkRights(actor, projectId)
        val key = draft.key?.takeIf(KEY::matches) ?: throw keyInvalid()
        val checked = checked(projectId, draft)
        jdbc.sql("LOCK TABLE workflow_definition IN SHARE ROW EXCLUSIVE MODE").update()
        checkRights(actor, projectId)
        checkKeyFree(projectId, key)

        val id = UuidV7.generate()
        jdbc
            .sql(
                "INSERT INTO workflow_definition (id, key, name, project_id) VALUES (:id, :key, :name, CAST(:projectId AS uuid))",
            ).param("id", id)
            .param("key", key)
            .param("name", checked.name)
            .param("projectId", projectId)
            .update()
        val model = model(checked, id, 1, emptyMap())
        writeStatuses(id, model.statuses, emptyMap())
        writeVersion(actor, model)
        return Workflow(id, key, checked.name, projectId, isFixed = false, version = 1, model, inUse = false, revision = 1)
    }

    override fun save(
        actor: Actor,
        projectId: UUID?,
        id: UUID,
        expectedRevision: Long,
        draft: WorkflowDraft,
    ): Workflow {
        checkRights(actor, projectId)
        val checked = checked(projectId, draft)
        lockForChange(projectId, id)
        checkRights(actor, projectId)
        val row = load("d.id = :id", projectId, id).single()
        if (row.revision != expectedRevision) throw WorkflowException("workflow.revisionConflict", 412)
        if (draft.key != null && draft.key != row.key) throw keyInvalid()

        val stored = statusesOf(listOf(id)).associateBy { it.key }
        if (checked.statuses.any { new -> stored[new.key]?.let { it.isEnd != new.isEnd } == true }) {
            throw WorkflowException("workflow.endStatusChanged", 409)
        }
        val newest = modelOf(row)?.with(stored.values)
        val next = model(checked, id, row.version + 1, stored)
        val isSameModel = newest != null && next.copy(definitionVersionId = row.versionId, version = row.version) == newest
        if (!isSameModel) {
            writeStatuses(id, next.statuses, stored)
            writeVersion(actor, next)
        }
        if (!isSameModel || checked.name != row.name) {
            jdbc
                .sql("UPDATE workflow_definition SET name = :name, revision = revision + 1 WHERE id = :id")
                .param("name", checked.name)
                .param("id", id)
                .update()
        }
        return workflows(load("d.id = :id", projectId, id), usedOf(listOf(id))).single()
    }

    override fun delete(
        actor: Actor,
        projectId: UUID?,
        id: UUID,
    ) {
        checkRights(actor, projectId)
        lockForChange(projectId, id)
        checkRights(actor, projectId)
        if (load("d.id = :id", projectId, id).single().isFixed) throw WorkflowException("workflow.fixed", 409)
        if (usedOf(listOf(id)).getValue(id)) throw WorkflowException("workflow.inUse", 409)
        jdbc.sql("DELETE FROM workflow_definition_version WHERE definition_id = :id").param("id", id).update()
        jdbc.sql("DELETE FROM workflow_status WHERE definition_id = :id").param("id", id).update()
        jdbc.sql("DELETE FROM workflow_definition WHERE id = :id").param("id", id).update()
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun bindings(
        projectId: UUID?,
        withUsage: Boolean,
    ): List<EffectiveBinding> {
        val usableTypes = if (projectId == null) types.global() else types.usableIn(projectId)
        val definitions = load(USABLE, projectId)
        val default = definitions.first { it.isFixed }.id
        val newestVersion = definitions.associate { it.id to it.versionId }
        val bound = boundDefinitions(projectId)
        val open = projectId?.takeIf { withUsage }?.let(::openTickets)
        return usableTypes.map { type ->
            val (definitionId, source) =
                bound[type.id to projectId]?.let { it to if (projectId == null) BindingSource.GLOBAL else BindingSource.PROJECT }
                    ?: bound[type.id to null]?.let { it to BindingSource.GLOBAL }
                    ?: (default to BindingSource.DEFAULT)
            val others = open?.filter { it.typeId == type.id && it.versionId != newestVersion[definitionId] }?.sumOf { it.count }
            EffectiveBinding(type.id, definitionId, source, others)
        }
    }

    override fun bind(
        actor: Actor,
        projectId: UUID?,
        typeId: UUID,
        definitionId: UUID,
    ) {
        checkRights(actor, projectId)
        types.lockForBinding(projectId, typeId)
        // Vor der Sperre, damit niemand auf eine fremde Definition wartet und sie daran erkennt.
        checkScope(projectId, ownerOf(definitionId))
        val owner = lockShared(definitionId)
        checkRights(actor, projectId)
        checkScope(projectId, owner)
        // Sonst scheiterte jedes Anlegen eines Tickets dieses Typs.
        if (load("d.id = :id", projectId, definitionId).singleOrNull()?.let(::modelOf) == null) {
            throw WorkflowException("workflow.modelInvalid", 400)
        }
        // Der gesperrte Typ schließt andere Schreiber dieser Bindung aus; zwei Teilindizes brauchten sonst zwei ON CONFLICT.
        deleteBinding(projectId, typeId)
        jdbc
            .sql(
                "INSERT INTO workflow_binding (type_id, project_id, definition_id) " +
                    "VALUES (:typeId, CAST(:projectId AS uuid), :definitionId)",
            ).param("typeId", typeId)
            .param("projectId", projectId)
            .param("definitionId", definitionId)
            .update()
    }

    override fun unbind(
        actor: Actor,
        projectId: UUID?,
        typeId: UUID,
    ) {
        checkRights(actor, projectId)
        types.lockForBinding(projectId, typeId)
        boundDefinitions(projectId)[typeId to projectId]?.let(::lockShared)
        checkRights(actor, projectId)
        if (deleteBinding(projectId, typeId) == 0) throw notFound()
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun statuses(
        actor: Actor,
        projectId: UUID,
    ): List<WorkflowStatus> {
        if (!can(actor, projectId, PermissionAction.VIEW)) throw projectNotFound()
        return orderedStatuses(load(USABLE, projectId))
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun globalStatuses(): List<WorkflowStatus> = orderedStatuses(load(USABLE, null))

    @Transactional(readOnly = true)
    override fun conditionRoles(): List<Role> {
        val byName = Collator.getInstance(Locale.GERMAN)
        return conditions.usableRoles().sortedWith(compareBy<Role, String>(byName) { it.name }.thenBy { it.key })
    }

    /** Je Definition erst die Status der neuesten Version in deren Reihenfolge, dann frühere nach Schlüssel. */
    private fun orderedStatuses(rows: List<Row>): List<WorkflowStatus> {
        val statuses = statusesOf(rows.map { it.id }).groupBy { it.definitionId }
        return rows.flatMap { row ->
            val position =
                modelOf(row)
                    ?.statuses
                    ?.withIndex()
                    ?.associate { (index, status) -> status.id to index }
            statuses[row.id]
                .orEmpty()
                .map { it.copy(current = position == null || it.id in position) }
                .sortedWith(compareBy({ position?.get(it.id) ?: Int.MAX_VALUE }, { it.key.value }))
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    override fun modelFor(
        projectId: UUID,
        typeId: UUID,
    ): WorkflowModel {
        val definitionId = definitionFor(projectId, typeId)
        checkNotNull(lockShared(definitionId)) { "Workflow definition $definitionId is gone; was type $typeId locked?" }
        // Erst nach der Sperre in einer eigenen Anweisung: Nur sie sieht eine Version, auf deren Speichern gewartet wurde.
        val row = load("d.id = :id", projectId, definitionId).single()
        return registry.byVersion(row.versionId).with(statusesOf(listOf(definitionId)))
    }

    @Transactional(readOnly = true)
    override fun currentFor(
        projectId: UUID,
        typeId: UUID,
    ): Workflow? = workflows(load("d.id = :id", projectId, definitionFor(projectId, typeId)), emptyMap()).singleOrNull()

    private fun definitionFor(
        projectId: UUID,
        typeId: UUID,
    ): UUID {
        val bound = boundDefinitions(projectId)
        return bound[typeId to projectId] ?: bound[typeId to null] ?: defaultId()
    }

    private fun checkRights(
        actor: Actor,
        projectId: UUID?,
    ) {
        val isBlockedAgent = actor.kind == ActorKind.AGENT && PermissionAction.DEPLOY_WORKFLOW.agentBlocked
        if (projectId == null) {
            val isAdmin = actor.principalId?.let(accounts::find)?.let { it.isAdmin && it.status == AccountStatus.ACTIVE } == true
            if (!isAdmin || isBlockedAgent) throw forbidden()
            return
        }
        if (!can(actor, projectId, PermissionAction.VIEW)) throw projectNotFound()
        if (isBlockedAgent || !can(actor, projectId, PermissionAction.DEPLOY_WORKFLOW)) throw forbidden()
    }

    private fun can(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ) = actor.principalId?.let { access.can(it, projectId, action) } == true

    /** Derselbe Entwurf ohne Leerraum am Rand der Namen; so erreicht er weder das BPMN noch den Vergleich mit der neuesten Version. */
    private fun checked(
        projectId: UUID?,
        draft: WorkflowDraft,
    ): WorkflowDraft {
        val trimmed =
            draft.copy(
                name = draft.name.trim(),
                statuses = draft.statuses.map { it.copy(name = it.name.trim()) },
                transitions = draft.transitions.map { it.copy(name = it.name.trim()) },
            )
        if (!isXmlText(trimmed.name) || !WorkflowRules.hasNameLength(trimmed.name)) throw WorkflowException("workflow.nameInvalid", 400)
        val violations = WorkflowRules.check(trimmed.initial, statusDefs(trimmed, emptyMap()), transitionDefs(trimmed))
        val scope = conditions.scope(projectId)
        val broken =
            trimmed.transitions.mapNotNull { transition ->
                val problem =
                    when (val result = transition.condition?.let(checker::check)) {
                        null -> null
                        is CheckResult.Rejected -> ConditionProblem.NOT_ALLOWED
                        is CheckResult.Accepted -> scope.check(result.expr)
                    }
                problem?.let { ConditionViolation(transition.key, it) }
            }
        if (violations.isNotEmpty() || broken.isNotEmpty()) {
            throw WorkflowException("workflow.modelInvalid", 400, violations, broken)
        }
        return trimmed
    }

    private fun model(
        draft: WorkflowDraft,
        definitionId: UUID,
        version: Int,
        stored: Map<StatusKey, WorkflowStatus>,
    ) = WorkflowModel(
        definitionId,
        UuidV7.generate(),
        version,
        draft.initial,
        statusDefs(draft, stored),
        transitionDefs(draft),
    )

    /** Ein Status behält seine ID über alle Versionen, auch wenn er zwischendurch fehlte. */
    private fun statusDefs(
        draft: WorkflowDraft,
        stored: Map<StatusKey, WorkflowStatus>,
    ) = draft.statuses.map { StatusDef(stored[it.key]?.id ?: UuidV7.generate(), it.key, it.category, it.isEnd, it.name) }

    private fun transitionDefs(draft: WorkflowDraft) =
        draft.transitions.map { TransitionDef(it.key, it.from, it.to, it.condition, name = it.name) }

    private fun writeStatuses(
        definitionId: UUID,
        statuses: List<StatusDef>,
        stored: Map<StatusKey, WorkflowStatus>,
    ) {
        for (status in statuses) {
            val old = stored[status.key]
            if (old != null && old.name == status.name && old.category == status.category) continue
            val sql =
                if (old == null) {
                    "INSERT INTO workflow_status (id, definition_id, key, name, category, is_end) " +
                        "VALUES (:id, :definitionId, :key, :name, :category, :isEnd)"
                } else {
                    // Schlüssel und End-Eigenschaft bleiben; so wartet kein Ticket, das über den Fremdschlüssel auf die Zeile zeigt.
                    "UPDATE workflow_status SET name = :name, category = :category WHERE id = :id"
                }
            jdbc
                .sql(sql)
                .param("id", status.id)
                .param("definitionId", definitionId)
                .param("key", status.key.value)
                .param("name", status.name)
                .param("category", status.category.name.lowercase())
                .param("isEnd", status.isEnd)
                .update()
        }
    }

    private fun writeVersion(
        actor: Actor,
        model: WorkflowModel,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO workflow_definition_version (id, definition_id, version, bpmn_xml, needs_engine, created_by)
                VALUES (:id, :definitionId, :version, :bpmnXml, :needsEngine, :createdBy)
                """.trimIndent(),
            ).param("id", model.definitionVersionId)
            .param("definitionId", model.definitionId)
            .param("version", model.version)
            .param("bpmnXml", BpmnGenerator.toBpmnXml(model))
            .param("needsEngine", model.needsEngine)
            .param("createdBy", actor.principalId)
            .update()
    }

    /** Projekt einer Definition; unterscheidet „global“ von „keine Zeile“. */
    private data class Owner(
        val projectId: UUID?,
    )

    private fun checkScope(
        projectId: UUID?,
        owner: Owner?,
    ) {
        if (owner == null) throw notFound()
        if (owner.projectId == null || owner.projectId == projectId) return
        throw if (projectId == null) WorkflowException("workflow.scopeInvalid", 409) else notFound()
    }

    private fun lockShared(id: UUID): Owner? = ownerOf(id, " FOR SHARE")

    private fun ownerOf(
        id: UUID,
        lock: String = "",
    ): Owner? =
        jdbc
            .sql("SELECT project_id FROM workflow_definition WHERE id = :id$lock")
            .param("id", id)
            .query { rs, _ -> Owner(rs.getObject("project_id", UUID::class.java)) }
            .optional()
            .orElse(null)

    private fun lockForChange(
        projectId: UUID?,
        id: UUID,
    ) {
        jdbc
            .sql(
                "SELECT id FROM workflow_definition " +
                    "WHERE id = :id AND project_id IS NOT DISTINCT FROM CAST(:projectId AS uuid) FOR UPDATE",
            ).param("id", id)
            .param("projectId", projectId)
            .query(UUID::class.java)
            .optional()
            .orElseThrow { notFound() }
    }

    /** Global ist der Schlüssel vergeben, wenn ihn irgendeine Definition trägt; im Projekt, wenn ihn eine nutzbare trägt. */
    private fun checkKeyFree(
        projectId: UUID?,
        key: String,
    ) {
        val taken =
            jdbc
                .sql(
                    "SELECT EXISTS (SELECT 1 FROM workflow_definition d " +
                        "WHERE d.key = :key AND (CAST(:projectId AS uuid) IS NULL OR $USABLE))",
                ).param("key", key)
                .param("projectId", projectId)
                .query(Boolean::class.java)
                .single()
        if (taken) throw WorkflowException("workflow.keyTaken", 409)
    }

    private fun load(
        condition: String,
        projectId: UUID?,
        id: UUID? = null,
    ): List<Row> =
        jdbc
            .sql(
                """
                SELECT d.id, d.key, d.name, d.project_id, d.is_fixed, d.revision, v.id AS version_id, v.version
                  FROM workflow_definition d
                  JOIN LATERAL (SELECT id, version FROM workflow_definition_version
                                 WHERE definition_id = d.id ORDER BY version DESC LIMIT 1) v ON true
                 WHERE $condition ORDER BY d.key
                """.trimIndent(),
            ).param("projectId", projectId)
            .param("id", id)
            .query { rs, _ ->
                Row(
                    id = rs.getObject("id", UUID::class.java),
                    key = rs.getString("key"),
                    name = rs.getString("name"),
                    projectId = rs.getObject("project_id", UUID::class.java),
                    isFixed = rs.getBoolean("is_fixed"),
                    revision = rs.getLong("revision"),
                    versionId = rs.getObject("version_id", UUID::class.java),
                    version = rs.getInt("version"),
                )
            }.list()

    /** Eine Definition, die in [used] fehlt, erscheint ohne Angabe zur Nutzung. */
    private fun workflows(
        rows: List<Row>,
        used: Map<UUID, Boolean>,
    ): List<Workflow> {
        val statuses = statusesOf(rows.map { it.id }).groupBy { it.definitionId }
        return rows.map { row ->
            Workflow(
                id = row.id,
                key = row.key,
                name = row.name,
                projectId = row.projectId,
                isFixed = row.isFixed,
                version = row.version,
                model = modelOf(row)?.with(statuses[row.id].orEmpty()),
                inUse = used[row.id],
                revision = row.revision,
            )
        }
    }

    /** Aufbau der neuesten Version mit den Namen vom Speichern; null, wenn das BPMN leer oder unlesbar ist (Messdaten). */
    private fun modelOf(row: Row): WorkflowModel? =
        try {
            registry.byVersion(row.versionId)
        } catch (e: UnreadableVersionException) {
            log.warn("Workflow {} ({}) is listed without a model: {}", row.key, row.id, e.message)
            null
        }

    /** Legt die heutigen Namen und Kategorien über die Momentaufnahme aus dem BPMN (Spec 7.1). */
    private fun WorkflowModel.with(current: Collection<WorkflowStatus>): WorkflowModel {
        val byId = current.associateBy { it.id }
        return copy(statuses = statuses.map { s -> byId[s.id]?.let { s.copy(name = it.name, category = it.category) } ?: s })
    }

    /** Alle Status der Definitionen, auch frühere; [WorkflowStatus.current] und die Reihenfolge ergeben sich erst aus dem Modell. */
    private fun statusesOf(definitionIds: List<UUID>): List<WorkflowStatus> {
        if (definitionIds.isEmpty()) return emptyList()
        return jdbc
            .sql("SELECT id, definition_id, key, name, category, is_end FROM workflow_status WHERE definition_id IN (:ids)")
            .param("ids", definitionIds)
            .query { rs, _ -> status(rs) }
            .list()
    }

    private fun status(rs: ResultSet) =
        WorkflowStatus(
            id = rs.getObject("id", UUID::class.java),
            definitionId = rs.getObject("definition_id", UUID::class.java),
            key = StatusKey(rs.getString("key")),
            name = rs.getString("name"),
            category = StatusCategory.valueOf(rs.getString("category").uppercase()),
            isEnd = rs.getBoolean("is_end"),
            current = false,
        )

    private fun usedOf(definitionIds: List<UUID>): Map<UUID, Boolean> {
        if (definitionIds.isEmpty()) return emptyMap()
        return jdbc
            .sql(
                """
                SELECT d.id,
                       EXISTS (SELECT 1 FROM workflow_binding b WHERE b.definition_id = d.id)
                       OR EXISTS (SELECT 1 FROM workflow_definition_version v
                                   WHERE v.definition_id = d.id
                                     AND EXISTS (SELECT 1 FROM work_item_workflow w WHERE w.definition_version_id = v.id)) AS used
                  FROM workflow_definition d WHERE d.id IN (:ids)
                """.trimIndent(),
            ).param("ids", definitionIds)
            .query { rs, _ -> rs.getObject("id", UUID::class.java) to rs.getBoolean("used") }
            .list()
            .toMap()
    }

    /** (Typ, Projekt der Bindung) -> Definition, für die globalen Bindungen und die des Projekts. */
    private fun boundDefinitions(projectId: UUID?): Map<Pair<UUID, UUID?>, UUID> =
        jdbc
            .sql(
                "SELECT type_id, project_id, definition_id FROM workflow_binding " +
                    "WHERE project_id IS NULL OR project_id = CAST(:projectId AS uuid)",
            ).param("projectId", projectId)
            .query { rs, _ ->
                val scope: UUID? = rs.getObject("project_id", UUID::class.java)
                (rs.getObject("type_id", UUID::class.java) to scope) to rs.getObject("definition_id", UUID::class.java)
            }.list()
            .toMap()

    private fun deleteBinding(
        projectId: UUID?,
        typeId: UUID,
    ): Int =
        jdbc
            .sql("DELETE FROM workflow_binding WHERE type_id = :typeId AND project_id IS NOT DISTINCT FROM CAST(:projectId AS uuid)")
            .param("typeId", typeId)
            .param("projectId", projectId)
            .update()

    private data class OpenTickets(
        val typeId: UUID,
        val versionId: UUID,
        val count: Long,
    )

    private fun openTickets(projectId: UUID): List<OpenTickets> =
        jdbc
            .sql(
                """
                SELECT i.type_id, w.definition_version_id, count(*) AS n
                  FROM work_item_workflow w
                  JOIN workflow_status s ON s.id = w.status_id AND NOT s.is_end
                  JOIN v_workitem_item_v1 i ON i.id = w.work_item_id
                 WHERE w.project_id = :projectId AND i.project_id = :projectId
                 GROUP BY i.type_id, w.definition_version_id
                """.trimIndent(),
            ).param("projectId", projectId)
            .query { rs, _ ->
                OpenTickets(
                    rs.getObject("type_id", UUID::class.java),
                    rs.getObject("definition_version_id", UUID::class.java),
                    rs.getLong("n"),
                )
            }.list()

    private fun defaultId(): UUID = jdbc.sql("SELECT id FROM workflow_definition WHERE is_fixed").query(UUID::class.java).single()

    private fun notFound() = WorkflowException("workflow.notFound", 404)

    private fun keyInvalid() = WorkflowException("workflow.keyInvalid", 400)

    private fun projectNotFound() = WorkflowException("project.notFound", 404)

    private fun forbidden() = WorkflowException("auth.forbidden", 403)

    private companion object {
        val log = LoggerFactory.getLogger(JdbcWorkflows::class.java)
    }
}
