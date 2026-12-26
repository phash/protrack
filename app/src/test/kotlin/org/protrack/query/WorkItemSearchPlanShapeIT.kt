package org.protrack.query

import com.zaxxer.hikari.HikariDataSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.SqlFragment
import org.protrack.project.PermissionAction
import org.protrack.query.QueryField.Custom
import org.protrack.query.QueryField.Fixed
import org.protrack.query.internal.CheckedQuery
import org.protrack.query.internal.CheckedQuery.QueryRules
import org.protrack.query.internal.FEW_HITS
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
        val security = data.securityScheme("s", listOf("public", "secret")).id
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
        val token = data.token(user)
        listOf(
            "UPDATE work_item c SET parent_id = p.id FROM work_item p " +
                "WHERE nlevel(c.path) = 2 AND p.project_id = c.project_id AND p.number = c.number - c.number % 1000 + 1000",
            "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                "SELECT id, project_id, '$open', '$version' FROM work_item",
            "INSERT INTO work_item_comment (id, work_item_id, body, body_html, actor_kind, principal_id) " +
                "SELECT gen_random_uuid(), id, title, '', 'human', '$user' FROM work_item",
            "INSERT INTO activity (id, work_item_id, actor_kind, principal_id, token_id, field, cause_kind) " +
                "SELECT gen_random_uuid(), id, k.kind, '$user', k.token, 'title', 'direct' FROM work_item " +
                "JOIN (VALUES ('human', NULL), ('agent', CAST('$token' AS uuid))) AS k (kind, token) ON k.kind = 'human' OR number % 1000 = 0",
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
        val plans = mutableListOf<String>()
        val sql = translator(user, projectId, both, plans)
        plans += explain(sql.page(QueryRules.check(WorkItemQuery(where, sort), infos)))
        return plans.joinToString("\n")
    }

    /** Übersetzer, der die Treffer eines Texts liest wie im Betrieb und den Plan davon in [plans] legt. */
    private fun translator(
        userId: UUID,
        projectId: UUID?,
        visible: List<UUID>,
        plans: MutableList<String>,
        options: String = "COSTS ON",
    ) = QuerySql(Actor.human(userId), projectId, visible.takeIf { projectId == null }, { emptyList() }) { _, sql ->
        plans += explain(sql, options)
        JdbcTemplate(dataSource).queryUnprepared(sql) { rs, _ -> rs.getObject(1, UUID::class.java) }.takeIf { it.size <= FEW_HITS }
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
    private fun smallProject(
        tickets: Int,
        analyzed: Boolean = true,
    ): Pair<UUID, UUID> {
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
        listOfNotNull(
            "INSERT INTO work_item (id, project_id, number, type_id, title, description, path, security_level_id) " +
                "SELECT gen_random_uuid(), '${small.id}', number, type_id, title, description, CAST(number::text AS ltree), " +
                "'${small.securityLevelIds[0]}' FROM work_item WHERE project_id = '${project.id}' AND number <= $tickets",
            "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                "SELECT i.id, i.project_id, w.status_id, w.definition_version_id FROM work_item i " +
                "CROSS JOIN (SELECT status_id, definition_version_id FROM work_item_workflow LIMIT 1) w WHERE i.project_id = '${small.id}'",
            "ANALYZE".takeIf { analyzed },
        ).forEach { jdbc.sql(it).update() }
        return small.id to ben
    }

    /** Von Projekten, die der Nutzer nicht sieht, liest PostgreSQL keine Tickets: Die Dauer hängt nicht von ihrer Größe ab. */
    @Test
    fun `a member of a small project reads only its tickets across projects`() {
        val (small, ben) = smallProject(300)
        val query = QueryRules.check(WorkItemQuery(), infos)
        val sql = translator(ben, null, listOf(small), mutableListOf())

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
                        assertReadsAtMost(5_000, ben, small, scope, query)
                    }
                }
            }
            jdbc.sql("ANALYZE").update()
        }
    }

    private fun commonSearches(): List<CheckedQuery> {
        val texts = listOf("drucker", "drucker fehler", "drucker fehler der", "\"drucker fehler\"", "wort77").map(::matching)
        val ranked = listOf(QuerySort(QuerySortField.RELEVANCE))
        return (texts.map { WorkItemQuery(it) } + texts.map { WorkItemQuery(it, ranked) }).map { QueryRules.check(it, infos) }
    }

    /** Die Statistik kennt das kleine Projekt nicht, PostgreSQL erwartet darin eine Zeile; ein quadratischer Plan läse Millionen. */
    @Test
    fun `a project unknown to the statistics is read once, not once per ticket`() =
        withoutAutovacuum {
            jdbc.sql("UPDATE work_item SET description = ${words("number")}").update()
            jdbc.sql("VACUUM (ANALYZE)").update()
            val (small, ben) = smallProject(2_000, analyzed = false)
            assertUnknownToStatistics(small)
            for (query in commonSearches() + QueryRules.check(WorkItemQuery(), infos)) {
                for (scope in listOf(small, null)) assertReadsAtMost(50_000, ben, small, scope, query)
            }
            assertUnknownToStatistics(small)
        }

    /**
     * 500 sichtbare neben 9 500 Tickets zu hoher Stufe im selben Projekt: Die Suche liest auch die verborgenen, denn die Eingrenzung kennt nur
     * Projekte, aber jedes nur einmal. Die Dauer wächst also mit ihrer Zahl, nicht mit dem Quadrat.
     */
    @Test
    fun `tickets hidden by their level are read once, not once per visible ticket`() {
        jdbc.sql("UPDATE work_item SET description = ${words("number")}").update()
        jdbc
            .sql("UPDATE work_item SET security_level_id = :secret WHERE project_id = :project AND number > 500")
            .param("secret", project.securityLevelIds[1])
            .param("project", project.id)
            .update()
        jdbc.sql("VACUUM (ANALYZE)").update()
        for (query in commonSearches()) {
            for (scope in listOf(project.id, null)) assertReadsAtMost(50_000, user, project.id, scope, query)
        }
        assertThat(searchAt().run(user, project.id, matching("drucker")).count).isEqualTo(SearchCount(250, false))
    }

    /**
     * Kein Knoten eines Plans liest oder verwirft in allen Durchläufen zusammen mehr als [rows] Zeilen, und jede Anweisung liest jede Quelle
     * des Volltexts höchstens einmal: Seite, Zahl und das Lesen weniger Treffer. [query] hat keine oder genau eine Bedingung `text`. Ein
     * Bitmap Index Scan liest nur Einträge des Index, keine Tickets und keinen Volltext.
     */
    private fun assertReadsAtMost(
        rows: Int,
        userId: UUID,
        project: UUID,
        scope: UUID?,
        query: CheckedQuery,
    ) {
        val options = "ANALYZE, COSTS OFF, TIMING OFF, BUFFERS OFF"
        val reads = mutableListOf<String>()
        val sql = translator(userId, scope, listOf(project), reads, options)
        // Die zweite Fassung liest viele Treffer in der Anweisung selbst.
        val many = QuerySql(Actor.human(userId), scope, listOf(project).takeIf { scope == null }, { emptyList() }) { _, _ -> null }
        val ranked = query.sort.any { it.field == QuerySortField.RELEVANCE }
        val texts = if (query.where == null) 0 else 1
        val plans =
            listOf(many.page(query), many.count(query)).map { explain(it, options) to texts } +
                (explain(sql.page(query), options) to if (ranked) texts else 0) + (explain(sql.count(query), options) to 0) +
                reads.map { it to 1 }
        assertThat(reads).hasSize(
            if (texts == 0) {
                0
            } else if (ranked) {
                1
            } else {
                2
            },
        )
        for ((plan, readsOfText) in plans) {
            val lines = plan.lines().filterNot { "Bitmap Index Scan" in it }
            assertThat(lines.count { ROWS.containsMatchIn(it) }).isGreaterThan(3)
            assertThat(rowsOfAllLoops(lines)).describedAs("${query.where} ${query.sort} $scope\n$plan").allMatch { it <= rows }
            listOf("work_item_search", "work_item_comment_search").forEach { table ->
                assertThat(Regex(" on $table( |$)").findAll(lines.joinToString("\n")).count())
                    .describedAs("$table\n$plan")
                    .isEqualTo(readsOfText)
            }
        }
    }

    /** Gelesene und verworfene Zeilen je Knoten. PostgreSQL nennt beide als Mittel eines Durchlaufs, die Durchläufe nur beim Knoten selbst. */
    private fun rowsOfAllLoops(plan: List<String>): List<Double> {
        var loops = 0L
        return plan.mapNotNull { line ->
            val node = ROWS.find(line)
            if (node != null) loops = node.groupValues[2].toLong()
            (node ?: REMOVED.find(line))?.let { it.groupValues[1].toDouble() * loops }
        }
    }

    @Test
    fun `rows removed in every loop count as often as they are read`() {
        val inner = "SELECT b FROM generate_series(1, 100) b WHERE a + b < 0 OFFSET 0"
        val statement = SqlFragment("SELECT * FROM generate_series(1, 100) a CROSS JOIN LATERAL ($inner) c", emptyMap())
        val plan = explain(statement, "ANALYZE, COSTS OFF, TIMING OFF, BUFFERS OFF")
        assertThat(rowsOfAllLoops(plan.lines()).max()).describedAs(plan).isEqualTo(10_000.0)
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
        val REMOVED = Regex("Rows Removed by .*: ([0-9.]+)")
    }
}
