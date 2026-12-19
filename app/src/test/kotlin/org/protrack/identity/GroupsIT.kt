package org.protrack.identity

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

class GroupsIT : PostgresTestBase() {
    @Autowired lateinit var groups: Groups

    @Autowired lateinit var accounts: Accounts

    private fun failure(block: () -> Unit) = catchThrowableOfType(IdentityException::class.java) { block() }

    @Test
    fun `create and list`() {
        val g = groups.create("dev-team", "Entwicklung")
        assertThat(g.key).isEqualTo("dev-team")
        assertThat(g.name).isEqualTo("Entwicklung")
        assertThat(g.memberIds).isEmpty()
        assertThat(groups.list()).containsExactly(g)
    }

    @Test
    fun `rename changes only the name`() {
        val g = groups.create("dev", "Dev")
        val renamed = groups.rename(g.id, "Entwicklung")
        assertThat(renamed.key).isEqualTo("dev")
        assertThat(renamed.name).isEqualTo("Entwicklung")
        assertThat(failure { groups.rename(UUID.randomUUID(), "x") }.key).isEqualTo("group.notFound")
    }

    @Test
    fun `duplicate key is 409`() {
        groups.create("dev", "Dev")
        val e = failure { groups.create("dev", "Other") }
        assertThat(e.key).isEqualTo("group.keyTaken")
        assertThat(e.status).isEqualTo(409)
    }

    @Test
    fun `invalid keys are 400`() {
        listOf("Dev", "d", "1dev", "dev_x", "a".repeat(33)).forEach {
            val e = failure { groups.create(it, "x") }
            assertThat(e.key).describedAs(it).isEqualTo("group.keyInvalid")
            assertThat(e.status).isEqualTo(400)
        }
    }

    @Test
    fun `members can be added and removed idempotently`() {
        val g = groups.create("dev", "Dev")
        val u = accounts.create("ada", "Ada", false)
        groups.addMember(g.id, u.id)
        groups.addMember(g.id, u.id)
        assertThat(groups.list().single().memberIds).containsExactly(u.id)
        groups.removeMember(g.id, u.id)
        assertThat(groups.list().single().memberIds).isEmpty()
    }

    @Test
    fun `unknown group or user is 404`() {
        val g = groups.create("dev", "Dev")
        assertThat(failure { groups.addMember(UUID.randomUUID(), UUID.randomUUID()) }.key).isEqualTo("group.notFound")
        assertThat(failure { groups.addMember(g.id, UUID.randomUUID()) }.key).isEqualTo("user.notFound")
        assertThat(failure { groups.delete(UUID.randomUUID()) }.key).isEqualTo("group.notFound")
    }

    @Test
    fun `delete removes memberships and keeps the account`() {
        val g = groups.create("dev", "Dev")
        val u = accounts.create("ada", "Ada", false)
        groups.addMember(g.id, u.id)
        groups.delete(g.id)
        assertThat(groups.list()).isEmpty()
        assertThat(accounts.find(u.id)).isNotNull()
        assertThat(jdbc.sql("SELECT count(*) FROM group_member").query(Long::class.java).single()).isZero()
    }
}
