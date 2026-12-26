package org.protrack.perf.load

import org.postgresql.PGStatement
import org.protrack.common.Actor
import org.protrack.common.UuidV7
import org.protrack.perf.data.PerfWorkflowCatalog
import org.protrack.query.AccessPredicate
import org.protrack.query.KeysetPage
import org.protrack.query.WorkItemFilter
import org.protrack.query.WorkItemPage
import org.protrack.query.WorkItemQueries
import org.protrack.query.WorkItemSort
import org.springframework.jdbc.core.ArgumentPreparedStatementSetter
import org.springframework.jdbc.core.ColumnMapRowMapper
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.PreparedStatementCreator
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterUtils
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The eight kernel operations of the baseline without engine (plan, task 13). No reading operation runs without the access predicate. */
class KernelOperations(
    private val template: JdbcTemplate,
    private val queries: WorkItemQueries,
    private val tx: TransactionTemplate,
    private val workload: Workload,
) {
    private val jdbc: JdbcClient = JdbcClient.create(template)
    private val taskTypeId: UUID = single("SELECT id FROM v_workitem_type_v1 WHERE key = 'task'")
    private val simpleVersionId: UUID =
        single(
            """SELECT v.id FROM workflow_definition_version v JOIN workflow_definition d ON d.id = v.definition_id
               WHERE d.key = '${PerfWorkflowCatalog.SIMPLE_KEY}' AND v.version = 1""",
        )
    private val simpleOpenStatusId: UUID =
        single(
            """SELECT s.id FROM workflow_status s JOIN workflow_definition d ON d.id = s.definition_id
               WHERE d.key = '${PerfWorkflowCatalog.SIMPLE_KEY}' AND s.key = '$SIMPLE_OPEN_KEY'""",
        )
    private val publicLevels = ConcurrentHashMap<UUID, UUID>()

    private fun single(sql: String): UUID = jdbc.sql(sql).query(UUID::class.java).single()

    fun all(): List<Operation> =
        listOf(
            op("workitem.get") { get(it, workload.randomItem(it)) },
            op("workitem.list") { list(it) },
            op("workitem.count") { count(it) },
            op("workitem.create") { create(it) },
            UpdateTitle(),
            op("board.load") { boardLoad(it) },
            Rerank(),
            op("gantt.load") { ganttLoad(it) },
        )

    fun get(
        user: VirtualUser,
        id: UUID,
    ): Map<String, Any?>? {
        val acc = AccessPredicate.workItem("w", Actor.human(user.userId))
        return jdbc
            .sql(
                """
                SELECT w.*, wf.status_key, wf.revision AS workflow_revision, s.start_at, s.end_at, s.duration_min,
                       s.revision AS schedule_revision, a.rank, a.revision AS agile_revision
                  FROM v_workitem_item_v1 w
                  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
                  JOIN v_planning_schedule_v1 s ON s.work_item_id = w.id
                  JOIN v_agile_item_v1 a ON a.work_item_id = w.id
                 WHERE w.id = :id AND ${acc.sql}
                """.trimIndent(),
            ).params(acc.params)
            .param("id", id)
            .query()
            .listOfRows()
            .firstOrNull()
    }

    fun list(user: VirtualUser): WorkItemPage {
        val after = if (user.random.nextBoolean()) null else user.listCursor
        val page = listPage(user, after)
        user.listCursor = page.next
        return page
    }

    /** One page of 50 in the project of [user], ordered by number; [after] is the cursor of the previous page or null. */
    fun listPage(
        user: VirtualUser,
        after: String?,
    ): WorkItemPage =
        queries.list(
            Actor.human(user.userId),
            WorkItemFilter(projectId = user.projectId),
            WorkItemSort.NUMBER_ASC,
            KeysetPage(50, after),
        )

    fun count(user: VirtualUser): Long =
        queries.count(Actor.human(user.userId), WorkItemFilter(projectId = user.projectId, statusCategory = "open"))

    /**
     * Spalten id, number, title, status_key, rank. Reads the agile rows of the hot project in output order from
     * work_item_agile_board_idx (a.status_key is the copy of wf.status_key, ADR 0008). The statement runs without a server-side
     * prepared statement, so PostgreSQL plans every execution with the real project (plan E-1a, decision of 2026-12-12).
     */
    fun boardLoad(user: VirtualUser): List<Map<String, Any?>> {
        val acc = AccessPredicate.workItem("w", Actor.human(user.userId))
        return queryWithoutServerPrepare(
            """
            SELECT w.id, w.number, w.title, wf.status_key, a.rank
              FROM v_workitem_item_v1 w
              JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
              JOIN v_agile_item_v2 a ON a.work_item_id = w.id
             WHERE w.project_id = :hot AND a.project_id = :hot AND wf.status_category <> 'done' AND ${acc.sql}
             ORDER BY a.status_key, a.rank
             LIMIT 500
            """.trimIndent(),
            acc.params + ("hot" to workload.hotProjectId),
        )
    }

    /**
     * Runs [sql] with named [params] as an unnamed statement: prepareThreshold 0 on this one statement only, so pgjdbc never
     * switches it to a named server-side prepared statement and PostgreSQL never settles on a generic plan for it.
     */
    private fun queryWithoutServerPrepare(
        sql: String,
        params: Map<String, Any?>,
    ): List<Map<String, Any?>> {
        val source = MapSqlParameterSource(params)
        val parsed = NamedParameterUtils.parseSqlStatement(sql)
        val positional = NamedParameterUtils.substituteNamedParameters(parsed, source)
        val values = NamedParameterUtils.buildValueArray(parsed, source, null)
        val creator =
            PreparedStatementCreator { connection ->
                connection.prepareStatement(positional).also {
                    it.unwrap(PGStatement::class.java).prepareThreshold = 0
                    ArgumentPreparedStatementSetter(values).setValues(it)
                }
            }
        return template.query(creator, ColumnMapRowMapper())
    }

    /** Planzeilen, Abhängigkeiten. */
    fun ganttLoad(user: VirtualUser): Pair<List<Map<String, Any?>>, List<Map<String, Any?>>> {
        val acc = AccessPredicate.workItem("w", Actor.human(user.userId))
        val acc2 = AccessPredicate.workItem("w2", Actor.human(user.userId))
        val plan =
            jdbc
                .sql(
                    """
                    SELECT s.*
                      FROM v_planning_schedule_v1 s
                      JOIN v_workitem_item_v1 w ON w.id = s.work_item_id
                     WHERE w.project_id = :hot AND s.start_at IS NOT NULL AND ${acc.sql}
                    """.trimIndent(),
                ).params(acc.params)
                .param("hot", workload.hotProjectId)
                .query()
                .listOfRows()
        val dependencies =
            jdbc
                .sql(
                    """
                    SELECT d.*
                      FROM v_planning_dependency_v1 d
                      JOIN v_workitem_item_v1 w ON w.id = d.predecessor_id
                      JOIN v_workitem_item_v1 w2 ON w2.id = d.successor_id
                     WHERE d.project_id = :hot AND ${acc.sql} AND ${acc2.sql}
                    """.trimIndent(),
                ).params(acc.params + acc2.params)
                .param("hot", workload.hotProjectId)
                .query()
                .listOfRows()
        return plan to dependencies
    }

    /**
     * Arbeitspaket mit Nummer aus dem Zähler und drei Teilzeilen in einer Transaktion. withWorkflowRow = false leaves out the row in
     * work_item_workflow; WorkflowRuntime.start writes it then (task 16, operation workflow.start).
     */
    fun create(
        user: VirtualUser,
        withWorkflowRow: Boolean = true,
    ): UUID {
        val levelId =
            publicLevels.computeIfAbsent(user.projectId) { project ->
                jdbc
                    .sql("SELECT id FROM v_project_security_level_v1 WHERE project_id = ? AND rank = 0")
                    .param(project)
                    .query(UUID::class.java)
                    .single()
            }
        return checkNotNull(
            tx.execute {
                val number =
                    jdbc
                        .sql(
                            "UPDATE work_item_number_seq SET next_number = next_number + 1 WHERE project_id = :p RETURNING next_number - 1",
                        ).param("p", user.projectId)
                        .query(Long::class.java)
                        .single()
                val id = UuidV7.generate()
                jdbc
                    .sql(
                        """
                        INSERT INTO work_item (id, project_id, number, type_id, title, path, owner_id, reporter_id, priority, security_level_id)
                        VALUES (:id, :p, :number, :type, :title, CAST(:path AS ltree), :user, :user, 3, :level)
                        """.trimIndent(),
                    ).param("id", id)
                    .param("p", user.projectId)
                    .param("number", number)
                    .param("type", taskTypeId)
                    .param("title", "Created item $number")
                    .param("path", number.toString())
                    .param("user", user.userId)
                    .param("level", levelId)
                    .update()
                if (withWorkflowRow) {
                    jdbc
                        .sql(
                            """
                            INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id)
                            VALUES (:id, :p, :status, :version)
                            """.trimIndent(),
                        ).param("id", id)
                        .param("p", user.projectId)
                        .param("status", simpleOpenStatusId)
                        .param("version", simpleVersionId)
                        .update()
                }
                jdbc.sql("INSERT INTO work_item_schedule (work_item_id) VALUES (:id)").param("id", id).update()
                // status_key copies the workflow status (ADR 0008); without workflow row it stays NULL until start writes it.
                jdbc
                    .sql("INSERT INTO work_item_agile (work_item_id, project_id, status_key, rank) VALUES (:id, :p, :statusKey, :rank)")
                    .param("id", id)
                    .param("p", user.projectId)
                    .param("statusKey", if (withWorkflowRow) SIMPLE_OPEN_KEY else null)
                    .param("rank", number.toString(36).padStart(8, '0'))
                    .update()
                id
            },
        )
    }

    fun updateTitle(
        id: UUID,
        title: String,
        expectedRevision: Long,
    ): Boolean =
        jdbc
            .sql("UPDATE work_item SET title = :title, revision = revision + 1 WHERE id = :id AND revision = :expected")
            .param("title", title)
            .param("id", id)
            .param("expected", expectedRevision)
            .update() == 1

    fun rerank(
        id: UUID,
        rank: String,
        expectedRevision: Long,
    ): Boolean =
        jdbc
            .sql("UPDATE work_item_agile SET rank = :rank, revision = revision + 1 WHERE work_item_id = :id AND revision = :expected")
            .param("rank", rank)
            .param("id", id)
            .param("expected", expectedRevision)
            .update() == 1

    private fun op(
        name: String,
        body: (VirtualUser) -> Unit,
    ): Operation =
        object : Operation {
            override val name = name

            override fun run(user: VirtualUser) = body(user)
        }

    /** Reads the expected revision outside the timed part; a revision conflict is not an error. */
    private inner class UpdateTitle : Operation {
        override val name = "workitem.update_title"
        private val pending = ConcurrentHashMap<Int, Pair<UUID, Long>>()

        override fun prepare(user: VirtualUser) {
            val id = workload.randomItem(user)
            pending[user.index] =
                id to
                jdbc
                    .sql("SELECT revision FROM v_workitem_item_v1 WHERE id = ?")
                    .param(id)
                    .query(Long::class.java)
                    .single()
        }

        override fun run(user: VirtualUser) {
            val (id, revision) = checkNotNull(pending.remove(user.index)) { "update_title ran without prepare" }
            updateTitle(id, "Item updated by ${user.index} at revision $revision", revision)
        }
    }

    /** New rank: rank of a second random work item plus one random character of 0-9a-z; read outside the timed part. */
    private inner class Rerank : Operation {
        override val name = "agile.rerank"
        private val pending = ConcurrentHashMap<Int, Triple<UUID, String, Long>>()

        override fun prepare(user: VirtualUser) {
            val id = workload.randomItem(user)
            val other = workload.randomItem(user)
            val revision =
                jdbc
                    .sql(
                        "SELECT revision FROM v_agile_item_v1 WHERE work_item_id = ?",
                    ).param(id)
                    .query(Long::class.java)
                    .single()
            val otherRank =
                jdbc
                    .sql(
                        "SELECT rank FROM v_agile_item_v1 WHERE work_item_id = ?",
                    ).param(other)
                    .query(String::class.java)
                    .single()
            pending[user.index] = Triple(id, otherRank + RANK_CHARS[user.random.nextInt(RANK_CHARS.length)], revision)
        }

        override fun run(user: VirtualUser) {
            val (id, rank, revision) = checkNotNull(pending.remove(user.index)) { "rerank ran without prepare" }
            rerank(id, rank, revision)
        }
    }

    private companion object {
        const val SIMPLE_OPEN_KEY = "open"
        const val RANK_CHARS = "0123456789abcdefghijklmnopqrstuvwxyz"
    }
}
