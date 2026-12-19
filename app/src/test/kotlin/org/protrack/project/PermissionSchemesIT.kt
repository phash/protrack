package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.project.PermissionAction.CREATE
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

class PermissionSchemesIT : PostgresTestBase() {
    @Autowired lateinit var schemes: PermissionSchemes

    private fun failure(block: () -> Unit) = catchThrowableOfType(ProjectException::class.java) { block() }

    @Test
    fun `create starts with agent limit off and no grants`() {
        val s = schemes.create("std", "Standard")
        assertThat(s.key).isEqualTo("std")
        assertThat(s.name).isEqualTo("Standard")
        assertThat(s.agentLimitDefault).isEqualTo(AgentLimitMode.OFF)
        assertThat(s.grants).isEmpty()
        assertThat(schemes.list()).containsExactly(s)
        assertThat(schemes.find(s.id)).isEqualTo(s)
        assertThat(schemes.find(UUID.randomUUID())).isNull()
    }

    @Test
    fun `key rules`() {
        schemes.create("std", "Standard")
        assertThat(failure { schemes.create("std", "x") }.let { it.key to it.status }).isEqualTo("scheme.keyTaken" to 409)
        assertThat(failure { schemes.create("Std", "x") }.let { it.key to it.status }).isEqualTo("scheme.keyInvalid" to 400)
    }

    @Test
    fun `setGrants replaces the actions of the role and an empty set removes it`() {
        val dev = data.role("dev")
        val guest = data.role("guest")
        val s = schemes.create("std", "Standard")
        schemes.setGrants(s.id, dev, setOf(VIEW, CREATE))
        schemes.setGrants(s.id, guest, setOf(VIEW))
        val replaced = schemes.setGrants(s.id, dev, setOf(VIEW, EDIT))
        assertThat(replaced.grants).isEqualTo(mapOf(dev to setOf(VIEW, EDIT), guest to setOf(VIEW)))
        val removed = schemes.setGrants(s.id, dev, emptySet())
        assertThat(removed.grants).isEqualTo(mapOf(guest to setOf(VIEW)))
        assertThat(schemes.find(s.id)).isEqualTo(removed)
    }

    @Test
    fun `setGrants with unknown scheme or role is 404`() {
        val s = schemes.create("std", "Standard")
        assertThat(failure { schemes.setGrants(UUID.randomUUID(), data.role("dev"), setOf(VIEW)) }.key).isEqualTo("scheme.notFound")
        assertThat(failure { schemes.setGrants(s.id, UUID.randomUUID(), setOf(VIEW)) }.key).isEqualTo("role.notFound")
    }

    @Test
    fun `update sets name and agent limit default`() {
        val s = schemes.create("std", "Standard")
        val updated = schemes.update(s.id, "Agenten", AgentLimitMode.READ_WRITE)
        assertThat(updated.name).isEqualTo("Agenten")
        assertThat(updated.agentLimitDefault).isEqualTo(AgentLimitMode.READ_WRITE)
        assertThat(schemes.find(s.id)).isEqualTo(updated)
        assertThat(failure { schemes.update(UUID.randomUUID(), "x", AgentLimitMode.OFF) }.key).isEqualTo("scheme.notFound")
    }

    @Test
    fun `delete removes an unused scheme with its grants`() {
        val s = schemes.create("std", "Standard")
        schemes.setGrants(s.id, data.role("dev"), setOf(VIEW))
        schemes.delete(s.id)
        assertThat(schemes.list()).isEmpty()
        assertThat(failure { schemes.delete(s.id) }.key).isEqualTo("scheme.notFound")
    }

    @Test
    fun `delete of a scheme used by a project is 409`() {
        val s = schemes.create("std", "Standard")
        data.project("PT", s.id, data.securityScheme("std", listOf("public")).id)
        val e = failure { schemes.delete(s.id) }
        assertThat(e.key).isEqualTo("scheme.inUse")
        assertThat(e.status).isEqualTo(409)
        assertThat(schemes.find(s.id)).isNotNull()
    }
}
