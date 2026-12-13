package org.protrack.perf.data

import java.sql.Connection
import java.util.UUID
import javax.sql.DataSource

data class OpenWorkflowItem(
    val workItemId: UUID,
    val projectId: UUID,
    val definitionKey: String,
    val statusKey: String,
)

fun interface OpenWorkflowWriter {
    fun write(
        items: Sequence<OpenWorkflowItem>,
        dataSource: DataSource,
    )

    /**
     * Status key the writer leaves in work_item_workflow for [item]; the generator copies it into work_item_agile.status_key
     * (ADR 0008). Standard: the drawn status of the item.
     */
    fun storedStatusKey(item: OpenWorkflowItem): String = item.statusKey
}

/** Writes work_item_workflow per COPY with project, drawn status and process_instance_id = NULL. */
object CopyOpenWorkflowWriter : OpenWorkflowWriter {
    override fun write(
        items: Sequence<OpenWorkflowItem>,
        dataSource: DataSource,
    ) {
        dataSource.connection.use { c ->
            c.autoCommit = true
            val versions =
                lookup(
                    c,
                    "SELECT d.key, v.id FROM workflow_definition_version v JOIN workflow_definition d ON d.id = v.definition_id WHERE v.version = 1",
                )
            val statuses =
                lookup(c, "SELECT d.key || '/' || s.key, s.id FROM workflow_status s JOIN workflow_definition d ON d.id = s.definition_id")
            PgCopy.copy(
                c,
                "work_item_workflow",
                listOf("work_item_id", "project_id", "status_id", "definition_version_id"),
                items.map { item ->
                    listOf(
                        item.workItemId,
                        item.projectId,
                        statuses["${item.definitionKey}/${item.statusKey}"]
                            ?: error("unknown status ${item.statusKey} of workflow ${item.definitionKey}"),
                        versions[item.definitionKey] ?: error("unknown workflow definition ${item.definitionKey}"),
                    )
                },
            )
        }
    }

    private fun lookup(
        c: Connection,
        sql: String,
    ): Map<String, UUID> =
        c.createStatement().use { s ->
            s.executeQuery(sql).use { rs ->
                buildMap { while (rs.next()) put(rs.getString(1), rs.getObject(2, UUID::class.java)) }
            }
        }
}
