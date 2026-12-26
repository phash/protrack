package org.protrack.query

import com.zaxxer.hikari.HikariDataSource
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.protrack.common.Actor
import org.protrack.project.ProjectAccess
import org.protrack.project.Projects
import org.protrack.query.internal.JdbcWorkItemSearch
import org.protrack.query.internal.SearchLimits
import org.protrack.query.internal.SearchSlots
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workitem.Fields
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** Baut [WorkItemSearch] mit fester Uhr und eigenen Grenzen und führt Abfragen aus. */
abstract class SearchTestBase : PostgresTestBase() {
    @Autowired protected lateinit var fields: Fields

    @Autowired protected lateinit var access: ProjectAccess

    @Autowired protected lateinit var projects: Projects

    @Autowired protected lateinit var transactions: PlatformTransactionManager

    protected fun searchAt(
        now: Instant = WORLD_NOW,
        limits: SearchLimits = SearchLimits((dataSource as HikariDataSource).maximumPoolSize / 2),
        fields: Fields = this.fields,
        access: ProjectAccess = this.access,
        projects: Projects = this.projects,
    ): WorkItemSearch =
        JdbcWorkItemSearch(
            JdbcTemplate(dataSource),
            access,
            projects,
            fields,
            Clock.fixed(now, ZoneOffset.UTC),
            limits,
            SearchSlots(limits),
            transactions,
        )

    protected fun WorkItemSearch.run(
        user: UUID,
        project: UUID?,
        where: QueryNode?,
        sort: List<QuerySort> = emptyList(),
        limit: Int = QueryLimits.PAGE,
        after: String? = null,
    ): SearchPage = search(Actor.human(user), project, WorkItemQuery(where, sort, limit, after, count = true))

    /** Alle Seiten zu [limit] Zeilen hintereinander; jede außer der letzten ist voll, und jede nennt dieselbe Zahl. */
    protected fun WorkItemSearch.pages(
        user: UUID,
        project: UUID?,
        where: QueryNode?,
        sort: List<QuerySort> = emptyList(),
        limit: Int,
    ): List<SearchRow> {
        val rows = mutableListOf<SearchRow>()
        var page = run(user, project, where, sort, limit)
        val count = page.count
        while (true) {
            assertThat(page.count).isEqualTo(count)
            rows += page.rows
            val next = page.next ?: break
            assertThat(page.rows).hasSize(limit)
            page = run(user, project, where, sort, limit, next)
            assertThat(page.rows).isNotEmpty()
        }
        assertThat(count).isEqualTo(SearchCount(rows.size, false))
        return rows
    }

    protected fun failure(block: () -> Unit): QueryException =
        catchThrowableOfType(QueryException::class.java, block).also {
            assertThat(it).isNotNull()
        }

    protected fun condition(
        field: QueryField,
        op: QueryOp,
        value: QueryValue = QueryValue.None,
    ) = QueryNode.Condition(field, op, value)

    protected fun text(value: Any) = QueryValue.Text("$value")

    protected fun number(value: String) = QueryValue.Number(BigDecimal(value))

    protected fun many(vararg values: Any) = QueryValue.Many(values.map(::text))

    protected fun matching(value: String) = condition(QueryField.Fixed.TEXT, QueryOp.MATCHES, text(value))
}
