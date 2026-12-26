package org.protrack.query

import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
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
        val projectCount = 1 + r.nextInt(3)
        // Ranks of the used levels are unique over all projects, as before S1-1b (when UNIQUE (project_id, rank) required it).
        val ranks = (0..9).shuffled(java.util.Random(r.nextLong())).iterator()
        val usedRanks = List(projectCount) { List(1 + r.nextInt(3)) { ranks.next() } }
        val groups = List(1 + r.nextInt(4)) { data.group("g$it") }
        val users = List(1 + r.nextInt(4)) { data.user("u$it") }
        users.forEach { u -> groups.filter { r.nextInt(3) == 0 }.forEach { g -> data.groupMember(g, u) } }
        val actions = PermissionAction.entries

        // Each former project role becomes a global role with its own grants (one permission scheme per project) and a
        // clearance on its rank; rank 0 needs no clearance row. All projects share one security scheme with the levels of rank
        // 0 to 9, because a level row may only move between projects of the same scheme (foreign keys of V0023). Each project
        // keeps only the level rows of its used ranks; these are unique over all projects, so a moved row never collides
        // with UNIQUE (project_id, scheme_level_id).
        class RoleSpec(
            val clearance: Int,
            val actions: Set<PermissionAction>,
            val groups: List<UUID>,
        )
        val roleSpecs =
            List(projectCount) {
                List(r.nextInt(4)) {
                    RoleSpec(r.nextInt(10), actions.filter { r.nextInt(3) == 0 }.toSet(), groups.filter { r.nextInt(3) == 0 })
                }
            }
        val roles = roleSpecs.mapIndexed { pi, specs -> specs.mapIndexed { i, spec -> data.role("r${pi}_$i") to spec } }
        val securityScheme =
            data.securityScheme(
                "shared",
                List(10) { "l$it" },
                roles.flatten().filter { (_, spec) -> spec.clearance > 0 }.associate { (role, spec) -> role to spec.clearance },
            )
        val projects =
            List(projectCount) { pi ->
                val permissionScheme = data.permissionScheme("P$pi", roles[pi].associate { (role, spec) -> role to spec.actions })
                val project = data.project("P$pi", permissionScheme, securityScheme.id)
                roles[pi].forEach { (role, spec) -> spec.groups.forEach { g -> data.member(project.id, role, g) } }
                project
            }
        val levels = projects.withIndex().associate { (pi, p) -> p.id to usedRanks[pi].map { p.securityLevelIds[it] } }
        projects.forEach { p ->
            jdbc
                .sql("DELETE FROM security_level WHERE project_id = :p AND id <> ALL (CAST(:keep AS uuid[]))")
                .param("p", p.id)
                .param("keep", levels.getValue(p.id).joinToString(",", "{", "}"))
                .update()
        }
        val items =
            projects.flatMap { p ->
                val own = levels.getValue(p.id)
                List(r.nextInt(7)) { data.workItem(p.id, type, own[r.nextInt(own.size)]) }
            }
        var moved = 0
        if (projects.size > 1) {
            levels.values.flatten().filter { r.nextInt(4) == 0 }.forEach { level ->
                // Only a move into another project counts; each counted move violates the invariant of V0006.
                val target = projects[r.nextInt(projects.size)].id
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
                        val new = AccessPredicate.workItem("w", Actor.human(user), action)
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
