package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.common.SqlFragment
import org.protrack.project.PermissionAction
import org.protrack.query.internal.CheckedQuery.QueryRules
import org.protrack.query.internal.FEW_HITS
import org.protrack.query.internal.QuerySql
import org.protrack.query.internal.queryUnprepared
import org.springframework.jdbc.core.ColumnMapRowMapper
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.PreparedStatementCreator
import org.springframework.jdbc.core.RowMapper
import java.util.UUID

private const val TICKETS = 6_000
private const val VISIBLE = 5_500
private const val COMMENTED = 100

/** Treffer eines Texts stehen als Liste oder als Unterabfrage in der Anweisung. Beides bedeutet dasselbe, und die Grenze stimmt genau. */
class WorkItemSearchFormsIT : SearchTestBase() {
    private lateinit var user: UUID
    private lateinit var project: UUID
    private lateinit var statements: Recording

    /** Merkt sich jede Anweisung mit ihren Werten. */
    private class Recording(
        template: JdbcTemplate,
    ) : JdbcTemplate(template.dataSource!!) {
        val all = mutableListOf<String>()

        override fun <T> query(
            psc: PreparedStatementCreator,
            rowMapper: RowMapper<T>,
        ): List<T> =
            super.query(
                PreparedStatementCreator { connection ->
                    psc.createPreparedStatement(connection).also {
                        all +=
                            "$it".substringAfter(" wrapping ").trim()
                    }
                },
                rowMapper,
            )

        fun startingWith(sql: String) = all.filter { it.startsWith(sql) }
    }

    /**
     * Tickets mit häufigen und seltenen Wörtern, die letzten 500 zu hoher Stufe. `genau` hat 5 000 Treffer, `mehr` 5 001; `doppelt` hat
     * 5 001 Treffer in 5 000 Tickets, eines davon trifft auch im Kommentar.
     */
    @BeforeEach
    fun tickets() {
        assertThat(FEW_HITS).isEqualTo(5_000)
        val role = data.role("r")
        val permissions = data.permissionScheme("s", mapOf(role to setOf(PermissionAction.VIEW)))
        val security = data.securityScheme("s", listOf("public", "secret")).id
        user = data.user("anna")
        val group = data.group("g")
        data.groupMember(group, user)
        val type = data.type("task")
        val (open, version) = data.workflowStatus()
        val ids = data.project("PT", permissions, security)
        project = ids.id
        data.member(project, role, group)
        val words =
            "concat_ws(' ', CASE WHEN g % 2 = 0 THEN 'drucker' END, CASE WHEN g % 3 = 0 THEN 'fehler' END, 'wort' || g % 1000, " +
                "CASE WHEN g <= 5000 THEN 'genau doppelt' END, CASE WHEN g <= 5001 THEN 'mehr' END)"
        listOf(
            "INSERT INTO work_item (id, project_id, number, type_id, title, description, path, security_level_id) " +
                "SELECT gen_random_uuid(), '$project', g, '$type', 'Ticket', $words, CAST(g::text AS ltree), " +
                "CASE WHEN g <= $VISIBLE THEN CAST('${ids.securityLevelIds[0]}' AS uuid) ELSE '${ids.securityLevelIds[1]}' END " +
                "FROM generate_series(1, $TICKETS) g",
            "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                "SELECT id, project_id, '$open', '$version' FROM work_item",
            "INSERT INTO work_item_comment (id, work_item_id, body, body_html, actor_kind, principal_id) " +
                "SELECT gen_random_uuid(), id, CASE WHEN number = 1 THEN 'drucker doppelt' ELSE 'drucker' END, '', 'human', '$user' " +
                "FROM work_item WHERE number <= $COMMENTED",
            "VACUUM (ANALYZE)",
        ).forEach { jdbc.sql(it).update() }
        statements = Recording(JdbcTemplate(dataSource))
    }

    @Test
    fun `up to 5 000 hits are a list, from 5 001 on a subquery, and none is lost`() {
        val cases = listOf(Triple("genau", 5_000, true), Triple("mehr", 5_001, false), Triple("doppelt", 5_000, false))
        for ((word, tickets, few) in cases) {
            statements.all.clear()
            val page = searchAt(template = statements).run(user, project, matching(word))
            assertThat(page.count).describedAs(word).isEqualTo(SearchCount(tickets, false))
            assertThat(page.rows.map { it.number.toInt() }).isEqualTo((1..QueryLimits.PAGE).toList())
            val both = statements.startingWith("WITH page") + statements.startingWith("SELECT count(*)")
            assertThat(both).hasSize(2)
            for (statement in both) {
                assertThat("unnest(ARRAY(" !in statement).describedAs("$word als Liste").isEqualTo(few)
                assertThat("w.id = ANY(" in statement).describedAs("$word als Liste").isEqualTo(few)
            }
        }
    }

    @Test
    fun `page and count share one read of the hits of each text`() {
        val two = QueryNode.And(listOf(matching("drucker"), QueryNode.Not(matching("mehr"))))
        for ((where, reads) in listOf(matching("drucker") to 1, matching("mehr") to 1, two to 2)) {
            statements.all.clear()
            searchAt(template = statements).run(user, project, where)
            assertThat(statements.startingWith("WITH page")).hasSize(1)
            assertThat(statements.startingWith("SELECT count(*)")).hasSize(1)
            assertThat(statements.startingWith("WITH hits")).describedAs("$where").hasSize(reads)
        }
    }

    @Test
    fun `both forms find the same tickets in the same order`() {
        val ranked = listOf(QuerySort(QuerySortField.RELEVANCE))
        val texts =
            listOf<Pair<String, (Int) -> Boolean>>(
                "drucker" to { it % 2 == 0 || it <= COMMENTED },
                "drucker fehler" to { it % 6 == 0 },
                "\"drucker fehler\"" to { it % 6 == 0 },
                "drucker -fehler" to { (it % 2 == 0 && it % 3 != 0) || it <= COMMENTED },
                "fehler or wort77" to { it % 3 == 0 || it % 1000 == 77 },
                "wort77" to { it % 1000 == 77 },
                "mehr" to { it <= 5_001 },
                "PT-12" to { it == 12 },
                "gibtesnicht" to { false },
            )
        val (drucker, fehler, rare) = listOf("drucker", "fehler", "wort77").map(::matching)
        val nested =
            listOf<Pair<QueryNode, (Int) -> Boolean>>(
                QueryNode.And(listOf(drucker, fehler)) to { (it % 2 == 0 || it <= COMMENTED) && it % 3 == 0 },
                QueryNode.Or(listOf(fehler, rare)) to { it % 3 == 0 || it % 1000 == 77 },
                QueryNode.Not(drucker) to { it % 2 != 0 && it > COMMENTED },
                QueryNode.And(listOf(drucker, QueryNode.Not(fehler))) to { (it % 2 == 0 || it <= COMMENTED) && it % 3 != 0 },
            )
        val queries =
            texts.flatMap { (text, matches) -> listOf(emptyList(), ranked).map { Triple(matching(text), it, matches) } } +
                nested.map { (where, matches) -> Triple(where, emptyList(), matches) }
        for ((where, sort, matches) in queries) {
            val expected = (1..VISIBLE).filter(matches)
            val next = searchAt().run(user, project, where, sort).next
            for (scope in listOf(project, null)) {
                val visible = if (scope == null) listOf(project) else null
                val list =
                    QuerySql(Actor.human(user), scope, visible, { emptyList() }) { _, sql -> read(sql).map { it["work_item_id"] as UUID } }
                val subquery = QuerySql(Actor.human(user), scope, visible, { emptyList() }) { _, _ -> null }
                for (after in listOf(null, next.takeIf { scope != null }).distinct()) {
                    val query = QueryRules.check(WorkItemQuery(where, sort, QueryLimits.PAGE, after), infos)
                    val page = read(list.page(query))
                    assertThat(page).describedAs("$where $sort $scope $after").isEqualTo(read(subquery.page(query)))
                    if (sort.isEmpty()) {
                        val from = if (after == null) 0 else QueryLimits.PAGE
                        assertThat(page.map { (it["number"] as Number).toInt() }).isEqualTo(expected.drop(from).take(QueryLimits.PAGE + 1))
                    }
                    listOf(list, subquery).forEach {
                        assertThat(read(it.count(query)).single().values.single()).describedAs("$where").isEqualTo(expected.size.toLong())
                    }
                }
            }
        }
    }

    private val infos = QueryField.Fixed.entries.map { QueryFieldInfo.fixed(it) }

    private fun read(sql: SqlFragment): List<Map<String, Any?>> = JdbcTemplate(dataSource).queryUnprepared(sql, ColumnMapRowMapper())
}
