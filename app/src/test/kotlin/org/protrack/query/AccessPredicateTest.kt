package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.common.Actor
import org.protrack.common.SqlFragment
import org.protrack.project.PermissionAction
import java.util.UUID

class AccessPredicateTest {
    private val user = UUID.fromString("018f3a2e-0000-7000-8000-000000000001")

    private fun String.squash() = trim().replace(Regex("""\s+"""), " ")

    // Wording A from the G3 plan (decision E-G3-4): the conditions on the outer row stand in WHERE, not in JOIN … ON.
    @Test
    fun `fragment for alias w has the wording of the plan`() {
        val fragment = AccessPredicate.workItem("w", Actor.human(user))
        assertThat(fragment.sql.squash()).isEqualTo(
            """
            EXISTS ( SELECT 1 FROM v_identity_group_member_v1 gm
            JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
            JOIN v_project_security_level_v1 sl ON sl.rank <= rg.clearance_rank
            WHERE gm.user_id = :userId AND rg.action = :action
            AND rg.project_id = w.project_id AND sl.id = w.security_level_id )
            """.squash(),
        )
        assertThat(fragment.params).isEqualTo(mapOf("userId" to user, "action" to "view"))
    }

    @Test
    fun `action and alias are taken from the arguments`() {
        val fragment = AccessPredicate.workItem("wi_2", Actor.human(user), PermissionAction.EDIT)
        assertThat(fragment.sql).contains("wi_2.security_level_id", "wi_2.project_id").doesNotContain("w.security_level_id")
        assertThat(fragment.params["action"]).isEqualTo("edit")
    }

    @Test
    fun `for the system the condition matches no row and needs no parameter`() {
        for (action in PermissionAction.entries) {
            assertThat(AccessPredicate.workItem("w", Actor.SYSTEM, action)).isEqualTo(SqlFragment("FALSE", emptyMap()))
        }
    }

    /** Geklammert, damit die zweite Bedingung auch hinter OR oder NOT an der ersten hängt. */
    @Test
    fun `for an agent the condition of the person stands unchanged beside that of the token`() {
        val token = UUID.randomUUID()
        val human = AccessPredicate.workItem("w2", Actor.human(user), PermissionAction.EDIT)
        val agent = AccessPredicate.workItem("w2", Actor.agent(user, token), PermissionAction.EDIT)

        assertThat(agent.sql).startsWith("(${human.sql}\nAND ")
        assertThat(agent.sql.removePrefix("(${human.sql}\nAND ").squash()).isEqualTo(
            """
            EXISTS ( SELECT 1 FROM v_project_token_grant_v1 tg
            WHERE tg.token_id = :tokenId AND tg.user_id = :userId AND tg.action = :action
            AND tg.project_id = w2.project_id ))
            """.squash(),
        )
        assertThat(agent.params).isEqualTo(human.params + ("tokenId" to token))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "W", "1w", "w w", "w;--", "w)", "w.x", "abcdefghijklmnopq", "wä"])
    fun `alias outside the pattern is rejected`(alias: String) {
        for (actor in listOf(Actor.human(user), Actor.agent(user, UUID.randomUUID()), Actor.SYSTEM)) {
            assertThatThrownBy { AccessPredicate.workItem(alias, actor) }.isInstanceOf(IllegalArgumentException::class.java)
        }
    }

    @Test
    fun `alias with 16 characters is accepted`() {
        AccessPredicate.workItem("abcdefghijklmnop", Actor.human(user))
    }
}
