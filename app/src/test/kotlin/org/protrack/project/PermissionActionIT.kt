package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState

class PermissionActionIT : PostgresTestBase() {
    @Test
    fun `database accepts every key of the enum`() {
        val p = data.project("PT")
        data.role(p, "all", actions = PermissionAction.entries.map { it.key }.toSet())
        assertThat(jdbc.sql("SELECT count(*) FROM role_permission").query(Long::class.java).single()).isEqualTo(13)
    }

    @Test
    fun `database rejects a key outside the enum`() {
        val p = data.project("PT")
        assertThat(PermissionAction.entries.map { it.key }).doesNotContain("delete")
        assertSqlState("23514") { data.role(p, "bad", actions = setOf("delete")) }
    }
}
