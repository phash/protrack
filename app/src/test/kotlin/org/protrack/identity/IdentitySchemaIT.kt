package org.protrack.identity

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState

class IdentitySchemaIT : PostgresTestBase() {
    @Test
    fun `login is unique`() {
        data.user("ada")
        assertSqlState("23505") { data.user("ada") }
    }

    @Test
    fun `group key is unique`() {
        data.group("dev")
        assertSqlState("23505") { data.group("dev") }
    }

    @Test
    fun `membership needs an existing user and group and is unique per pair`() {
        val g = data.group("dev")
        val u = data.user("ada")
        data.groupMember(g, u)
        assertSqlState("23505") { data.groupMember(g, u) }
        assertSqlState("23503") { data.groupMember(g, UuidV7.generate()) }
        assertSqlState("23503") { data.groupMember(UuidV7.generate(), u) }
    }

    @Test
    fun `deleting a user removes the memberships`() {
        val g = data.group("dev")
        val u = data.user("ada")
        data.groupMember(g, u)

        jdbc.sql("DELETE FROM app_user WHERE id = :id").param("id", u).update()

        assertThat(jdbc.sql("SELECT count(*) FROM group_member").query(Long::class.java).single()).isZero()
    }
}
