package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

class RolesIT : PostgresTestBase() {
    @Autowired lateinit var roles: Roles

    private fun failure(block: () -> Unit) = catchThrowableOfType(ProjectException::class.java) { block() }

    @Test
    fun `create and list`() {
        val r = roles.create("tester", "Tester")
        assertThat(r.key).isEqualTo("tester")
        assertThat(r.name).isEqualTo("Tester")
        assertThat(roles.list()).containsExactly(r)
    }

    @Test
    fun `duplicate key is 409`() {
        roles.create("tester", "Tester")
        val e = failure { roles.create("tester", "Andere") }
        assertThat(e.key).isEqualTo("role.keyTaken")
        assertThat(e.status).isEqualTo(409)
    }

    @Test
    fun `invalid keys are 400`() {
        listOf("Tester", "t", "1tester", "test_er", "a".repeat(33)).forEach {
            val e = failure { roles.create(it, "x") }
            assertThat(e.key).describedAs(it).isEqualTo("role.keyInvalid")
            assertThat(e.status).isEqualTo(400)
        }
    }

    @Test
    fun `rename changes only the name`() {
        val r = roles.create("tester", "Tester")
        val renamed = roles.rename(r.id, "Prüfer")
        assertThat(renamed).isEqualTo(Role(r.id, "tester", "Prüfer"))
        val e = failure { roles.rename(UUID.randomUUID(), "x") }
        assertThat(e.key).isEqualTo("role.notFound")
        assertThat(e.status).isEqualTo(404)
    }

    @Test
    fun `delete removes an unused role`() {
        val r = roles.create("tester", "Tester")
        roles.delete(r.id)
        assertThat(roles.list()).isEmpty()
        assertThat(failure { roles.delete(r.id) }.key).isEqualTo("role.notFound")
    }

    @Test
    fun `delete of a role with a grant in a scheme is 409`() {
        val r = roles.create("tester", "Tester")
        data.permissionScheme("std", mapOf(r.id to setOf(PermissionAction.VIEW)))
        val e = failure { roles.delete(r.id) }
        assertThat(e.key).isEqualTo("role.inUse")
        assertThat(e.status).isEqualTo(409)
        assertThat(roles.list()).containsExactly(r)
    }

    @Test
    fun `delete of a role with a clearance is 409`() {
        val r = roles.create("tester", "Tester")
        data.securityScheme("std", listOf("public", "secret"), mapOf(r.id to 1))
        assertThat(failure { roles.delete(r.id) }.key).isEqualTo("role.inUse")
    }
}
