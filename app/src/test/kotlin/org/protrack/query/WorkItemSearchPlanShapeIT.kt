package org.protrack.query

import com.zaxxer.hikari.HikariDataSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.ActorKind
import org.protrack.common.SqlFragment
import org.protrack.project.PermissionAction
import org.protrack.query.QueryField.Custom
import org.protrack.query.QueryField.Fixed
import org.protrack.query.internal.CheckedQuery.QueryRules
import org.protrack.query.internal.QuerySql
import org.protrack.query.internal.queryUnprepared
import org.protrack.testsupport.TestData
import org.protrack.workitem.FieldType
import org.springframework.jdbc.core.JdbcTemplate
import java.util.UUID

/** Die Abfragen lesen ihre Indizes, auch hinter der Rechtebedingung. Sichert die Form des Plans, nicht die Dauer. */
class WorkItemSearchPlanShapeIT : SearchTestBase() {
    private lateinit var user: UUID
    private lateinit var project: TestData.ProjectIds
    private lateinit var color: UUID
    private lateinit var red: UUID

    /** Zwei Projekte mit zusammen 20 000 Tickets; jedes tausendste ist selten, rot und von einem Agenten geändert. */
    @BeforeEach
    fun tickets() {
        val role = data.role("r")
        val permissions = data.permissionScheme("s", mapOf(role to setOf(PermissionAction.VIEW)))
        val security = data.securityScheme("s", listOf("public")).id
        user = data.user("anna")
        val group = data.group("g")
        data.groupMember(group, user)
        val type = data.type("task")
        val (open, version) = data.workflowStatus()
        color = data.field("color", "select")
        red = data.option(color, "Rot", 0)
        data.binding(type, color)
        for (key in listOf("PT", "QQ")) {
            project = data.project(key, permissions, security)
            data.member(project.id, role, group)
            jdbc
                .sql(
                    """
                    INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id, custom)
                    SELECT gen_random_uuid(), :project, g, :type, 'Ticket ' || CASE WHEN g % 1000 = 0 THEN 'selten' ELSE 'normal' END,
                           CAST(CASE WHEN g % 1000 BETWEEN 1 AND 9 THEN (g - g % 1000 + 1000) || '.' || g ELSE g::text END AS ltree), :level,
                           CASE WHEN g % 1000 = 0 THEN jsonb_build_object(CAST(:color AS text), CAST(:red AS text)) ELSE '{}' END
                      FROM generate_series(1, 10000) g
                    """.trimIndent(),
                ).param("project", project.id)
                .param("type", type)
                .param("level", project.securityLevelIds[0])
                .param("color", "$color")
                .param("red", "$red")
                .update()
        }
        listOf(
            "UPDATE work_item c SET parent_id = p.id FROM work_item p " +
                "WHERE nlevel(c.path) = 2 AND p.project_id = c.project_id AND p.number = c.number - c.number % 1000 + 1000",
            "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                "SELECT id, project_id, '$open', '$version' FROM work_item",
            "INSERT INTO work_item_comment (id, work_item_id, body, body_html, actor_kind, principal_id) " +
                "SELECT gen_random_uuid(), id, title, '', 'human', '$user' FROM work_item",
            "INSERT INTO activity (id, work_item_id, actor_kind, principal_id, token_id, field, cause_kind) " +
                "SELECT gen_random_uuid(), id, k.kind, '$user', k.token, 'title', 'direct' FROM work_item " +
                "JOIN (VALUES ('human', NULL), ('agent', gen_random_uuid())) AS k (kind, token) ON k.kind = 'human' OR number % 1000 = 0",
            // VACUUM leert auch die Warteliste der GIN-Indizes.
            "VACUUM (ANALYZE)",
        ).forEach { jdbc.sql(it).update() }
    }

    private val infos get() =
        Fixed.entries.map { QueryFieldInfo.fixed(it) } +
            QueryFieldInfo.custom(color, FieldType.SELECT, false, listOf(QueryOption(red, "Rot")))

    private fun plan(
        where: QueryNode?,
        projectId: UUID? = null,
        sort: List<QuerySort> = emptyList(),
    ): String {
        val sql = QuerySql(user, projectId) { emptyList() }.page(QueryRules.check(WorkItemQuery(where, sort), infos))
        return JdbcTemplate(
            dataSource,
        ).queryUnprepared(SqlFragment("EXPLAIN ${sql.sql}", sql.params)) { rs, _ -> rs.getString(1) }.joinToString("\n")
    }

    private fun hits(where: QueryNode) = searchAt().run(user, null, where).rows.size

    @Test
    fun `the list of a project is read in the order of its index`() {
        listOf(null, condition(Fixed.STATUS_CATEGORY, QueryOp.EQ, text("open"))).forEach { where ->
            assertThat(
                plan(where, project.id).substringBefore("CTE Scan on page"),
            ).contains("work_item_project_id_number_key").doesNotContain("Seq Scan on work_item")
        }
    }

    @Test
    fun `selective conditions read their index`() {
        val root =
            searchAt()
                .run(user, project.id, condition(Fixed.NUMBER, QueryOp.EQ, number("1000")))
                .rows
                .single()
                .id
        val agent = condition(Fixed.CHANGED, QueryOp.MATCHES, QueryValue.Change(by = ActorKind.AGENT))
        val cases =
            listOf(
                Triple(matching("selten"), listOf("work_item_search_document_gin", "work_item_comment_search_document_gin"), 20),
                Triple(agent, listOf("activity_agent_idx"), 20),
                Triple(condition(Custom(color), QueryOp.EQ, text(red)), listOf("work_item_custom_gin"), 20),
                Triple(condition(Custom(color), QueryOp.IN, many(red, red)), listOf("work_item_custom_gin"), 20),
                Triple(condition(Fixed.PARENT, QueryOp.EQ, text(root)), listOf("work_item_parent_idx"), 9),
                Triple(condition(Fixed.PARENT, QueryOp.UNDER, text(root)), listOf("work_item_path_gist"), 9),
            )
        for ((where, indexes, hits) in cases) {
            val both = QueryNode.And(listOf(where, condition(Fixed.STATUS_CATEGORY, QueryOp.EQ, text("open"))))
            listOf(where, both).forEach { assertThat(plan(it)).contains(indexes).doesNotContain("Seq Scan on work_item ") }
            assertThat(hits(where)).isEqualTo(hits)
        }
    }

    /** Unter `or` und `not` liest PostgreSQL alle sichtbaren Tickets, den Volltext und die Historie aber einmal über ihren Index. */
    @Test
    fun `text and changes keep their index under or and not`() {
        val text = matching("selten")
        val agent = condition(Fixed.CHANGED, QueryOp.MATCHES, QueryValue.Change(by = ActorKind.AGENT))
        val number = condition(Fixed.NUMBER, QueryOp.EQ, number("5"))
        for (where in listOf(QueryNode.Or(listOf(text, agent, number)), QueryNode.And(listOf(QueryNode.Not(text), QueryNode.Not(agent))))) {
            assertThat(plan(where))
                .contains("work_item_search_document_gin", "work_item_comment_search_document_gin", "activity_agent_idx")
                .doesNotContain("Seq Scan on work_item_search", "Seq Scan on work_item_comment_search", "Seq Scan on activity")
        }
        assertThat(hits(QueryNode.Or(listOf(text, agent, number)))).isEqualTo(22)
    }

    @Test
    fun `no execution leaves a prepared statement behind`() {
        val search = searchAt()
        // Andere Klassen teilen sich die Verbindungen und dürfen vorbereiten; hier zählt nur, was ab jetzt entsteht.
        val begin = jdbc.sql("SELECT CAST(clock_timestamp() AS text)").query(String::class.java).single()
        repeat(12) { search.run(user, project.id, matching("selten"), listOf(QuerySort(QuerySortField.RELEVANCE))) }
        val connections = List((dataSource as HikariDataSource).maximumPoolSize) { dataSource.connection }
        try {
            for (connection in connections) {
                connection.createStatement().use { s ->
                    val since =
                        "SELECT statement FROM pg_prepared_statements " +
                            "WHERE prepare_time >= '$begin' AND statement LIKE '%v_workitem_%'"
                    s.executeQuery(since).use { assertThat(if (it.next()) it.getString(1) else null).isNull() }
                }
            }
        } finally {
            connections.forEach { it.close() }
        }
    }
}
