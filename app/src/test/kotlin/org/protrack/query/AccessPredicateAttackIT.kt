package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.project.PermissionAction
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/** Attack tests for the access predicate after the new wording (G3 plan, task 45, step 3); data from [AccessScenario]. */
class AccessPredicateAttackIT : PostgresTestBase() {
    @Autowired lateinit var queries: WorkItemQueries

    private lateinit var s: AccessScenario

    @BeforeEach
    fun scenario() {
        s = AccessScenario(data)
    }

    private fun levelRank(item: UUID): Int =
        jdbc
            .sql("SELECT sl.rank FROM work_item w JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id WHERE w.id = :id")
            .param("id", item)
            .query(Int::class.java)
            .single()

    /** All rows of [user] over keyset pages of [size], following the cursor to the end. */
    private fun allPages(
        user: UUID,
        filter: WorkItemFilter,
        sort: WorkItemSort,
        size: Int,
    ): List<WorkItemRow> {
        val rows = mutableListOf<WorkItemRow>()
        var page = queries.list(Actor.human(user), filter, sort, KeysetPage(size))
        rows.addAll(page.rows)
        while (page.next != null) {
            assertThat(page.rows).hasSize(size)
            page = queries.list(Actor.human(user), filter, sort, KeysetPage(size, page.next))
            rows.addAll(page.rows)
        }
        return rows
    }

    /** Rows of work_item that the predicate shows to [user] for [action], counted directly over the view. */
    private fun countFor(
        user: UUID,
        action: PermissionAction,
        project: UUID,
    ): Long {
        val acc = AccessPredicate.workItem("w", Actor.human(user), action)
        return jdbc
            .sql("SELECT count(*) FROM v_workitem_item_v1 w WHERE w.project_id = :p AND ${acc.sql}")
            .params(acc.params)
            .param("p", project)
            .query(Long::class.java)
            .single()
    }

    @Test
    fun `a level above the clearance stays hidden in list, count and keyset pages`() {
        val inPt = WorkItemFilter(projectId = s.pt)
        listOf(s.low to 0, s.mid to 1).forEach { (user, clearance) ->
            WorkItemSort.entries.forEach { sort ->
                listOf(1, 3, 4, 7).forEach { size ->
                    val rows = allPages(user, inPt, sort, size)
                    assertThat(rows).describedAs("$sort, page size $size").allMatch { levelRank(it.id) <= clearance }
                    assertThat(rows.map { it.id }).doesNotHaveDuplicates()
                    assertThat(rows.size.toLong()).isEqualTo(queries.count(Actor.human(user), inPt))
                }
            }
            listOf("open", "done").forEach { category ->
                val filter = WorkItemFilter(projectId = s.pt, statusCategory = category)
                val rows = allPages(user, filter, WorkItemSort.NUMBER_ASC, 2)
                assertThat(rows).allMatch { levelRank(it.id) <= clearance }
                assertThat(queries.count(Actor.human(user), filter)).isEqualTo(rows.size.toLong())
            }
        }
        assertThat(queries.count(Actor.human(s.low), inPt)).isEqualTo(10)
        assertThat(queries.count(Actor.human(s.mid), inPt)).isEqualTo(20)
    }

    @Test
    fun `an item of another project stays hidden`() {
        assertThat(queries.count(Actor.human(s.foreign), WorkItemFilter(projectId = s.pt))).isZero()
        assertThat(allPages(s.foreign, WorkItemFilter(), WorkItemSort.NUMBER_ASC, 2)).hasSize(5).allMatch { it.projectId == s.qq }
        assertThat(allPages(s.high, WorkItemFilter(), WorkItemSort.NUMBER_ASC, 7)).hasSize(30).allMatch { it.projectId == s.pt }
        assertThat(queries.count(Actor.human(s.high), WorkItemFilter(projectId = s.qq))).isZero()
        // A role with the highest clearance in PT grants nothing in QQ, even for a level of QQ with rank 0.
        assertThat(countFor(s.high, PermissionAction.VIEW, s.qq)).isZero()
    }

    @Test
    fun `a role without the action grants nothing`() {
        val inPt = WorkItemFilter(projectId = s.pt)
        assertThat(queries.count(Actor.human(s.editOnly), inPt)).isZero()
        assertThat(allPages(s.editOnly, inPt, WorkItemSort.NUMBER_ASC, 4)).isEmpty()
        assertThat(countFor(s.editOnly, PermissionAction.VIEW, s.pt)).isZero()
        PermissionAction.entries.filter { it != PermissionAction.VIEW && it != PermissionAction.EDIT }.forEach { action ->
            assertThat(countFor(s.editOnly, action, s.pt)).describedAs(action.key).isZero()
            assertThat(countFor(s.high, action, s.pt)).describedAs(action.key).isZero()
        }
        // Gegenprobe: the action the role has does grant (clearance 2, all 30 items).
        assertThat(countFor(s.editOnly, PermissionAction.EDIT, s.pt)).isEqualTo(30)
    }

    @Test
    fun `revoking a membership takes effect on the next call`() {
        val inPt = WorkItemFilter(projectId = s.pt)
        assertThat(queries.count(Actor.human(s.high), inPt)).isEqualTo(30)
        assertThat(queries.count(Actor.human(s.twoRoles), inPt)).isEqualTo(30)

        jdbc.sql("DELETE FROM group_member WHERE user_id = :u").param("u", s.high).update()
        assertThat(queries.count(Actor.human(s.high), inPt)).isZero()
        assertThat(queries.list(Actor.human(s.high), inPt, WorkItemSort.NUMBER_ASC, KeysetPage(200)).rows).isEmpty()

        // twoRoles keeps r0 after losing the group of r2: back to the 10 public items on the next call.
        jdbc
            .sql(
                """DELETE FROM project_member WHERE group_id IN (SELECT group_id FROM group_member WHERE user_id = :u)
                   AND role_id IN (SELECT id FROM role WHERE key = 'r2')""",
            ).param("u", s.twoRoles)
            .update()
        assertThat(queries.count(Actor.human(s.twoRoles), inPt)).isEqualTo(10)
        assertThat(queries.list(Actor.human(s.twoRoles), inPt, WorkItemSort.NUMBER_ASC, KeysetPage(200)).rows).hasSize(10)
    }
}
