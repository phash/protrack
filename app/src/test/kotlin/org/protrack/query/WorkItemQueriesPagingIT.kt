package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.common.Actor
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

class WorkItemQueriesPagingIT : PostgresTestBase() {
    @Autowired lateinit var queries: WorkItemQueries

    private lateinit var scenario: AccessScenario
    private lateinit var high: UUID

    @BeforeEach
    fun scenario() {
        scenario = AccessScenario(data)
        high = scenario.high
    }

    private val inPt get() = WorkItemFilter(projectId = scenario.pt)

    private fun page(
        page: KeysetPage,
        sort: WorkItemSort = WorkItemSort.NUMBER_ASC,
    ) = queries.list(Actor.human(high), inPt, sort, page)

    @Test
    fun `walking all pages of size 7 yields every row once in order`() {
        val seen = mutableListOf<Long>()
        var cursor: String? = null
        do {
            val result = page(KeysetPage(7, cursor))
            seen += result.rows.map { it.number }
            cursor = result.next
        } while (cursor != null)
        assertThat(seen).isEqualTo((1L..30L).toList())
    }

    @Test
    fun `a page that ends exactly at the last row has no next cursor`() {
        val result = page(KeysetPage(30))
        assertThat(result.rows).hasSize(30)
        assertThat(result.next).isNull()
    }

    @Test
    fun `row carries id project number title status key and rank`() {
        val row = page(KeysetPage(1)).rows.single()
        assertThat(row).isEqualTo(WorkItemRow(scenario.ptItems.getValue(1), scenario.pt, 1, "PT-1", "done", "01"))
    }

    @Test
    fun `number order lists items without rank and rank order omits them`() {
        jdbc.sql("DELETE FROM work_item_agile WHERE rank = '30'").update()
        val byNumber = page(KeysetPage(200)).rows
        assertThat(byNumber).hasSize(30)
        assertThat(byNumber.last().rank).isNull()
        assertThat(page(KeysetPage(200), WorkItemSort.RANK_ASC).rows).hasSize(29)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "not-base64!", "Tnw5OTk", "eA"])
    fun `an unreadable cursor is rejected`(cursor: String) {
        assertThatThrownBy { page(KeysetPage(5, cursor)) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `a cursor of the other sort order is rejected`() {
        val rankCursor = page(KeysetPage(5), WorkItemSort.RANK_ASC).next
        assertThat(rankCursor).isNotNull()
        assertThatThrownBy { page(KeysetPage(5, rankCursor)) }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
