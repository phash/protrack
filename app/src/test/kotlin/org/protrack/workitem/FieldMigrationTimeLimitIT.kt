package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.protrack.workitem.FieldType.SELECT
import org.protrack.workitem.FieldType.TEXT
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Zeitgrenze des Laufs (Spec S1-7 4.6), hier vier Sekunden statt fünf Minuten. */
@TestPropertySource(properties = ["protrack.field-migration-seconds=4"])
class FieldMigrationTimeLimitIT : FieldMigrationTestBase() {
    @Autowired lateinit var transactions: PlatformTransactionManager

    private val tooSlow = "fieldMigration.tooSlow" to 422

    @AfterEach
    fun removeBrakes() {
        jdbc.sql("DROP FUNCTION IF EXISTS test_brake() CASCADE").update()
    }

    /** Jede Anweisung, die [event] auf [table] ausführt, dauert [seconds] länger. */
    private fun brake(
        event: String,
        table: String,
        seconds: Double,
    ) {
        jdbc
            .sql(
                "CREATE FUNCTION test_brake() RETURNS trigger LANGUAGE plpgsql AS 'BEGIN PERFORM pg_sleep($seconds); RETURN NULL; END'",
            ).update()
        jdbc.sql("CREATE TRIGGER test_brake AFTER $event ON $table FOR EACH STATEMENT EXECUTE FUNCTION test_brake()").update()
    }

    /** Alles, was ein Lauf ändert. */
    private fun state() =
        listOf("field_definition", "field_option", "field_binding", "work_item", "activity").map {
            jdbc.sql("SELECT t::text FROM $it t ORDER BY 1").query(String::class.java).list()
        }

    private fun <T> timed(block: () -> T): Pair<T, Duration> {
        val start = System.nanoTime()
        return block() to Duration.ofNanos(System.nanoTime() - start)
    }

    private fun textField(count: Int): Field =
        boundField(TEXT, scope = project.id, default = "\"Wert 1\"").also { field ->
            repeat(count) { itemWith(field, "\"Wert $it\"") }
        }

    @Test
    fun `one statement that takes too long is stopped and everything is undone`() {
        val field = textField(3)
        val before = state()
        // Als Letztes geschrieben: Auswahlwerte, Tickets, Historie und Standardwert sind da schon geändert.
        brake("UPDATE", "field_definition", 30.0)

        val (refusal, took) = timed { failure { run(field, SELECT, create = true) } }

        assertThat(refusal).isEqualTo(tooSlow)
        assertThat(took).isBetween(Duration.ofMillis(3_500), Duration.ofSeconds(9))
        assertThat(state()).isEqualTo(before)
        removeBrakes()
        run(field, SELECT, create = true)
        assertThat(current(field).dataType).isEqualTo(SELECT)
    }

    /** Keine der Anweisungen erreicht die Grenze allein. */
    @Test
    fun `many short statements share the time`() {
        val field = textField(12)
        val before = state()
        brake("INSERT", "field_option", 0.6)

        val (refusal, took) = timed { failure { run(field, SELECT, create = true) } }

        assertThat(refusal).isEqualTo(tooSlow)
        assertThat(took).isBetween(Duration.ofMillis(3_500), Duration.ofMillis(6_500))
        assertThat(state()).isEqualTo(before)
    }

    /** Erst nach kurzen Anweisungen eine lange: Sie bekommt den Rest, nicht noch einmal die ganze Zeit. */
    @Test
    fun `a statement only gets what is left`() {
        val field = textField(2)
        brake("INSERT", "field_option", 1.6)
        jdbc
            .sql(
                """
                CREATE OR REPLACE FUNCTION test_brake() RETURNS trigger LANGUAGE plpgsql AS
                'BEGIN PERFORM pg_sleep(CASE TG_TABLE_NAME WHEN ''field_option'' THEN 1.6 ELSE 30 END); RETURN NULL; END'
                """.trimIndent(),
            ).update()
        jdbc.sql("CREATE TRIGGER test_brake AFTER UPDATE ON work_item FOR EACH STATEMENT EXECUTE FUNCTION test_brake()").update()

        val (refusal, took) = timed { failure { run(field, SELECT, create = true) } }

        assertThat(refusal).isEqualTo(tooSlow)
        // Zweimal 1,6 s, dann der Rest: etwa 4,2 s. Mit voller Zeit für die lange Anweisung wären es mindestens 7,2 s.
        assertThat(took).isLessThan(Duration.ofMillis(6_200))
    }

    @Test
    fun `waiting for a lock counts too`() {
        val field = textField(1)
        val before = state()

        val (refusal, took) =
            Executors.newSingleThreadExecutor().use { pool ->
                TransactionTemplate(transactions).execute {
                    jdbc.sql("SELECT 1 FROM work_item FOR UPDATE").query().listOfRows()
                    // Noch in dieser Transaktion: Der Lauf endet, obwohl niemand die Sperre löst.
                    pool.submit(Callable { timed { failure { run(field, SELECT, create = true) } } }).get(20, TimeUnit.SECONDS)
                }!!
            }

        assertThat(refusal).isEqualTo(tooSlow)
        assertThat(took).isBetween(Duration.ofMillis(3_500), Duration.ofSeconds(9))
        assertThat(state()).isEqualTo(before)
    }

    /** Ein Abbruch vor Ablauf, etwa durch die Verwaltung der Datenbank, ist kein Fehler der Anfrage. */
    @Test
    fun `a statement cancelled before the deadline is an ordinary error`() {
        val field = textField(1)
        val before = state()
        brake("UPDATE", "field_definition", 30.0)

        val error =
            Executors.newSingleThreadExecutor().use { pool ->
                val run = pool.submit(Callable { catchThrowable { run(field, SELECT, create = true) } })
                val cancel =
                    "SELECT count(pg_cancel_backend(pid)) FROM pg_stat_activity WHERE wait_event = 'PgSleep' AND datname = current_database()"
                while (!run.isDone && jdbc.sql(cancel).query(Int::class.java).single() == 0) Thread.sleep(20)
                run.get(20, TimeUnit.SECONDS)
            }

        assertThat(error).isNotNull().isNotInstanceOf(WorkItemException::class.java)
        assertThat(state()).isEqualTo(before)
    }

    @Test
    fun `within the time nothing changes`() {
        val field = textField(5)
        assertThat(run(field, SELECT, create = true).convertible).isEqualTo(5)
        assertThat(current(field).options).hasSize(5)
    }
}
