package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState

class PermissionActionIT : PostgresTestBase() {
    @Test
    fun `database accepts every key of the enum`() {
        data.permissionScheme("ps", mapOf(data.role("all") to PermissionAction.entries.toSet()))
        assertThat(jdbc.sql("SELECT count(*) FROM permission_scheme_grant").query(Long::class.java).single()).isEqualTo(13)
    }

    @Test
    fun `database rejects a key outside the enum`() {
        val scheme = data.permissionScheme("ps", emptyMap())
        val role = data.role("bad")
        assertThat(PermissionAction.entries.map { it.key }).doesNotContain("delete")
        assertSqlState("23514") {
            jdbc
                .sql("INSERT INTO permission_scheme_grant (scheme_id, role_id, action) VALUES (:s, :r, 'delete')")
                .param("s", scheme)
                .param("r", role)
                .update()
        }
    }
}
