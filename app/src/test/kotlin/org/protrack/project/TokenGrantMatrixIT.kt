package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.project.PermissionAction.CREATE
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.query.AccessPredicate
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.TestData
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

/** Ein Token darf genau `Mensch ∩ Zuschnitt ∩ Grenze ∩ nicht gesperrt` (Spec S1-7 4.2), in jeder Rechteabfrage gleich. */
class TokenGrantMatrixIT : PostgresTestBase() {
    @Autowired lateinit var access: ProjectAccess

    @Autowired lateinit var transactions: PlatformTransactionManager

    private val selectable = PermissionAction.entries.filterNot { it.agentBlocked }.toSet()

    private data class Limit(
        val mode: AgentLimitMode?,
        val actions: Set<PermissionAction>? = null,
    ) {
        fun allows(action: PermissionAction) =
            when (mode) {
                null, AgentLimitMode.OFF -> false
                AgentLimitMode.READ -> action == VIEW
                AgentLimitMode.READ_WRITE -> action == VIEW || actions == null || action in actions
            }
    }

    private data class Token(
        val id: UUID,
        val label: String,
        val scope: Set<UUID>?,
        val actions: Set<PermissionAction>,
        val isBlocked: Boolean = false,
        val isDead: Boolean = false,
    ) {
        fun allows(
            action: PermissionAction,
            project: UUID,
        ) = !isDead && action in actions && (scope == null || project in scope)
    }

    private lateinit var pt: TestData.ProjectIds
    private lateinit var qq: TestData.ProjectIds

    /** Drei Menschen: alle Aktionen bis Rang 1, nur ansehen auf Rang 0, ohne Mitgliedschaft. Je Projekt und Stufe ein Ticket. */
    private fun people(): Map<UUID, Pair<Set<PermissionAction>, Int>> {
        val lead = data.role("lead")
        val guest = data.role("guest")
        val permissions = data.permissionScheme("std", mapOf(lead to PermissionAction.entries.toSet(), guest to setOf(VIEW)))
        val levels = data.securityScheme("std", listOf("public", "internal", "secret"), mapOf(lead to 1)).id
        pt = data.project("PT", permissions, levels)
        qq = data.project("QQ", permissions, levels)
        val type = data.type("task")
        (pt.securityLevelIds.map { pt.id to it } + qq.securityLevelIds.map { qq.id to it }).forEach { (p, l) -> data.workItem(p, type, l) }
        data.agentLimit(qq.id)
        val users =
            mapOf(lead to "anna", guest to "bert").map { (role, login) ->
                val group = data.group("$login-g")
                data.member(pt.id, role, group)
                data.member(qq.id, role, group)
                data.user(login).also { data.groupMember(group, it) }
            }
        return mapOf(
            users[0] to (PermissionAction.entries.toSet() to 1),
            users[1] to (setOf(VIEW) to 0),
            data.user("cora") to (emptySet<PermissionAction>() to -1),
        )
    }

    private fun tokensOf(user: UUID): List<Token> {
        val scopes = mapOf("PT" to setOf(pt.id), "QQ" to setOf(qq.id), "all" to null, "none" to emptySet())
        val actions = mapOf("view" to setOf(VIEW), "edit" to setOf(VIEW, EDIT), "every" to selectable)
        val living =
            scopes.flatMap { (scopeName, scope) ->
                actions.flatMap { (actionName, wanted) ->
                    listOf(false, true).map { blocked ->
                        val id = data.token(user, scope, wanted)
                        if (blocked) run("INSERT INTO project_token_block (project_id, token_id) VALUES ('${pt.id}', '$id')")
                        Token(id, "$scopeName/$actionName/${if (blocked) "blocked" else "free"}", scope, wanted, isBlocked = blocked)
                    }
                }
            }
        val dead =
            mapOf(
                "revoked" to "revoked_at = now()",
                "expired" to "created_at = now() - interval '2 hours', expires_at = now()",
            ).map { (name, change) ->
                val id = data.token(user, null, selectable)
                run("UPDATE access_token SET $change WHERE id = '$id'")
                Token(id, name, null, selectable, isDead = true)
            }
        return living + dead
    }

    private fun run(sql: String) = jdbc.sql(sql).update()

    /** Stufen der Tickets in PT, die die Bedingung in SQL zeigt. */
    private fun shown(
        actor: Actor,
        action: PermissionAction,
    ): Set<UUID> {
        val condition = AccessPredicate.workItem("w", actor, action)
        return jdbc
            .sql("SELECT w.security_level_id FROM v_workitem_item_v1 w WHERE w.project_id = :p AND ${condition.sql}")
            .params(condition.params)
            .param("p", pt.id)
            .query(UUID::class.java)
            .set()
            .filterNotNull()
            .toSet()
    }

    @Test
    fun `every combination of right, scope, limit and block gives exactly the intersection`() {
        val people = people()
        val tokens = people.keys.associateWith(::tokensOf)
        val limits =
            listOf(
                Limit(null),
                Limit(AgentLimitMode.OFF),
                Limit(AgentLimitMode.READ),
                Limit(AgentLimitMode.READ_WRITE),
                Limit(AgentLimitMode.READ_WRITE, setOf(EDIT)),
                Limit(AgentLimitMode.READ_WRITE, setOf(VIEW, CREATE)),
            )
        var allowed = 0
        for (limit in limits) {
            run("DELETE FROM project_agent_limit WHERE project_id = '${pt.id}'")
            limit.mode?.let { data.agentLimit(pt.id, it, limit.actions) }
            for ((user, rights) in people) {
                val (granted, clearance) = rights
                for (token in tokens.getValue(user)) {
                    val actor = Actor.agent(user, token.id)

                    fun may(action: PermissionAction) =
                        action in granted && token.allows(action, pt.id) && !token.isBlocked && limit.allows(action)
                    for (action in PermissionAction.entries) {
                        val where = "$limit, clearance $clearance, ${token.label}, ${action.key}"
                        val levels = if (may(action)) pt.securityLevelIds.take(clearance + 1).toSet() else emptySet()
                        assertThat(access.can(actor, pt.id, action)).describedAs("can: $where").isEqualTo(may(action))
                        assertThat(access.clearedLevels(actor, pt.id, action)).describedAs("levels: $where").isEqualTo(levels)
                        assertThat(shown(actor, action)).describedAs("predicate: $where").isEqualTo(levels)
                        if (action.agentBlocked) assertThat(may(action)).isFalse()
                        if (may(action)) allowed++
                    }
                    val visible = listOfNotNull("PT".takeIf { may(VIEW) }, "QQ".takeIf { VIEW in granted && token.allows(VIEW, qq.id) })
                    assertThat(access.visibleProjects(actor).map { it.key })
                        .describedAs("projects: $limit, clearance $clearance, ${token.label}")
                        .isEqualTo(visible)
                }
            }
        }
        assertThat(allowed).isGreaterThan(50)
    }

    /** Ein Token zählt nur mit dem Menschen, dem er gehört, auch wenn jemand beide falsch zusammensetzt. */
    @Test
    fun `a token gives nothing together with another person`() {
        val (anna, bert) = people().keys.toList()
        data.agentLimit(pt.id)
        val mixed = Actor.agent(anna, data.token(bert))

        assertThat(access.visibleProjects(mixed)).isEmpty()
        for (action in PermissionAction.entries) {
            assertThat(access.can(mixed, pt.id, action)).isFalse()
            assertThat(access.clearedLevels(mixed, pt.id, action)).isEmpty()
            assertThat(shown(mixed, action)).isEmpty()
        }
    }

    /** Die View prüft die harte Sperre selbst: Hier fehlt der CHECK, der solche Zeilen sonst abweist. */
    @Test
    fun `a blocked action stays closed even if a token names it`() {
        val anna = people().keys.first()
        data.agentLimit(pt.id)
        val actor = Actor.agent(anna, data.token(anna))
        TransactionTemplate(transactions).execute { status ->
            run("ALTER TABLE access_token_action DROP CONSTRAINT access_token_action_check")
            for (action in PermissionAction.entries.filter { it.agentBlocked }) {
                run("INSERT INTO access_token_action (token_id, action) VALUES ('${actor.tokenId}', '${action.key}')")
                assertThat(access.can(Actor.human(anna), pt.id, action)).isTrue()
                assertThat(access.can(actor, pt.id, action)).describedAs(action.key).isFalse()
                assertThat(access.clearedLevels(actor, pt.id, action)).describedAs(action.key).isEmpty()
                assertThat(shown(actor, action)).describedAs(action.key).isEmpty()
            }
            assertThat(access.can(actor, pt.id, EDIT)).isTrue()
            status.setRollbackOnly()
        }
    }

    /** Verlust und Rückkehr einer Mitgliedschaft wirken sofort (Spec S1-7 4.1). */
    @Test
    fun `the membership of the person counts at once, in both directions`() {
        val anna = people().keys.first()
        data.agentLimit(pt.id)
        val actor = Actor.agent(anna, data.token(anna))
        assertThat(access.can(actor, pt.id, EDIT)).isTrue()
        val group = jdbc.sql("SELECT group_id FROM group_member WHERE user_id = '$anna'").query(UUID::class.java).single()
        run("DELETE FROM group_member WHERE user_id = '$anna'")
        assertThat(access.can(actor, pt.id, EDIT)).isFalse()
        assertThat(access.visibleProjects(actor)).isEmpty()
        data.groupMember(group, anna)
        assertThat(access.can(actor, pt.id, EDIT)).isTrue()
    }
}
