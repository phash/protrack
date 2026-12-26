package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.api.FlywayException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.protrack.testsupport.FreshDatabase
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.TestData
import org.protrack.testsupport.assertSqlState
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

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

    /**
     * Beim Umstieg läuft der alte Server noch: Er schreibt einen Kommentar und danach dessen Eintrag in der Historie. Sperrte die Migration
     * zuerst die Historie, warteten beide aufeinander, und PostgreSQL bräche einen ab.
     */
    @Test
    fun `a comment being written does not deadlock with the migration`() {
        filled {
            db.migrate("0029")
            db.connect().use { open ->
                open.autoCommit = false
                val server = TestData(JdbcClient.create(SingleConnectionDataSource(open, true)))
                server.comment(item, user, "Während des Umstiegs")
                Executors.newSingleThreadExecutor().use { pool ->
                    val migration = pool.submit { db.migrate("0030") }
                    try {
                        awaitBlocked(migration)
                        server.activity(item, user)
                        open.commit()
                    } finally {
                        // Sonst wartete die Migration nach einem Fehler weiter auf diese Verbindung.
                        open.rollback()
                    }
                    migration.get(WAIT_SECONDS, TimeUnit.SECONDS)
                }
            }
            assertThat(rows().map { it.size }).isEqualTo(listOf(3, 3))
            val added = "SELECT count(*) FROM pg_constraint WHERE conname IN ('activity_token_fk', 'work_item_comment_token_fk')"
            assertThat(count(added)).isEqualTo(2)
        }
    }

    private fun Before.count(sql: String) =
        db.jdbc
            .sql(sql)
            .query(Int::class.java)
            .single()

    /** Wartet, bis die Migration an einer Sperre des offenen Schreibens hängt; dieser Zustand hält an, bis der Test weitermacht. */
    private fun Before.awaitBlocked(migration: Future<*>) {
        val waiting = "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'"
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS)
        while (count(waiting) == 0) {
            check(!migration.isDone) { "the migration did not wait for the open comment" }
            check(System.nanoTime() < deadline) { "the migration did not reach the lock" }
            Thread.sleep(20)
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

    private companion object {
        /** Nur für den Fehlerfall und weit über dem, was ein ausgelasteter Rechner braucht. */
        const val WAIT_SECONDS = 120L
    }
}
