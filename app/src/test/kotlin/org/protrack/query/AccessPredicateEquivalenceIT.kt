package org.protrack.query

import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.project.PermissionAction
import org.protrack.testsupport.PostgresTestBase
import java.util.SplittableRandom
import java.util.UUID

/**
 * Oracle for the new wording of the access predicate (G3 plan, task 45): for random projects, levels, roles with clearance,
 * groups, memberships and work items, the old wording of the plan (as text below) and the current [AccessPredicate] show the
 * same items for every user and every action. The generator also violates the invariant of V0006 (a level moved to another
 * project by a direct UPDATE security_level SET project_id) and produces rows without level (security_level_id NULL in a
 * derived table, because work_item.security_level_id is NOT NULL).
 */
class AccessPredicateEquivalenceIT : PostgresTestBase() {
    private val oldWording =
        """
        EXISTS (
          SELECT 1
          FROM v_identity_group_member_v1 gm
          JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
          JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
          WHERE gm.user_id = :userId
            AND rg.project_id = w.project_id
            AND rg.action = :action
            AND sl.rank <= rg.clearance_rank
        )
        """.trimIndent()

    private class World(
        val users: List<UUID>,
        val withoutLevel: List<UUID>,
        val items: Int,
        val movedLevels: Int,
    )

    private fun world(seed: Long): World {
        cleanDatabase()
        val r = SplittableRandom(seed)
        val type = data.type("task")
        val projects = List(1 + r.nextInt(3)) { data.project("P$it") }
        // Ranks are unique over all projects, so that a level can move to any project without breaking UNIQUE (project_id, rank).
        val ranks = (0..9).shuffled(java.util.Random(r.nextLong())).iterator()
        val levels = projects.associateWith { p -> List(1 + r.nextInt(3)) { i -> data.securityLevel(p, "l$p$i", ranks.next()) } }
        val groups = List(1 + r.nextInt(4)) { data.group("g$it") }
        val users = List(1 + r.nextInt(4)) { data.user("u$it") }
        users.forEach { u -> groups.filter { r.nextInt(3) == 0 }.forEach { g -> data.groupMember(g, u) } }
        val actions = PermissionAction.entries.map { it.key }
        projects.forEach { p ->
            repeat(r.nextInt(4)) { i ->
                val role = data.role(p, "r$i", clearanceRank = r.nextInt(10), actions = actions.filter { r.nextInt(3) == 0 }.toSet())
                groups.filter { r.nextInt(3) == 0 }.forEach { g -> data.roleMember(role, g) }
            }
        }
        val items =
            projects.flatMap { p ->
                val own = levels.getValue(p)
                List(r.nextInt(7)) { data.workItem(p, type, own[r.nextInt(own.size)]) }
            }
        var moved = 0
        if (projects.size > 1) {
            levels.values.flatten().filter { r.nextInt(4) == 0 }.forEach { level ->
                // Only a move into another project counts; each counted move violates the invariant of V0006.
                val target = projects[r.nextInt(projects.size)]
                moved +=
                    jdbc
                        .sql("UPDATE security_level SET project_id = :p WHERE id = :id AND project_id <> :p")
                        .param("p", target)
                        .param("id", level)
                        .update()
            }
        }
        return World(users + UUID.randomUUID(), items.filter { r.nextInt(5) == 0 }, items.size, moved)
    }

    /** Ids of the rows that [wording] shows to [user] for [action]; rows in [withoutLevel] have security_level_id NULL. */
    private fun visible(
        wording: String,
        user: UUID,
        action: PermissionAction,
        withoutLevel: List<UUID>,
    ): Set<UUID> =
        jdbc
            .sql(
                """
                SELECT w.id
                  FROM (SELECT wi.id, wi.project_id,
                               CASE WHEN wi.id = ANY (CAST(:withoutLevel AS uuid[])) THEN NULL ELSE wi.security_level_id END
                                 AS security_level_id
                          FROM v_workitem_item_v1 wi) w
                 WHERE $wording
                """.trimIndent(),
            ).param("userId", user)
            .param("action", action.key)
            .param("withoutLevel", withoutLevel.joinToString(",", "{", "}"))
            .query(UUID::class.java)
            .list()
            .filterNotNull()
            .toSet()

    @Test
    fun `old and new wording show the same items for every user and action`() {
        var shown = 0L
        var moved = 0
        runBlocking<Unit> {
            checkAll(PropTestConfig(seed = 20261211, iterations = 500), Arb.long()) { seed ->
                val world = world(seed)
                moved += world.movedLevels
                world.users.forEach { user ->
                    PermissionAction.entries.forEach { action ->
                        val new = AccessPredicate.workItem("w", user, action)
                        check(new.params == mapOf("userId" to user, "action" to action.key)) { "unexpected parameters ${new.params}" }
                        val expected = visible(oldWording, user, action, world.withoutLevel)
                        assertThat(visible(new.sql, user, action, world.withoutLevel))
                            .describedAs("seed $seed, user $user, action ${action.key}")
                            .isEqualTo(expected)
                        shown += expected.size
                    }
                }
            }
        }
        // The generator must reach visible rows and invariant violations, otherwise the comparison proves nothing.
        assertThat(shown).isGreaterThan(500)
        assertThat(moved).isGreaterThan(50)
    }
}
