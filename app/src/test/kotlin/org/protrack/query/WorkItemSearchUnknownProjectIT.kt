package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.project.PermissionAction
import org.protrack.testsupport.TestData
import java.util.UUID

private const val TICKETS = 5_000

/**
 * Suche in einem neuen oder importierten Projekt, das die Statistik von PostgreSQL noch nicht kennt: Es erwartet darin eine Zeile und
 * darf trotzdem nichts je Ticket neu lesen. Mit der echten Zeitgrenze; quadratische Pläne brauchen hier 6 bis 20 Sekunden.
 */
class WorkItemSearchUnknownProjectIT : SearchTestBase() {
    private lateinit var user: UUID
    private lateinit var type: UUID
    private lateinit var status: Pair<UUID, UUID>
    private lateinit var known: TestData.ProjectIds
    private lateinit var imported: TestData.ProjectIds
    private val tables = listOf("work_item", "work_item_workflow", "work_item_search", "work_item_comment_search", "work_item_comment")

    @BeforeEach
    fun projects() {
        val role = data.role("r")
        val permissions = data.permissionScheme("s", mapOf(role to setOf(PermissionAction.VIEW)))
        val security = data.securityScheme("s", listOf("public")).id
        user = data.user("anna")
        val group = data.group("g")
        data.groupMember(group, user)
        type = data.type("task")
        status = data.workflowStatus()
        known = data.project("OLD", permissions, security)
        imported = data.project("NEW", permissions, security)
        data.member(imported.id, role, group)
        // Sonst erneuert PostgreSQL die Statistik womöglich mitten im Test.
        tables.forEach { jdbc.sql("ALTER TABLE $it SET (autovacuum_enabled = false)").update() }
    }

    @AfterEach
    fun autovacuum() = tables.forEach { jdbc.sql("ALTER TABLE $it RESET (autovacuum_enabled)").update() }

    private fun fill(
        project: TestData.ProjectIds,
        tickets: Int,
    ) {
        val words =
            "'wort' || g % 4000 || CASE WHEN g % 2 = 0 THEN ' drucker fehler' ELSE '' END || CASE WHEN g % 3 = 0 THEN ' der' ELSE '' END " +
                "|| repeat(' fülltext aus vielen wörtern', 15)"
        listOf(
            "INSERT INTO work_item (id, project_id, number, type_id, title, description, path, security_level_id) " +
                "SELECT gen_random_uuid(), '${project.id}', g, '$type', 'Ticket ' || g, $words, CAST(g::text AS ltree), " +
                "'${project.securityLevelIds[0]}' FROM generate_series(1, $tickets) g",
            "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                "SELECT id, project_id, '${status.first}', '${status.second}' FROM work_item WHERE project_id = '${project.id}'",
            "INSERT INTO work_item_comment (id, work_item_id, body, body_html, actor_kind, principal_id) " +
                "SELECT gen_random_uuid(), id, 'der drucker', '', 'human', '$user' FROM work_item WHERE project_id = '${project.id}'",
        ).forEach { jdbc.sql(it).update() }
    }

    @Test
    fun `every search in a project unknown to the statistics ends in time`() {
        fill(known, 40_000)
        jdbc.sql("VACUUM (ANALYZE)").update()
        fill(imported, TICKETS)

        val half = TICKETS / 2
        val open = condition(QueryField.Fixed.STATUS_CATEGORY, QueryOp.EQ, text("open"))
        val cases =
            listOf(
                null to TICKETS,
                open to TICKETS,
                matching("drucker") to TICKETS,
                matching("fehler") to half,
                matching("drucker fehler") to half,
                matching("drucker fehler der") to TICKETS / 6,
                matching("\"drucker fehler\"") to half,
                matching("wort77") to 2,
                QueryNode.And(listOf(matching("drucker"), matching("fehler"))) to half,
                QueryNode.Or(listOf(matching("fehler"), matching("\"der drucker\""))) to TICKETS,
                QueryNode.Not(matching("drucker fehler")) to half,
            )
        val search = searchAt()
        val slow = mutableListOf<String>()
        for ((where, hits) in cases) {
            val sorts = if (where is QueryNode.Condition && where != open) listOf(emptyList(), listOf(RELEVANCE)) else listOf(emptyList())
            for (sort in sorts) {
                for (scope in listOf(imported.id, null)) {
                    try {
                        val page = search.run(user, scope, where, sort)
                        assertThat(page.count).describedAs("$where").isEqualTo(SearchCount(hits, false))
                        assertThat(page.rows).hasSize(minOf(hits, QueryLimits.PAGE))
                    } catch (e: QueryException) {
                        slow += "${e.key} $where $sort $scope"
                    }
                }
            }
        }
        assertThat(slow).isEmpty()
    }

    private companion object {
        val RELEVANCE = QuerySort(QuerySortField.RELEVANCE)
    }
}
