package org.protrack.query.internal

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.query.QueryException
import org.protrack.query.QueryField
import org.protrack.query.QueryFieldInfo
import org.protrack.query.QueryNode
import org.protrack.query.QueryOp
import org.protrack.query.QuerySort
import org.protrack.query.QuerySortField
import org.protrack.query.QueryValue
import org.protrack.query.WorkItemQuery
import org.protrack.query.internal.CheckedQuery.QueryRules
import java.math.BigDecimal
import java.util.Base64
import java.util.UUID

class SearchCursorTest {
    private val project = UUID.randomUUID()
    private val columns = listOf(SortColumn.PRIORITY, SortColumn.TITLE, SortColumn.NUMBER)
    private val base = WorkItemQuery(title("a"), listOf(QuerySort(QuerySortField.PRIORITY)))

    private fun title(text: String) = QueryNode.Condition(QueryField.Fixed.TITLE, QueryOp.EQ, QueryValue.Text(text))

    private fun checked(query: WorkItemQuery) = QueryRules.check(query, QueryField.Fixed.entries.map { QueryFieldInfo.fixed(it) })

    private fun decode(
        cursor: String?,
        query: WorkItemQuery = base,
        projectId: UUID? = project,
        columns: List<SortColumn> = this.columns,
    ) = SearchCursor.decode(checked(query.copy(after = cursor)), projectId, columns)

    private fun refused(
        cursor: String,
        query: WorkItemQuery = base,
        projectId: UUID? = project,
        columns: List<SortColumn> = this.columns,
    ) {
        val e = catchThrowableOfType(QueryException::class.java) { decode(cursor, query, projectId, columns) }
        assertThat(e).describedAs(cursor).isNotNull()
        assertThat(listOf(e.key, e.status, e.path)).containsExactly("query.cursorInvalid", 400, "after")
    }

    private fun cursor(vararg values: String?) = SearchCursor.encode(checked(base), project, values.toList())

    private fun raw(change: (String) -> String): String {
        val text = String(Base64.getUrlDecoder().decode(cursor("3", "ä", "7")), Charsets.UTF_8)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(change(text).toByteArray())
    }

    @Test
    fun `the values of the last row come back`() {
        assertThat(decode(null)).isNull()
        assertThat(decode(cursor("3", "x|y =\n'ä😀", "7"))).containsExactly(3L, "x|y =\n'ä😀", 7L)
        assertThat(decode(cursor(null, "", "7"))).containsExactly(null, "", 7L)
        assertThat(cursor("5", "😀".repeat(255), "9223372036854775807")).hasSizeLessThan(4000)
        val rank = listOf(SortColumn.RELEVANCE, SortColumn.PROJECT_KEY)
        assertThat(decode(cursor("0.060793", "PT"), columns = rank)).containsExactly(BigDecimal("0.060793"), "PT")
    }

    @Test
    fun `it belongs to condition, order and scope, not to page size and count`() {
        val cursor = cursor("3", "a", "7")
        assertThat(decode(cursor, base.copy(limit = 7, count = true))).isNotNull()
        refused(cursor, base.copy(where = title("b")))
        refused(cursor, base.copy(where = null))
        refused(cursor, base.copy(where = QueryNode.Not(title("a"))))
        refused(cursor, base.copy(sort = listOf(QuerySort(QuerySortField.PRIORITY, true))))
        refused(cursor, projectId = null)
        refused(cursor, projectId = UUID.randomUUID())
    }

    @Test
    fun `anything unreadable is refused`() {
        val cursor = cursor("3", "a", "7")
        listOf(
            "a",
            "!",
            "%",
            " ",
            "ä",
            "$cursor=",
            "$cursor==",
            " $cursor",
            cursor.dropLast(1),
            cursor + "A",
            "N3wxfA",
        ).forEach { refused(it) }
        assertThat(decode(raw { it })).containsExactly(3L, "ä", 7L)
        refused(raw { "$it\u0000=1" })
        refused(raw { it.substringBeforeLast('\u0000') })
        refused(raw { it.dropLast(1) + "x" })
        refused(raw { it.dropLast(1) + "99999999999999999999" })
        refused(raw { it.dropLast(2) + "-" })
        refused(raw { it.dropLast(2) })
        refused(raw { it.replaceFirst('\u0000', ' ') })
        refused(Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(-1, -2, 0)))
        val rank = listOf(SortColumn.RELEVANCE)
        listOf("1e999999999", "NaN", "0.0607930", "1", "", "99999.000000").forEach { refused(cursor(it), columns = rank) }
    }
}
