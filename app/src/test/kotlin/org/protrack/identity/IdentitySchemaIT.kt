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
    fun `login is unique ignoring case`() {
        data.user("ada")
        assertSqlState("23505") { data.user("Ada") }
    }

    @Test
    fun `new user defaults to invited without admin`() {
        val id = data.user("ada")
        val row =
            jdbc
                .sql("SELECT status, is_admin, password_hash FROM app_user WHERE id = :id")
                .param("id", id)
                .query { rs, _ -> Triple(rs.getString("status"), rs.getBoolean("is_admin"), rs.getString("password_hash")) }
                .single()
        assertThat(row).isEqualTo(Triple("invited", false, null))
    }

    @Test
    fun `status accepts only known values`() {
        val id = data.user("ada")
        assertSqlState("23514") {
            jdbc.sql("UPDATE app_user SET status = 'deleted' WHERE id = :id").param("id", id).update()
        }
    }

    @Test
    fun `group needs a name`() {
        assertSqlState("23502") {
            jdbc.sql("INSERT INTO user_group (id, key) VALUES (:id, 'dev')").param("id", UuidV7.generate()).update()
        }
    }

    @Test
    fun `password link token hash is unique`() {
        val u = data.user("ada")
        val insert = {
            jdbc
                .sql(
                    "INSERT INTO password_link (id, user_id, token_hash, purpose, expires_at) " +
                        "VALUES (:id, :u, 'h', 'invite', now() + interval '7 days')",
                ).param("id", UuidV7.generate())
                .param("u", u)
                .update()
        }
        insert()
        assertSqlState("23505") { insert() }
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
