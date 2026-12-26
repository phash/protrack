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
    private val both = mutableListOf<UUID>()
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
            both += project.id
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
        val sql =
            QuerySql(
                user,
                projectId,
                both.takeIf {
                    projectId == null
                },
            ) { emptyList() }.page(QueryRules.check(WorkItemQuery(where, sort), infos))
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

    /** Projekt `SMALL` mit [tickets] Tickets und ein Nutzer, der nur dieses sieht. */
    private fun smallProject(tickets: Int): Pair<UUID, UUID> {
        val (permissions, security) =
            jdbc
                .sql("SELECT permission_scheme_id, security_scheme_id FROM project WHERE id = :id")
                .param("id", project.id)
                .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, UUID::class.java) }
                .single()
        val small = data.project("SMALL", permissions, security)
        val ben = data.user("ben")
        val group = data.group("ben")
        data.groupMember(group, ben)
        data.member(small.id, jdbc.sql("SELECT id FROM role").query(UUID::class.java).single(), group)
        listOf(
            "INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id) " +
                "SELECT gen_random_uuid(), '${small.id}', number, type_id, title, CAST(number::text AS ltree), " +
                "'${small.securityLevelIds[0]}' FROM work_item WHERE project_id = '${project.id}' AND number <= $tickets",
            "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                "SELECT i.id, i.project_id, w.status_id, w.definition_version_id FROM work_item i " +
                "CROSS JOIN (SELECT status_id, definition_version_id FROM work_item_workflow LIMIT 1) w WHERE i.project_id = '${small.id}'",
            "ANALYZE",
        ).forEach { jdbc.sql(it).update() }
        return small.id to ben
    }

    /** Von Projekten, die der Nutzer nicht sieht, liest PostgreSQL keine Tickets: Die Dauer hängt nicht von ihrer Größe ab. */
    @Test
    fun `a member of a small project reads only its tickets across projects`() {
        val (small, ben) = smallProject(300)
        val query = QueryRules.check(WorkItemQuery(), infos)
        val sql = QuerySql(ben, null, listOf(small)) { emptyList() }

        for (statement in listOf(sql.page(query), sql.count(query))) {
            assertThat(explain(statement)).containsPattern("Index Cond: \\(+project_id = ANY").doesNotContain("Seq Scan on work_item ")
        }
        assertThat(searchAt().run(ben, null, null).count).isEqualTo(SearchCount(300, false))
    }

    /** 500 eigene Tickets neben 95 000 fremden mit denselben Wörtern: Keine Suche liest mehr als die eigenen. */
    @Test
    fun `a text search reads no ticket of a foreign project, with and without relevance`() {
        val (small, ben) = smallProject(500)
        val text = words("g")
        jdbc
            .sql(
                """
                INSERT INTO work_item (id, project_id, number, type_id, title, description, path, security_level_id)
                SELECT gen_random_uuid(), :project, g, (SELECT id FROM work_item_type), 'Ticket ' || g, $text, CAST(g::text AS ltree), :level
                  FROM generate_series(10001, 85000) g
                """.trimIndent(),
            ).param("project", project.id)
            .param("level", project.securityLevelIds[0])
            .update()
        listOf(
            "UPDATE work_item SET description = ${words("number")} WHERE number <= 10000",
            "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                "SELECT i.id, i.project_id, w.status_id, w.definition_version_id FROM work_item i " +
                "CROSS JOIN (SELECT status_id, definition_version_id FROM work_item_workflow LIMIT 1) w WHERE i.number > 10000",
            "INSERT INTO work_item_comment (id, work_item_id, body, body_html, actor_kind, principal_id) " +
                "SELECT gen_random_uuid(), id, 'der drucker', '', 'human', '$ben' FROM work_item WHERE number > 10000 OR project_id = '$small'",
            "VACUUM (ANALYZE)",
        ).forEach { jdbc.sql(it).update() }
        assertThat(jdbc.sql("SELECT count(*) FROM work_item").query(Long::class.java).single()).isEqualTo(95_500)

        val texts = listOf("drucker", "drucker fehler", "drucker fehler der", "\"drucker fehler\"", "\"der drucker\"", "drucker -fehler")
        repeat(2) {
            for (text in texts) {
                for (sort in listOf(emptyList(), listOf(QuerySort(QuerySortField.RELEVANCE)))) {
                    for (scope in listOf(small, null)) {
                        val query = QueryRules.check(WorkItemQuery(matching(text), sort), infos)
                        val sql = QuerySql(ben, scope, listOf(small).takeIf { scope == null }) { emptyList() }
                        for (statement in listOf(sql.page(query), sql.count(query))) {
                            val plan = explain(statement, "ANALYZE, COSTS OFF, TIMING OFF, BUFFERS OFF")
                            // Zeilen aller Durchläufe eines Knotens und was er wegfiltert. Ein Bitmap Index Scan liest nur Einträge
                            // des Index, keine Tickets und keinen Volltext.
                            val lines = plan.lines().filterNot { "Bitmap Index Scan" in it }
                            val read =
                                lines.mapNotNull { ROWS.find(it)?.destructured }.map { (rows, loops) ->
                                    rows.toDouble() *
                                        loops.toLong()
                                }
                            val rows = read + lines.mapNotNull { REMOVED.find(it) }.map { it.groupValues[1].toDouble() }
                            assertThat(rows).describedAs("$text $sort $scope\n$plan").hasSizeGreaterThan(5).allMatch { it <= 5_000 }
                            listOf("work_item_search", "work_item_comment_search").forEach { table ->
                                assertThat(Regex(" on $table( |$)").findAll(lines.joinToString("\n")).count())
                                    .describedAs("$table\n$plan")
                                    .isEqualTo(1)
                            }
                        }
                    }
                }
            }
            jdbc.sql("ANALYZE").update()
        }
    }

    /** Häufige Wörter in wechselnder Zusammenstellung, abhängig von der Nummer [n]. */
    private fun words(n: String) =
        "CASE WHEN $n % 2 = 0 THEN 'drucker ' ELSE '' END || CASE WHEN $n % 3 = 0 THEN 'fehler ' ELSE '' END || " +
            "CASE WHEN $n % 5 = 0 THEN 'der ' ELSE '' END || 'wort' || $n % 1000"

    private fun explain(
        statement: SqlFragment,
        options: String = "COSTS ON",
    ) = JdbcTemplate(dataSource)
        .queryUnprepared(SqlFragment("EXPLAIN ($options) ${statement.sql}", statement.params)) { rs, _ -> rs.getString(1) }
        .joinToString("\n")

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

    private companion object {
        val ROWS = Regex("actual rows=([0-9.]+) loops=([0-9]+)")
        val REMOVED = Regex("Rows Removed by .*: ([0-9]+)")
    }
}
