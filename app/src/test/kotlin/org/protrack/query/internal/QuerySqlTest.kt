package org.protrack.query.internal

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.SqlFragment
import org.protrack.query.AccessPredicate
import org.protrack.query.QueryDataType
import org.protrack.query.QueryField
import org.protrack.query.QueryField.Fixed
import org.protrack.query.QueryFieldInfo
import org.protrack.query.QueryNode
import org.protrack.query.QueryOp
import org.protrack.query.QueryOption
import org.protrack.query.QueryPerson
import org.protrack.query.QuerySort
import org.protrack.query.QuerySortField
import org.protrack.query.QueryValue
import org.protrack.query.WorkItemQuery
import org.protrack.query.internal.CheckedQuery.QueryRules
import org.protrack.workitem.FieldType
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Form des SQL, ohne Datenbank: Nichts aus der Anfrage steht im Text, und die Rechte stehen außen um den Baum. */
class QuerySqlTest {
    private val caller = UUID.randomUUID()
    private val today = LocalDate.of(2026, 12, 26)
    private val visible = List(2) { UUID.randomUUID() }

    /** Werte einer Anfrage; zwei Sätze unterscheiden sich in jedem Wert, auch in der ID des Felds. */
    private inner class Values(
        n: Int,
    ) {
        private val ids = List(8) { UUID(n.toLong(), 0x7000L + it) }
        private val word = "wort${n}x'\"; DROP TABLE work_item; --"
        private val options = ids.take(2).map { QueryOption(it, "Wert") }
        val infos: List<QueryFieldInfo> =
            Fixed.entries.map { QueryFieldInfo.fixed(it) } +
                FieldType.entries.map { QueryFieldInfo.custom(UUID(n.toLong(), it.ordinal.toLong()), it, true, options) }
        private val single: Map<QueryDataType, QueryValue> =
            mapOf(
                QueryDataType.ID to id(0),
                QueryDataType.TICKET to id(0),
                QueryDataType.STATUS_CATEGORY to QueryValue.Text(if (n == 1) "open" else "done"),
                QueryDataType.INTEGER to QueryValue.Number(BigDecimal(770 + n)),
                QueryDataType.SEARCH to QueryValue.Text(word),
                QueryDataType.CHANGES to
                    QueryValue.Change(
                        ActorKind.entries[n],
                        QueryPerson.Id(ids[2]),
                        ids[3],
                        Instant.ofEpochSecond(1_000L + n),
                        Instant.ofEpochSecond(2_000L + n),
                    ),
                QueryDataType.TEXT to QueryValue.Text(word),
                QueryDataType.NUMBER to QueryValue.Number(BigDecimal("880.$n")),
                QueryDataType.DATE to QueryValue.Text("199$n-01-01"),
                QueryDataType.BOOLEAN to QueryValue.Flag(n == 1),
                QueryDataType.SELECT to id(0),
                QueryDataType.MULTI_SELECT to id(0),
                QueryDataType.USER to id(0),
            )

        private fun id(i: Int) = QueryValue.Text("${ids[i]}")

        val conditions: List<QueryNode> =
            infos.flatMap { info ->
                info.ops.map { op ->
                    val value =
                        when {
                            op == QueryOp.EMPTY || op == QueryOp.NOT_EMPTY -> QueryValue.None
                            op.takesList -> QueryValue.Many(listOf(single.getValue(info.dataType)))
                            else -> single.getValue(info.dataType)
                        }
                    QueryNode.Condition(info.field, op, value)
                }
            }

        fun check(
            where: QueryNode?,
            sort: List<QuerySort> = emptyList(),
        ) = QueryRules.check(WorkItemQuery(where, sort), infos)
    }

    private fun sql(
        projectId: UUID? = UUID.randomUUID(),
        fewHits: (String, SqlFragment) -> List<UUID>? = { _, _ -> null },
    ) = QuerySql(
        Actor.human(caller),
        projectId,
        if (projectId == null) visible else null,
        { listOf(LocalToday(today, if (projectId == null) listOf(UUID.randomUUID()) else null)) },
        fewHits,
    )

    @Test
    fun `across projects the visible ones stand once as a parameter, and the access condition stays outside`() {
        val values = Values(1)
        val open = QueryNode.Condition(Fixed.STATUS_CATEGORY, QueryOp.EQ, QueryValue.Text("open"))
        val access = AccessPredicate.workItem("w", Actor.human(caller))
        for (where in listOf(null, open, QueryNode.Not(QueryNode.Or(listOf(open, open))))) {
            val query = values.check(where)
            val across = sql(null)
            for (statement in listOf(across.condition(query), across.page(query), across.count(query))) {
                val names = Regex("w\\.project_id = ANY\\(:(p\\d+)\\)").findAll(statement.sql).map { it.groupValues[1] }.toList()
                assertThat(names).hasSize(1)
                assertThat(
                    statement.params.values.filterIsInstance<SqlArray>(),
                ).containsExactly(statement.params[names.single()] as SqlArray)
                assertThat(statement.sql).contains(access.sql)
            }
            assertThat(across.condition(query).sql).startsWith("w.project_id = ANY(").endsWith("\n   AND " + access.sql)
            assertThat(sql().page(query).sql).doesNotContain("ANY(")
        }
    }

    @Test
    fun `relevance reads every source of the full text once, within the projects of the query`() {
        val values = Values(1)
        val text = QueryNode.Condition(Fixed.TEXT, QueryOp.MATCHES, QueryValue.Text("PT-12"))
        val open = QueryNode.Condition(Fixed.STATUS_CATEGORY, QueryOp.EQ, QueryValue.Text("open"))
        val access = AccessPredicate.workItem("w", Actor.human(caller)).sql
        for (where in listOf(text, QueryNode.And(listOf(open, text)))) {
            for (scope in listOf(UUID.randomUUID(), null)) {
                val ranked = values.check(where, listOf(QuerySort(QuerySortField.RELEVANCE)))
                val statements =
                    listOf(
                        sql(scope).page(ranked),
                        sql(scope).page(values.check(where)),
                        sql(scope).count(ranked),
                        sql(scope).condition(ranked),
                    )
                for (statement in statements) {
                    val sources = statement.sql.split(Regex("(?=SELECT s\\.work_item_id)")).drop(1)
                    assertThat(sources).hasSize(2)
                    val limit = if (scope == null) "s.project_id = ANY(:" else "s.project_id = :"
                    assertThat(sources).allSatisfy { assertThat(it.substringBefore("UNION ALL")).contains(limit) }
                }
                val page = statements.first().sql
                assertThat(page.substringAfter("w.id IS NOT NULL")).contains("\n   AND $access")
            }
        }
    }

    @Test
    fun `few hits stand as a parameter, and the statement that reads them is limited to the projects of the query`() {
        val values = Values(1)

        fun text(word: String) = QueryNode.Condition(Fixed.TEXT, QueryOp.MATCHES, QueryValue.Text(word))
        val query = values.check(QueryNode.And(listOf(text("eins"), QueryNode.Not(text("zwei")))))
        for (scope in listOf(UUID.randomUUID(), null)) {
            val asked = mutableMapOf<String, SqlFragment>()
            val hits = listOf(UUID.randomUUID())
            val translated = sql(scope) { path, sql -> hits.takeIf { path == "where.and[0]" }.also { asked[path] = sql } }
            for (statement in listOf(translated.page(query), translated.count(query))) {
                assertThat(statement.sql.split("work_item_id FROM v_workitem_search_v1")).hasSize(2)
                assertThat(statement.sql).containsPattern("w\\.id = ANY\\(:p\\d+\\)").contains("(w.id IN (SELECT unnest(ARRAY(")
                assertThat(statement.params.values).doesNotContain("eins").contains("zwei")
            }
            assertThat(asked.keys).containsExactlyInAnyOrder("where.and[0]", "where.and[1].not")
            for (read in asked.values) {
                val sources = read.sql.split(Regex("(?=SELECT s\\.work_item_id)")).drop(1)
                val limit = if (scope == null) "s.project_id = ANY(:" else "s.project_id = :"
                assertThat(sources).hasSize(2).allSatisfy { assertThat(it.substringBefore("UNION ALL")).contains(limit) }
                assertThat(read.sql).endsWith("LIMIT ${FEW_HITS + 1}")
            }
            assertThat(asked.getValue("where.and[0]").params.values).contains("eins").doesNotContain("zwei")
        }
    }

    @Test
    fun `a statement across projects cannot forget the visible ones`() {
        assertThatThrownBy { QuerySql(Actor.human(caller), null, null, { emptyList() }) { _, _ -> null } }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy {
            QuerySql(
                Actor.human(caller),
                UUID.randomUUID(),
                visible,
                { emptyList() },
            ) { _, _ -> null }
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `the text of the statement does not depend on any value of the request`() {
        val (one, two) = List(2) { Values(it) }
        val inside = sql()

        fun few(
            inProject: Boolean,
            hits: Int,
        ) = sql(if (inProject) UUID.randomUUID() else null) { _, _ -> List(hits) { UUID.randomUUID() } }
        assertThat(one.conditions).hasSizeGreaterThan(50)
        one.conditions.zip(two.conditions).forEach { (a, b) ->
            listOf(inside, sql(null)).forEach { target ->
                val texts: List<Pair<SqlFragment, SqlFragment>> =
                    listOf(
                        target.condition(one.check(a)) to target.condition(two.check(b)),
                        target.page(one.check(a)) to target.page(two.check(b)),
                        target.count(one.check(a)) to target.count(two.check(b)),
                        few(target === inside, 1).condition(one.check(a)) to few(target === inside, 2).condition(two.check(b)),
                    )
                texts.forEach { (x, y) ->
                    assertThat(x.sql).describedAs("$a").isEqualTo(y.sql)
                    assertThat(x.sql).doesNotContain("wort", "DROP", "0000-", "199", "77", "88")
                    val named = Regex("(?<![:\\w]):([A-Za-z]\\w*)").findAll(x.sql).map { it.groupValues[1] }.toSet()
                    assertThat(named).isEqualTo(x.params.keys)
                }
            }
        }
    }

    @Test
    fun `the access condition stands outside of the whole tree`() {
        val values = Values(1)
        val open = QueryNode.Condition(Fixed.STATUS_CATEGORY, QueryOp.EQ, QueryValue.Text("open"))
        val access = AccessPredicate.workItem("w", Actor.human(caller))
        val both = QueryNode.Or(listOf(open, open))
        listOf(null, open, both, QueryNode.Not(open), QueryNode.Not(both)).forEach { where ->
            val condition = sql().condition(values.check(where))
            assertThat(condition.sql).endsWith("\n   AND " + access.sql)
            assertThat(condition.params).containsAllEntriesOf(access.params)
            val tree =
                condition.sql
                    .removeSuffix(
                        "\n   AND " + access.sql,
                    ).substringAfter(Regex("^w\\.project_id = :p\\d+").find(condition.sql)!!.value)
            if (where == null) {
                assertThat(tree).isEmpty()
            } else {
                assertThat(tree).startsWith("\n   AND (").endsWith(")")
                assertThat(depths(tree.substringAfter("AND ")).dropLast(1)).allMatch { it > 0 }
            }
            // Seite und Zahl nennen genau diese Bedingung als ganzes WHERE; dahinter steht nur, was weiter eingrenzt.
            listOf(sql().page(values.check(where)), sql().count(values.check(where))).forEach { statement ->
                val (before, after) = statement.sql.split(condition.sql).also { assertThat(it).hasSize(2) }
                assertThat(before.trimEnd()).endsWith("WHERE")
                assertThat(after.trimStart()).matches(Regex("(?s)(AND \\(|ORDER BY |LIMIT ).*").toPattern())
            }
        }
    }

    /** Tiefe der Klammern nach jedem Zeichen. */
    private fun depths(text: String) =
        text
            .runningFold(0) { depth, c ->
                depth + (
                    if (c == '(') {
                        1
                    } else if (c == ')') {
                        -1
                    } else {
                        0
                    }
                )
            }.drop(1)

    @Test
    fun `every way into the translator takes a checked query`() {
        val entries =
            QuerySql::class.java.declaredMethods.filter {
                !it.isSynthetic &&
                    !java.lang.reflect.Modifier
                        .isPrivate(it.modifiers)
            }
        assertThat(entries).isNotEmpty()
        assertThat(entries.flatMap { it.parameterTypes.toList() })
            .contains(CheckedQuery::class.java)
            .doesNotContain(CheckedNode::class.java, CheckedNode.Condition::class.java, QueryNode::class.java)
    }

    @Test
    fun `within a project the number alone decides, across projects key and number`() {
        val values = Values(1)

        fun order(
            projectId: UUID?,
            vararg sort: QuerySort,
        ) = sql(projectId).columns(values.check(null, sort.toList())).map { it.name }
        val project = UUID.randomUUID()
        assertThat(order(project)).containsExactly("NUMBER")
        assertThat(order(null)).containsExactly("PROJECT_KEY", "NUMBER")
        assertThat(order(project, QuerySort(QuerySortField.TITLE))).containsExactly("TITLE", "NUMBER")
        assertThat(order(null, QuerySort(QuerySortField.NUMBER, true))).containsExactly("NUMBER", "PROJECT_KEY")
        assertThat(sql(project).page(values.check(null)).sql).contains("ORDER BY w.number ASC\n").doesNotContain("NULLS")
    }
}
