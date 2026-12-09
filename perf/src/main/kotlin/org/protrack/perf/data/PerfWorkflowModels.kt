package org.protrack.perf.data

import org.protrack.workflow.StatusCategory
import org.protrack.workflow.StatusDef
import org.protrack.workflow.StatusKey
import org.protrack.workflow.TransitionDef
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowModelRegistry
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Workflow models of the generated datasets (plan, task 16): perf_simple and the migration groups perf_mig_NN. Statuses and
 * transitions are fixed here; the ids come from the rows the generator wrote, so model and rows match.
 */
object PerfWorkflowModels {
    private val SIMPLE_TRANSITIONS =
        listOf(
            transition("start_work", "open", "in_progress"),
            transition("back_to_open", "in_progress", "open"),
            transition("request_review", "in_progress", "in_review"),
            transition("rework", "in_review", "in_progress"),
            transition("finish", "in_review", "done"),
        )
    private val V2_TRANSITIONS =
        listOf(
            transition("block", "in_progress", "blocked"),
            transition("unblock", "blocked", "in_progress"),
        )

    /** Liest die IDs von Definition, Version und Status aus der Datenbank, damit Modell und Zeilen übereinstimmen. */
    fun simple(jdbc: JdbcClient): WorkflowModel = load(jdbc, PerfWorkflowCatalog.SIMPLE_KEY, 1)

    /** perf_mig_NN, Version 1 (like perf_simple) or 2 (additionally the status blocked with block and unblock). */
    fun migration(
        jdbc: JdbcClient,
        group: Int,
        version: Int,
    ): WorkflowModel {
        require(version == 1 || version == 2) { "migration groups have version 1 or 2, was $version" }
        return load(jdbc, PerfWorkflowCatalog.migrationKey(group), version)
    }

    private fun load(
        jdbc: JdbcClient,
        key: String,
        version: Int,
    ): WorkflowModel {
        val (definitionId, versionId) =
            jdbc
                .sql(
                    """
                    SELECT d.id AS definition_id, v.id AS version_id
                      FROM workflow_definition d JOIN workflow_definition_version v ON v.definition_id = d.id
                     WHERE d.key = :key AND v.version = :version
                    """.trimIndent(),
                ).param("key", key)
                .param("version", version)
                .query { rs, _ -> rs.getObject("definition_id", UUID::class.java) to rs.getObject("version_id", UUID::class.java) }
                .optional()
                .orElseThrow { IllegalStateException("workflow $key version $version not found; generate a dataset first") }
        val statusIds =
            jdbc
                .sql("SELECT key, id FROM workflow_status WHERE definition_id = :d")
                .param("d", definitionId)
                .query { rs, _ -> rs.getString("key") to rs.getObject("id", UUID::class.java) }
                .list()
                .toMap()
        val catalog = if (version == 2) PerfWorkflowCatalog.STATUSES + PerfWorkflowCatalog.EXTRA_STATUS_V2 else PerfWorkflowCatalog.STATUSES
        val statuses =
            catalog.map { (statusKey, category, isEnd) ->
                StatusDef(
                    id = statusIds[statusKey] ?: error("status $statusKey of workflow $key not found"),
                    key = StatusKey(statusKey),
                    category = StatusCategory.valueOf(category.uppercase()),
                    isEnd = isEnd,
                )
            }
        return WorkflowModel(
            definitionId = definitionId,
            definitionVersionId = versionId,
            version = version,
            initial = StatusKey("open"),
            statuses = statuses,
            transitions = if (version == 2) SIMPLE_TRANSITIONS + V2_TRANSITIONS else SIMPLE_TRANSITIONS,
        )
    }

    private fun transition(
        key: String,
        from: String,
        to: String,
    ) = TransitionDef(TransitionKey(key), StatusKey(from), StatusKey(to))
}

/** Liefert die Modelle über PerfWorkflowModels und meldet jedes beim ersten Zugriff mit registry.register(model, "") an. */
class RegisteredPerfModels(
    private val jdbc: JdbcClient,
    private val registry: WorkflowModelRegistry,
) {
    private val models = ConcurrentHashMap<Pair<String, Int>, WorkflowModel>()

    fun simple(): WorkflowModel = cached(PerfWorkflowCatalog.SIMPLE_KEY, 1) { PerfWorkflowModels.simple(jdbc) }

    fun migration(
        group: Int,
        version: Int,
    ): WorkflowModel = cached(PerfWorkflowCatalog.migrationKey(group), version) { PerfWorkflowModels.migration(jdbc, group, version) }

    /** simple und je Gruppe Version 1 und 2. */
    fun registerAll(groups: Int) {
        simple()
        (1..groups).forEach { g ->
            migration(g, 1)
            migration(g, 2)
        }
    }

    private fun cached(
        key: String,
        version: Int,
        load: () -> WorkflowModel,
    ): WorkflowModel = models.computeIfAbsent(key to version) { load().also { registry.register(it, "") } }
}
