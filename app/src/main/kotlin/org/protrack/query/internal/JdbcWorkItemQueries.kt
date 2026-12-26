package org.protrack.query.internal

import org.protrack.common.Actor
import org.protrack.query.AccessPredicate
import org.protrack.query.KeysetPage
import org.protrack.query.WorkItemFilter
import org.protrack.query.WorkItemPage
import org.protrack.query.WorkItemQueries
import org.protrack.query.WorkItemRow
import org.protrack.query.WorkItemSort
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.util.UUID

/**
 * Liest Arbeitspakete über die Leseviews. Die Bedingung aus [AccessPredicate] steht in der WHERE-Klausel derselben
 * Anweisung wie ORDER BY und LIMIT beziehungsweise count(*); keine Unterabfrage begrenzt vorher, Kotlin filtert nichts nach.
 */
@Repository
class JdbcWorkItemQueries(
    private val jdbc: JdbcClient,
) : WorkItemQueries {
    override fun list(
        actor: Actor,
        filter: WorkItemFilter,
        sort: WorkItemSort,
        page: KeysetPage,
    ): WorkItemPage {
        val access = AccessPredicate.workItem("w", actor)
        val conditions = mutableListOf(access.sql)
        val params = access.params.toMutableMap()
        addFilter(filter, conditions, params)
        val (agileJoin, order) =
            when (sort) {
                WorkItemSort.NUMBER_ASC -> "LEFT JOIN v_agile_item_v1 a ON a.work_item_id = w.id" to "w.number, w.id"
                WorkItemSort.RANK_ASC -> "JOIN v_agile_item_v1 a ON a.work_item_id = w.id" to "a.rank, w.id"
            }
        page.after?.let { after ->
            when (sort) {
                WorkItemSort.NUMBER_ASC -> {
                    val cursor = KeysetCursor.decodeNumber(after)
                    conditions += "(w.number, w.id) > (:afterNumber, :afterId)"
                    params["afterNumber"] = cursor.number
                    params["afterId"] = cursor.id
                }

                WorkItemSort.RANK_ASC -> {
                    val cursor = KeysetCursor.decodeRank(after)
                    conditions += "(a.rank, w.id) > (:afterRank, :afterId)"
                    params["afterRank"] = cursor.rank
                    params["afterId"] = cursor.id
                }
            }
        }
        params["limit"] = page.size + 1
        val rows =
            jdbc
                .sql(
                    """
                    SELECT w.id, w.project_id, w.number, w.title, wf.status_key, a.rank
                      FROM v_workitem_item_v1 w
                      JOIN v_workflow_item_v2 wf ON wf.work_item_id = w.id
                      $agileJoin
                     WHERE ${conditions.joinToString("\n   AND ")}
                     ORDER BY $order
                     LIMIT :limit
                    """.trimIndent(),
                ).params(params)
                .query { rs, _ ->
                    WorkItemRow(
                        id = rs.getObject("id", UUID::class.java),
                        projectId = rs.getObject("project_id", UUID::class.java),
                        number = rs.getLong("number"),
                        title = rs.getString("title"),
                        statusKey = rs.getString("status_key"),
                        rank = rs.getString("rank"),
                    )
                }.list()
        if (rows.size <= page.size) return WorkItemPage(rows, null)
        val shown = rows.take(page.size)
        val last = shown.last()
        val next =
            when (sort) {
                WorkItemSort.NUMBER_ASC -> KeysetCursor.ByNumber(last.number, last.id)
                WorkItemSort.RANK_ASC -> KeysetCursor.ByRank(checkNotNull(last.rank), last.id)
            }
        return WorkItemPage(shown, next.encode())
    }

    override fun count(
        actor: Actor,
        filter: WorkItemFilter,
    ): Long {
        val access = AccessPredicate.workItem("w", actor)
        val conditions = mutableListOf(access.sql)
        val params = access.params.toMutableMap()
        addFilter(filter, conditions, params)
        return jdbc
            .sql(
                """
                SELECT count(*)
                  FROM v_workitem_item_v1 w
                  JOIN v_workflow_item_v2 wf ON wf.work_item_id = w.id
                 WHERE ${conditions.joinToString("\n   AND ")}
                """.trimIndent(),
            ).params(params)
            .query(Long::class.java)
            .single()
    }

    private fun addFilter(
        filter: WorkItemFilter,
        conditions: MutableList<String>,
        params: MutableMap<String, Any?>,
    ) {
        filter.projectId?.let {
            conditions += "w.project_id = :projectId"
            // Same project on the workflow row (ADR 0008): count reads the open rows of the project from work_item_workflow_project_idx.
            // Join equality instead of a second :projectId (decision E-G3-11): the driver binds every occurrence of a named parameter as
            // its own $n, and the generic plan multiplied two independent project conditions (join estimated at 1 row, Hash Join and
            // Sort over the whole project per page). With w.project_id = $n and the equality, PostgreSQL forms one equivalence class,
            // derives wf.project_id = $n for the index and estimates the project once.
            conditions += "wf.project_id = w.project_id"
            params["projectId"] = it
        }
        filter.ownerId?.let {
            conditions += "w.owner_id = :ownerId"
            params["ownerId"] = it
        }
        filter.statusCategory?.let {
            conditions += "wf.status_category = :statusCategory"
            params["statusCategory"] = it
        }
    }
}
