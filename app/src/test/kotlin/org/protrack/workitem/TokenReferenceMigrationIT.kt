package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.api.FlywayException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.protrack.testsupport.FreshDatabase
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.TestData
import org.protrack.testsupport.assertSqlState
import java.util.UUID

/** V0030 auf einer gefüllten Datenbank: Historie und Kommentare verweisen danach auf Tokens. */
class TokenReferenceMigrationIT : PostgresTestBase() {
    private class Before(
        val db: FreshDatabase,
        val data: TestData,
        val item: UUID,
        val user: UUID,
    )

    /** Stand von `main` vor den Tokens mit einem Ticket, Kommentaren und Historie von Mensch und System. */
    private fun <T> filled(block: Before.() -> T): T =
        FreshDatabase.use(jdbc, postgres) { db ->
            db.migrate("0028")
            val data = TestData(db.jdbc)
            val project = data.projectWithLevels("PT")
            val item = data.workItem(project.id, data.type("own"), project.securityLevelIds[0])
            val user = data.user("anna")
            data.comment(item, user, "Text")
            data.comment(item, user, null)
            data.activity(item, user)
            data.activity(item, null)
            Before(db, data, item, user).block()
        }

    private fun Before.rows() =
        listOf("activity", "work_item_comment").map { table ->
            db.jdbc
                .sql("SELECT t::text FROM $table t ORDER BY id")
                .query(String::class.java)
                .list()
        }

    @Test
    fun `existing rows survive and new ones name a real token`() {
        filled {
            val before = rows()
            db.migrate()
            assertThat(rows()).isEqualTo(before)
            val validated =
                db.jdbc
                    .sql(
                        "SELECT conname FROM pg_constraint WHERE confrelid = 'access_token'::regclass AND convalidated " +
                            "AND conrelid IN ('activity'::regclass, 'work_item_comment'::regclass) AND confdeltype = 'r'",
                    ).query(String::class.java)
                    .list()
            assertThat(validated).containsExactlyInAnyOrder("activity_token_fk", "work_item_comment_token_fk")

            val token = data.token(user)
            data.activity(item, user, token)
            assertSqlState("23503") { data.activity(item, user, UUID.randomUUID()) }
            assertSqlState("23001") { db.jdbc.sql("DELETE FROM access_token").update() }
        }
    }

    /** Solche Zeilen hat der Server nie geschrieben. Stünden sie da, bricht die Migration ab, statt sie zu ändern. */
    @Test
    fun `an entry with an unknown token stops the migration and nothing is lost`() {
        filled {
            data.activity(item, user, UUID.randomUUID())
            val before = rows()
            val thrown = assertThrows<FlywayException> { db.migrate() }
            assertThat("$thrown").contains("activity_token_fk")
            assertThat(rows()).isEqualTo(before)
        }
    }
}
