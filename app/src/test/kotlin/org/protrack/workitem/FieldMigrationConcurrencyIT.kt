package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.testsupport.whileOpen
import org.protrack.workitem.FieldType.MULTI_SELECT
import org.protrack.workitem.FieldType.NUMBER
import org.protrack.workitem.FieldType.SELECT
import org.protrack.workitem.FieldType.TEXT
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Migration gegen jeden anderen Schreiber (Spec S1-2b 7.1), in beiden Reihenfolgen: Der zweite wartet auf den ersten, danach steht
 * kein Wert in der alten Form, und nichts verklemmt sich.
 */
class FieldMigrationConcurrencyIT : FieldMigrationTestBase() {
    @Autowired lateinit var types: WorkItemTypes

    @Autowired lateinit var transactions: PlatformTransactionManager

    private lateinit var field: Field

    @BeforeEach
    fun textField() {
        field = boundField(TEXT)
        fields.bind(null, story, field.id, false, null, 0)
    }

    private fun <T> whileOpen(
        first: () -> Unit,
        second: () -> T,
    ): T = whileOpen(transactions, jdbc, first, second)

    private fun migrate(impossible: Long = 0) = run(field, NUMBER, impossible = impossible)

    private fun set(
        item: WorkItem,
        value: String,
        of: Field = field,
    ) = items.update(lead, project.id, item.number, item.revision, WorkItemChange(fields = mapOf(of.id to json(value))))

    private fun create(value: String) = items.create(lead, project.id, NewWorkItem(epic, "T", fields = mapOf(field.id to json(value))))

    @Test
    fun `a migration waits for a value being written`() {
        val item = item(epic)

        val report = whileOpen({ set(item, "\"5\"") }) { migrate() }

        assertThat(report.total).isEqualTo(1)
        assertThat(stored(item.id, field)).isEqualTo(json("5"))
        assertThat(reload(item).revision).isEqualTo(3)
    }

    @Test
    fun `a value waits for the migration and then follows the new type`() {
        val empty = item(epic)
        val filled = itemWith(field, "\"5\"")

        assertThat(whileOpen({ migrate() }) { failure { set(empty, "\"6\"") } }).isEqualTo("field.valueInvalid" to 400)
        assertThat(stored(empty.id, field)).isNull()

        assertThat(whileOpen({ run(field, TEXT) }) { failure { set(reload(filled), "7") } }).isIn(
            "field.valueInvalid" to 400,
            "workItem.revisionConflict" to 412,
        )
        assertThat(stored(filled.id, field)).isEqualTo(json("\"5\""))
    }

    /** Die Zahl aus dem Probelauf gilt nur, wenn sie unter der Sperre noch stimmt. */
    @Test
    fun `a value written after the dry run makes its number outdated`() {
        val item = item(epic)
        val planned = dryRun(field, NUMBER).impossible

        val result = whileOpen({ set(item, "\"x\"") }) { failure { migrate(planned) } }

        assertThat(result).isEqualTo("fieldMigration.reportOutdated" to 409)
        assertThat(stored(item.id, field)).isEqualTo(json("\"x\""))
    }

    @Test
    fun `a migration waits for a ticket being created`() {
        var created: WorkItem? = null

        whileOpen({ created = create("\"5\"") }) { migrate() }

        assertThat(stored(created!!.id, field)).isEqualTo(json("5"))
    }

    @Test
    fun `a new ticket waits for the migration and then follows the new type`() {
        assertThat(whileOpen({ migrate() }) { failure { create("\"5\"") } }).isEqualTo("field.valueInvalid" to 400)
        assertThat(whileOpen({ run(field, TEXT) }) { create("\"5\"") }.fields).isEqualTo(mapOf(field.id to json("\"5\"")))
    }

    @Test
    fun `a move and the migration of its subtree, in both orders`() {
        val moved = item(epic)
        val child = itemWith(field, "\"5\"", parent = moved, type = story)
        val target = item(phase)

        whileOpen({ move(moved, target) }) { migrate() }
        assertThat(stored(child.id, field)).isEqualTo(json("5"))
        whileOpen({ run(field, TEXT) }) { move(reload(moved), null) }

        assertThat(stored(child.id, field)).isEqualTo(json("\"5\""))
        assertThat(reload(moved).parentId).isNull()
        // Zweimal umgehängt, zweimal umgewandelt.
        assertThat(reload(child).revision).isEqualTo(child.revision + 4)
        assertTreeValid()
    }

    @Test
    fun `a new level and the migration of its subtree, in both orders`() {
        val root = item(epic)
        val child = itemWith(field, "\"5\"", parent = root, type = story)

        whileOpen({ setLevel(root, 2) }) { migrate() }
        assertThat(stored(child.id, field)).isEqualTo(json("5"))
        whileOpen({ run(field, TEXT) }) { setLevel(reload(root), 1) }

        assertThat(stored(child.id, field)).isEqualTo(json("\"5\""))
        assertThat(reload(child).securityLevelId).isEqualTo(level(1))
        assertThat(reload(child).revision).isEqualTo(child.revision + 4)
    }

    /**
     * Die Migration sperrt den Baum jedes betroffenen Projekts, nicht nur die Tickets: Umhängen und Stufe setzen sperren sie in der
     * Reihenfolge des Pfads, die Migration in der der Nummern. [whileOpen] scheitert, wenn der Lauf nicht wartet.
     */
    @Test
    fun `a migration waits for a change elsewhere in the tree of the project`() {
        itemWith(field, "\"5\"")
        val other = item(epic)

        assertThat(whileOpen({ setLevel(other, 1) }) { migrate() }.convertible).isEqualTo(1)
    }

    @Test
    fun `an ended binding and a migration, in both orders`() {
        val item = itemWith(field, "\"5\"")

        whileOpen({ fields.unbind(null, epic, field.id) }) { migrate() }
        assertThat(stored(item.id, field)).isEqualTo(json("5"))
        fields.bind(null, epic, field.id, false, json("7"), 0)
        whileOpen({ run(field, TEXT) }) { fields.unbind(null, epic, field.id) }

        assertThat(stored(item.id, field)).isEqualTo(json("\"5\""))
    }

    @Test
    fun `a default set during the migration follows the new type`() {
        val result = whileOpen({ migrate() }) { failure { fields.bind(null, epic, field.id, false, json("\"x\""), 0) } }

        assertThat(result).isEqualTo("field.valueInvalid" to 400)
    }

    @Test
    fun `of two migrations the second is stale`() {
        assertThat(whileOpen({ migrate() }) { failure { run(field, NUMBER, revision = 1) } }).isEqualTo("field.revisionConflict" to 412)
    }

    @Test
    fun `deleting a type and migrating a field with a default there, in both orders`() {
        fun type(key: String) = data.type(key).also { fields.bind(null, it, field.id, false, json("\"5\""), 0) }
        val (first, second) = type("first") to type("second")

        whileOpen({ types.delete(null, first) }) { migrate() }
        assertThat(fields.bindings(null, second).single().defaultValue).isEqualTo(json("5"))
        whileOpen({ run(field, TEXT) }) { types.delete(null, second) }

        assertThat(types.global().map { it.id }).doesNotContain(first, second)
    }

    /**
     * Ein Schreiber des Titels hält ein Ticket, die Migration hält Feld und Baum und wartet darauf; Umhängen, ein Wert, eine Bindung
     * und ein neues Ticket stellen sich dahinter an. Löst sich der erste, laufen alle durch.
     */
    @Test
    fun `everyone queues behind a waiting migration without a deadlock`() {
        val parent = item(epic)
        val child = itemWith(field, "\"5\"", parent = parent, type = story)
        val target = item(phase)
        val calls =
            listOf<() -> Any?>(
                { migrate() },
                { move(parent, target) },
                { failure { set(child, "6") } },
                { fields.bind(null, story, field.id, false, json("7"), 0) },
                { failure { create("\"8\"") } },
            )

        val results =
            Executors.newFixedThreadPool(calls.size).use { pool ->
                val futures =
                    TransactionTemplate(transactions).execute {
                        jdbc.sql("UPDATE work_item SET title = 'Neu' WHERE id = :id").param("id", child.id).update()
                        calls.mapIndexed { i, call -> pool.submit(Callable { runCatching(call) }).also { awaitWaiting(i + 1) } }
                    }!!
                futures.map { it.get(30, TimeUnit.SECONDS) }
            }

        assertThat(results.map { it.exceptionOrNull() }).containsOnlyNulls()
        assertThat(stored(child.id, field)).isIn(json("5"), json("6"))
        assertThat(reload(child).title).isEqualTo("Neu")
        assertThat(results[4].getOrThrow()).isEqualTo("field.valueInvalid" to 400)
        assertTreeValid()
    }

    /** Wartet, bis [backends] andere Transaktionen unmittelbar oder über eine andere auf diese hier warten. */
    private fun awaitWaiting(backends: Int) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        val waiting =
            """
            WITH RECURSIVE chain (pid) AS (
                SELECT pg_backend_pid()
                UNION
                SELECT l.pid FROM pg_locks l JOIN chain c ON c.pid = ANY (pg_blocking_pids(l.pid)) WHERE NOT l.granted
            )
            SELECT count(*) - 1 FROM chain
            """.trimIndent()
        while (jdbc.sql(waiting).query(Int::class.java).single() < backends) {
            assertThat(System.nanoTime()).`as`("$backends Transaktionen warten auf eine Sperre").isLessThan(deadline)
            Thread.sleep(20)
        }
    }

    /** Alle Schreiber zugleich; erlaubt sind Erfolg und [WorkItemException]. */
    @Test
    fun `random migrations against every other writer`() {
        val color = fields.create(null, FieldDraft("color", "Farbe", SELECT))
        val (red, blue) = fields.setOptions(null, color.id, 1, listOf(OptionDraft(null, "Rot"), OptionDraft(null, "Blau"))).options
        listOf(epic, story).forEach { fields.bind(null, it, color.id, false, null, 0) }

        fun value(): String {
            val id = "\"${listOf(red, blue).random().id}\""
            return listOf(id, "[$id]").random()
        }

        fun toggle() {
            val now = current(color)
            run(color, if (now.dataType == SELECT) MULTI_SELECT else SELECT, revision = now.revision)
        }
        Executors.newCachedThreadPool().use { pool ->
            repeat(ROUNDS) {
                val root = item(phase)
                val other = item(phase, rank = (0..2).random())
                val branch = item(epic, root)
                val leaf = item(story, branch)
                val calls =
                    listOf<() -> Unit>(
                        { toggle() },
                        { set(reload(branch), value(), color) },
                        { set(reload(leaf), value(), color) },
                        { items.update(lead, project.id, leaf.number, reload(leaf).revision, WorkItemChange(title = Change.Set("N"))) },
                        { move(reload(branch), listOf(root, other, null).random()) },
                        { setLevel(reload(root), (0..2).random()) },
                        {
                            val new = NewWorkItem(story, "K", parentNumber = branch.number, fields = mapOf(color.id to json(value())))
                            items.create(lead, project.id, new)
                        },
                        { fields.bind(null, story, color.id, false, json(value()), 0) },
                        {
                            fields.unbind(null, epic, color.id)
                            fields.bind(null, epic, color.id, false, null, 0)
                        },
                    )
                val barrier = CyclicBarrier(calls.size)
                calls
                    .map { call ->
                        pool.submit(
                            Callable {
                                barrier.await(10, TimeUnit.SECONDS)
                                repeat(CALLS) { failure(call) }
                            },
                        )
                    }.forEach { it.get(60, TimeUnit.SECONDS) }
                assertTreeValid()
                assertForm(color)
            }
        }
    }

    /** Jeder Wert und jeder Standardwert hat die Form des jetzigen Datentyps. */
    private fun assertForm(color: Field) {
        val forms =
            jdbc
                .sql(
                    "SELECT DISTINCT jsonb_typeof(custom -> :id) FROM work_item WHERE jsonb_exists(custom, :id) " +
                        "UNION SELECT jsonb_typeof(default_value) FROM field_binding " +
                        "WHERE field_id = CAST(:id AS uuid) AND default_value IS NOT NULL",
                ).param("id", "${color.id}")
                .query(String::class.java)
                .list()
        assertThat(forms).isSubsetOf(if (current(color).dataType == SELECT) "string" else "array")
    }

    private companion object {
        const val ROUNDS = 15
        const val CALLS = 8
    }
}
