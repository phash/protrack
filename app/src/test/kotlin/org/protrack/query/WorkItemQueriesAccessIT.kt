package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.common.UuidV7
import org.protrack.project.PermissionAction
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.TestData
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/**
 * Datenlage der Abfragetests (Plan, Aufgabe 10, Schritt 6): Projekt PT mit 30 Arbeitspaketen auf drei Stufen, Projekt QQ
 * mit 5 offenen Arbeitspaketen, Rollen r0, r1, r2, editOnly (PT) und q0 (QQ) und die Benutzer der Angriffstests.
 */
class AccessScenario(
    data: TestData,
) {
    val pt: UUID
    val qq: UUID
    val ptItems: Map<Long, UUID>
    val low: UUID
    val mid: UUID
    val high: UUID
    val twoRoles: UUID
    val sameRoleTwice: UUID
    val editOnly: UUID
    val foreign: UUID
    val nobody: UUID
    val unknown: UUID = UuidV7.generate()

    init {
        // Globale Rollen; die Freigabe (Rang) kommt aus dem Sichtbarkeitsschema des jeweiligen Projekts (S1-1b).
        val r0 = data.role("r0")
        val r1 = data.role("r1")
        val r2 = data.role("r2")
        val editRole = data.role("editOnly")
        val q0 = data.role("q0")
        val view = setOf(PermissionAction.VIEW)
        val ptProject =
            data.project(
                "PT",
                data.permissionScheme("PT", mapOf(r0 to view, r1 to view, r2 to view, editRole to setOf(PermissionAction.EDIT))),
                data.securityScheme("PT", listOf("public", "internal", "secret"), mapOf(r0 to 0, r1 to 1, r2 to 2, editRole to 2)).id,
            )
        val qqProject =
            data.project(
                "QQ",
                data.permissionScheme("QQ", mapOf(q0 to view)),
                data.securityScheme("QQ", listOf("public"), mapOf(q0 to 0)).id,
            )
        pt = ptProject.id
        qq = qqProject.id
        val projectOf = mapOf(r0 to pt, r1 to pt, r2 to pt, editRole to pt, q0 to qq)

        val type = data.type("task")
        val levels = ptProject.securityLevelIds
        val (open, version) = data.workflowStatus(statusKey = "open", category = "open")
        val (done, _) = data.workflowStatus(statusKey = "done", category = "done", isEnd = true)
        ptItems =
            (1L..30L).associateWith { n ->
                // Rest 1 -> public, Rest 2 -> internal, Rest 0 -> secret
                val level = levels[((n + 2) % 3).toInt()]
                val item = data.workItem(pt, type, level, title = "PT-$n")
                data.workflowRow(item, if (n <= 6) done else open, version)
                data.agileRow(item, "%02d".format(n))
                item
            }
        check(ptItems.keys == (1L..30L).toSet())
        val qqPublic = qqProject.securityLevelIds[0]
        repeat(5) { i -> data.workflowRow(data.workItem(qq, type, qqPublic, title = "QQ-${i + 1}"), open, version) }

        fun member(
            login: String,
            vararg roles: UUID,
        ): UUID {
            val user = data.user(login)
            roles.forEachIndexed { i, role ->
                val group = data.group("$login-$i")
                data.groupMember(group, user)
                data.member(projectOf.getValue(role), role, group)
            }
            return user
        }
        low = member("low", r0)
        mid = member("mid", r1)
        high = member("high", r2)
        twoRoles = member("twoRoles", r0, r2)
        sameRoleTwice = member("sameRoleTwice", r2, r2)
        editOnly = member("editOnly", editRole)
        foreign = member("foreign", q0)
        nobody = member("nobody")
    }
}

class WorkItemQueriesAccessIT : PostgresTestBase() {
    @Autowired lateinit var queries: WorkItemQueries

    private lateinit var pt: UUID
    private lateinit var low: UUID
    private lateinit var mid: UUID
    private lateinit var high: UUID
    private lateinit var twoRoles: UUID
    private lateinit var sameRoleTwice: UUID
    private lateinit var editOnly: UUID
    private lateinit var foreign: UUID
    private lateinit var nobody: UUID
    private lateinit var unknown: UUID

    @BeforeEach
    fun scenario() {
        val s = AccessScenario(data)
        pt = s.pt
        low = s.low
        mid = s.mid
        high = s.high
        twoRoles = s.twoRoles
        sameRoleTwice = s.sameRoleTwice
        editOnly = s.editOnly
        foreign = s.foreign
        nobody = s.nobody
        unknown = s.unknown
    }

    private val inPt get() = WorkItemFilter(projectId = pt)

    private fun numbers(
        user: UUID,
        filter: WorkItemFilter = inPt,
    ) = queries.list(Actor.human(user), filter, WorkItemSort.NUMBER_ASC, KeysetPage(200)).rows.map { it.number }

    @Test
    fun `count reveals only what the clearance allows`() {
        assertThat(queries.count(Actor.human(low), inPt)).isEqualTo(10)
        assertThat(queries.count(Actor.human(mid), inPt)).isEqualTo(20)
        assertThat(queries.count(Actor.human(high), inPt)).isEqualTo(30)
    }

    @Test
    fun `user without group, unknown user, user without view and user of another project see nothing`() {
        listOf(nobody, unknown, editOnly, foreign).forEach { user ->
            assertThat(queries.count(Actor.human(user), inPt)).isZero()
            assertThat(numbers(user)).isEmpty()
        }
    }

    @Test
    fun `list contains exactly the visible numbers`() {
        assertThat(numbers(low)).containsExactly(1, 4, 7, 10, 13, 16, 19, 22, 25, 28)
        assertThat(numbers(mid)).hasSize(20).noneMatch { it % 3 == 0L }
        assertThat(numbers(high)).isEqualTo((1L..30L).toList())
    }

    @Test
    fun `a user with two roles sees every row once and with the higher clearance`() {
        assertThat(numbers(twoRoles)).isEqualTo((1L..30L).toList())
        assertThat(queries.count(Actor.human(twoRoles), inPt)).isEqualTo(30)
        assertThat(numbers(sameRoleTwice)).isEqualTo((1L..30L).toList())
        assertThat(queries.count(Actor.human(sameRoleTwice), inPt)).isEqualTo(30)
    }

    @Test
    fun `pages of a restricted user are full and show no gap for hidden rows`() {
        val first = queries.list(Actor.human(low), inPt, WorkItemSort.NUMBER_ASC, KeysetPage(4))
        val second = queries.list(Actor.human(low), inPt, WorkItemSort.NUMBER_ASC, KeysetPage(4, first.next))
        val third = queries.list(Actor.human(low), inPt, WorkItemSort.NUMBER_ASC, KeysetPage(4, second.next))
        assertThat(first.rows.map { it.number }).containsExactly(1, 4, 7, 10)
        assertThat(second.rows.map { it.number }).containsExactly(13, 16, 19, 22)
        assertThat(third.rows.map { it.number }).containsExactly(25, 28)
        assertThat(first.next).isNotNull()
        assertThat(second.next).isNotNull()
        assertThat(third.next).isNull()
    }

    @Test
    fun `count equals the number of listed rows for every user and filter`() {
        val filters =
            listOf(
                inPt,
                WorkItemFilter(),
                WorkItemFilter(projectId = pt, statusCategory = "done"),
                WorkItemFilter(statusCategory = "open"),
            )
        listOf(low, mid, high, twoRoles, editOnly, foreign, nobody).forEach { user ->
            filters.forEach { f ->
                assertThat(queries.count(Actor.human(user), f)).`as`("$user $f").isEqualTo(numbers(user, f).size.toLong())
            }
        }
    }

    @Test
    fun `filter and access are combined before counting`() {
        // Nummern 1 bis 6 sind done; davon sieht low nur 1 und 4
        assertThat(queries.count(Actor.human(low), WorkItemFilter(projectId = pt, statusCategory = "done"))).isEqualTo(2)
        assertThat(numbers(low, WorkItemFilter(projectId = pt, statusCategory = "done"))).containsExactly(1, 4)
    }

    @Test
    fun `without project filter a user sees only projects where a role grants view`() {
        assertThat(queries.count(Actor.human(foreign), WorkItemFilter())).isEqualTo(5)
        assertThat(queries.count(Actor.human(low), WorkItemFilter())).isEqualTo(10)
    }

    @Test
    fun `a cursor pointing at a hidden row does not reveal it`() {
        val hidden = queries.list(Actor.human(high), inPt, WorkItemSort.NUMBER_ASC, KeysetPage(1)).next // Cursor hinter Nummer 1
        val afterHidden = queries.list(Actor.human(high), inPt, WorkItemSort.NUMBER_ASC, KeysetPage(1, hidden)).next // hinter Nummer 2
        val page = queries.list(Actor.human(low), inPt, WorkItemSort.NUMBER_ASC, KeysetPage(3, afterHidden))
        assertThat(page.rows.map { it.number }).containsExactly(4, 7, 10)
    }

    @Test
    fun `rank order applies the same access rule`() {
        val page = queries.list(Actor.human(low), inPt, WorkItemSort.RANK_ASC, KeysetPage(200))
        assertThat(page.rows.map { it.rank }).containsExactly("01", "04", "07", "10", "13", "16", "19", "22", "25", "28")
    }

    @Test
    fun `revoking the membership takes effect on the next call`() {
        assertThat(queries.count(Actor.human(high), inPt)).isEqualTo(30)
        jdbc.sql("DELETE FROM group_member WHERE user_id = :u").param("u", high).update()
        assertThat(queries.count(Actor.human(high), inPt)).isZero()
    }
}
