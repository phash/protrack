package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.testsupport.whileOpen
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.util.SplittableRandom
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Werte schreiben, während sich Felder, Bindungen, Typen oder der Baum ändern (Spec S1-2b 7.1): Kein Wert folgt einer Regel, die
 * beim Festschreiben nicht mehr galt, und nichts verklemmt sich.
 */
class CustomValuesConcurrencyIT : WorkItemTreeTestBase() {
    @Autowired lateinit var fields: Fields

    @Autowired lateinit var types: WorkItemTypes

    @Autowired lateinit var json: JsonMapper

    @Autowired lateinit var transactions: PlatformTransactionManager

    private lateinit var note: Field
    private lateinit var color: Field
    private lateinit var red: UUID
    private lateinit var blue: UUID

    @BeforeEach
    fun boundFields() {
        note = fields.create(null, FieldDraft("note", "Notiz", FieldType.TEXT))
        color = fields.create(null, FieldDraft("color", "Farbe", FieldType.SELECT))
        color = fields.setOptions(null, color.id, 1, listOf(OptionDraft(null, "Rot"), OptionDraft(null, "Blau")))
        red = color.options[0].id
        blue = color.options[1].id
        bind(note)
        bind(color)
    }

    private fun json(raw: String): JsonNode = json.readTree(raw)

    private fun <T> whileOpen(
        first: () -> Unit,
        second: () -> T,
    ): T = whileOpen(transactions, jdbc, first, second)

    private fun bind(
        field: Field,
        required: Boolean = false,
        type: UUID = epic,
        default: String? = null,
    ) = fields.bind(null, type, field.id, required, default?.let(::json), 0)

    private fun set(
        item: WorkItem,
        field: Field,
        value: String?,
        revision: Long = item.revision,
    ) = items.update(lead, project.id, item.number, revision, WorkItemChange(fields = mapOf(field.id to value?.let(::json))))

    private fun create(vararg values: Pair<Field, String>) =
        items.create(lead, project.id, NewWorkItem(epic, "T", fields = values.associate { (f, v) -> f.id to json(v) }))

    private fun archiveRed() =
        fields.setOptions(null, color.id, color.revision, listOf(OptionDraft(red, "Rot", true), OptionDraft(blue, "Blau")))

    private fun removeRed() = fields.setOptions(null, color.id, color.revision, listOf(OptionDraft(blue, "Blau")))

    private fun shorten() = fields.update(null, note.id, note.revision, FieldChange("Notiz", json("""{"maxLength":3}""")))

    private fun defaultOf(field: Field) = fields.bindings(null, epic).single { it.fieldId == field.id }.defaultValue

    private fun current(field: Field) = fields.global().single { it.id == field.id }

    @Test
    fun `a value waits for the archiving of its option`() {
        val item = item(epic)

        assertThat(whileOpen({ archiveRed() }) { failure { set(item, color, "\"$red\"") } }).isEqualTo("field.valueInvalid" to 400)
        assertThat(reload(item)).isEqualTo(item)
    }

    @Test
    fun `a new ticket waits for the archiving of its option`() {
        assertThat(whileOpen({ archiveRed() }) { failure { create(color to "\"$red\"") } }).isEqualTo("field.valueInvalid" to 400)
    }

    @Test
    fun `removing an option waits for a value that chooses it`() {
        val item = item(epic)

        assertThat(whileOpen({ set(item, color, "\"$red\"") }) { failure { removeRed() } }).isEqualTo("field.optionInUse" to 409)
        assertThat(reload(item).fields).hasSize(1)
    }

    @Test
    fun `a value waits for the end of its binding`() {
        val item = item(epic)

        assertThat(whileOpen({ fields.unbind(null, epic, note.id) }) { failure { set(item, note, "\"x\"") } })
            .isEqualTo("field.unknown" to 400)
    }

    @Test
    fun `deleting a field waits for a value written before the binding ended`() {
        val item = item(epic)

        whileOpen({ set(item, note, "\"x\"") }) { fields.unbind(null, epic, note.id) }

        assertThat(failure { fields.delete(null, note.id) }).isEqualTo("field.inUse" to 409)
    }

    @Test
    fun `values and defaults wait for a stricter validation`() {
        val item = item(epic)
        assertThat(whileOpen({ shorten() }) { failure { set(item, note, "\"vier\"") } }).isEqualTo("field.valueInvalid" to 400)

        note = fields.update(null, note.id, 2, FieldChange("Notiz", null))
        bind(note, default = "\"vier\"")
        assertThat(whileOpen({ shorten() }) { create() }.fields).isEmpty()
    }

    @Test
    fun `a new ticket waits for a new required binding`() {
        val extra = fields.create(null, FieldDraft("extra", "Extra", FieldType.TEXT))

        assertThat(whileOpen({ bind(extra, required = true) }) { failure { create() } }).isEqualTo("field.required" to 400)
    }

    @Test
    fun `clearing a value waits for the field to become required`() {
        val item = create(note to "\"x\"")

        assertThat(whileOpen({ bind(note, required = true) }) { failure { set(item, note, null) } }).isEqualTo("field.required" to 400)
    }

    @Test
    fun `a new required binding waits for a ticket being created`() {
        val extra = fields.create(null, FieldDraft("extra", "Extra", FieldType.TEXT))
        var created: WorkItem? = null

        whileOpen({ created = create() }) { bind(extra, required = true) }

        assertThat(reload(created!!).fields).isEmpty()
    }

    @Test
    fun `of two updates of the same ticket the second is stale`() {
        val item = item(epic)

        assertThat(whileOpen({ set(item, note, "\"a\"") }) { failure { set(item, color, "\"$red\"") } })
            .isEqualTo("workItem.revisionConflict" to 412)
        assertThat(reload(item).fields.keys).containsExactly(note.id)
    }

    @Test
    fun `an account is checked against the level the ticket got meanwhile`() {
        val user = fields.create(null, FieldDraft("reviewer", "Prüfer", FieldType.USER)).also { bind(it) }
        val item = item(epic)

        val result = whileOpen({ setLevel(item, 1) }) { failure { set(item, user, "\"${guest.id}\"", revision = 2) } }

        assertThat(result).isEqualTo("field.valueInvalid" to 400)
    }

    @Test
    fun `a default waits for the removal of its option`() {
        assertThat(whileOpen({ removeRed() }) { failure { bind(color, default = "\"$red\"") } }).isEqualTo("field.valueInvalid" to 400)
        assertThat(defaultOf(color)).isNull()
    }

    @Test
    fun `removing an option waits for a default that names it`() {
        assertThat(whileOpen({ bind(color, default = "\"$red\"") }) { failure { removeRed() } }).isEqualTo("field.optionInUse" to 409)
        assertThat(defaultOf(color)).isEqualTo(json("\"$red\""))
    }

    @Test
    fun `a default waits for a stricter validation`() {
        assertThat(whileOpen({ shorten() }) { failure { bind(note, default = "\"vier\"") } }).isEqualTo("field.valueInvalid" to 400)
        assertThat(defaultOf(note)).isNull()
    }

    /** Der ältere Standardwert bleibt stehen, füllt aber nicht mehr. */
    @Test
    fun `a stricter validation waits for a default being bound`() {
        whileOpen({ bind(note, default = "\"vier\"") }) { shorten() }

        assertThat(defaultOf(note)).isEqualTo(json("\"vier\""))
        assertThat(create().fields).isEmpty()
    }

    @Test
    fun `of two changes of a field with the same revision one wins`() {
        val renamed = { fields.update(null, color.id, color.revision, FieldChange("Farbton", null)) }
        val conflict = "field.revisionConflict" to 412

        assertThat(whileOpen({ renamed() }) { failure { archiveRed() } }).isEqualTo(conflict)
        assertThat(current(color).options.map { it.archived }).containsOnly(false)
        assertThat(whileOpen({ shorten() }) { failure { shorten() } }).isEqualTo(conflict)

        color = current(color)
        assertThat(whileOpen({ archiveRed() }) { failure { removeRed() } }).isEqualTo(conflict)
        assertThat(current(color).options).hasSize(2)
        color = current(color)
        assertThat(whileOpen({ removeRed() }) { failure { renamed() } }).isEqualTo(conflict)
        assertThat(current(color).let { it.name to it.revision }).isEqualTo("Farbton" to color.revision + 1)
    }

    @Test
    fun `at most 50 fields even when two are bound at once`() {
        repeat(47) { data.binding(epic, data.field("global-$it", "text")) }
        val (first, second) = listOf("first", "second").map { fields.create(null, FieldDraft(it, it, FieldType.TEXT)) }

        assertThat(whileOpen({ bind(first) }) { failure { bind(second) } }).isEqualTo("field.limitReached" to 409)
    }

    @Test
    fun `deleting a type waits for a new binding and removes it`() {
        val type = types.create(null, TypeDraft("risk", "Risiko", "flag", emptySet(), emptySet(), true)).id

        whileOpen({ bind(note, type = type) }) { types.delete(null, type) }

        assertThat(types.global().map { it.id }).doesNotContain(type)
    }

    /**
     * Umhängen hält das Kind, Schreiben hält das Feld und wartet auf das Kind, Binden wartet auf das Feld. Hielte Binden dabei
     * schon den Typ des umgehängten Tickets und brauchte Umhängen ihn erst jetzt, wäre der Kreis geschlossen.
     */
    @Test
    fun `a move, a value in its subtree and a binding at its type do not deadlock`() {
        bind(note, type = story)
        val moved = item(epic)
        val child = item(story, moved)
        val last = item(story, moved)
        val target = item(phase)

        val results =
            allWaiting(
                "work_item" to last.id,
                { move(moved, target) },
                { failure { set(child, note, "\"x\"") } },
                { bind(note, required = true) },
            )

        assertThat(results.map { it.exceptionOrNull() }).containsOnlyNulls()
        assertThat(reload(moved).parentId).isEqualTo(target.id)
        assertThat(results[1].getOrThrow()).isEqualTo("workItem.revisionConflict" to 412)
    }

    /**
     * Schreiben hält das Kind und wartet auf das Konto des neuen Verantwortlichen, Umhängen hält das Elternteil und wartet auf das
     * Kind. Schriebe die Änderung die Ticketzeile ein zweites Mal, prüfte PostgreSQL alle Fremdschlüssel neu, auch den zum
     * Elternteil.
     */
    @Test
    fun `an update of several parts and a move of its parent do not deadlock`() {
        val child = item(epic, item(phase))
        val leaf = item(story, child)
        val change =
            WorkItemChange(
                ownerId = Change.Set(editor.id),
                description = Change.Set("Text"),
                fields = mapOf(note.id to json("\"x\"")),
            )
        bind(note, type = story)

        val results =
            allWaiting(
                "app_user" to editor.id,
                { items.update(lead, project.id, leaf.number, leaf.revision, change) },
                { move(child, null) },
            )

        assertThat(results.map { it.exceptionOrNull() }).containsOnlyNulls()
        assertThat(reload(leaf).description to reload(leaf).fields.keys).isEqualTo("Text" to setOf(note.id))
    }

    /** Hält die Zeile [held] (Tabelle und ID), während [calls] nacheinander starten und jeder auf eine Sperre wartet; dann laufen alle zu Ende. */
    private fun allWaiting(
        held: Pair<String, UUID>,
        vararg calls: () -> Any?,
    ): List<Result<Any?>> =
        Executors.newFixedThreadPool(calls.size).use { pool ->
            val futures =
                TransactionTemplate(transactions).execute {
                    jdbc
                        .sql("SELECT id FROM ${held.first} WHERE id = :id FOR UPDATE")
                        .param("id", held.second)
                        .query()
                        .singleRow()
                    calls.mapIndexed { index, call -> pool.submit(Callable { runCatching(call) }).also { awaitWaiting(index + 1) } }
                }!!
            futures.map { it.get(30, TimeUnit.SECONDS) }
        }

    /** Wartet, bis [backends] andere Transaktionen unmittelbar oder über eine andere auf diese hier warten. */
    private fun awaitWaiting(backends: Int) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (true) {
            val waiting =
                jdbc
                    .sql(
                        """
                        WITH RECURSIVE chain (pid) AS (
                            SELECT pg_backend_pid()
                            UNION
                            SELECT l.pid FROM pg_locks l JOIN chain c ON c.pid = ANY (pg_blocking_pids(l.pid)) WHERE NOT l.granted
                        )
                        SELECT count(*) - 1 FROM chain
                        """.trimIndent(),
                    ).query(Int::class.java)
                    .single()
            if (waiting >= backends) return
            assertThat(System.nanoTime()).`as`("$backends Transaktionen warten auf eine Sperre").isLessThan(deadline)
            Thread.sleep(20)
        }
    }

    /** Hielte es den Zähler schon, während es auf Typ oder Feld wartet, entstünde der Kreis aus Spec 7.1. */
    @Test
    fun `a new ticket locks type and fields before the counter`() {
        item(epic)

        fun free(
            table: String,
            id: UUID,
        ) = jdbc
            .sql("SELECT id FROM $table WHERE id = :id FOR UPDATE SKIP LOCKED")
            .param("id", id)
            .query(UUID::class.java)
            .list()

        Executors.newSingleThreadExecutor().use { pool ->
            val created =
                TransactionTemplate(transactions).execute {
                    jdbc
                        .sql("SELECT next_number FROM work_item_number_seq WHERE project_id = :id FOR UPDATE")
                        .param("id", project.id)
                        .query()
                        .singleRow()
                    val creating = pool.submit(Callable { create() })
                    awaitWaiting(1)
                    assertThat(free("work_item_type", epic)).isEmpty()
                    listOf(note, color).forEach { assertThat(free("field_definition", it.id)).`as`(it.key).isEmpty() }
                    assertThat(free("work_item_type", story)).containsExactly(story)
                    creating
                }
            assertThat(created.get(30, TimeUnit.SECONDS).number).isEqualTo(2)
        }
    }

    /** Die Nutzung für die Antwort liest alle Tickets; so lange soll kein Schreiber auf das Feld warten. */
    @Test
    fun `a change of a field is committed before its usage is determined`() {
        val changes =
            listOf(
                { fields.update(null, color.id, 2, FieldChange("Farbton", null)) },
                { fields.setOptions(null, color.id, 3, color.options.reversed().map { OptionDraft(it.id, it.name) }) },
            )
        Executors.newSingleThreadExecutor().use { pool ->
            changes.forEachIndexed { index, change ->
                val changed =
                    TransactionTemplate(transactions).execute {
                        jdbc.sql("LOCK TABLE work_item IN ACCESS EXCLUSIVE MODE").update()
                        val changing = pool.submit(Callable { change() })
                        awaitWaiting(1)
                        val revision =
                            jdbc
                                .sql("SELECT revision FROM field_definition WHERE id = :id FOR UPDATE NOWAIT")
                                .param("id", color.id)
                                .query(Long::class.java)
                                .single()
                        assertThat(revision).isEqualTo(3L + index)
                        changing
                    }
                assertThat(changed.get(30, TimeUnit.SECONDS).let { it.revision to it.inUse }).isEqualTo(3L + index to true)
            }
        }
    }

    /** Alle Schreiber zugleich, je Runde ein Thread je Aufruf; erlaubt sind Erfolg und [WorkItemException]. */
    @Test
    fun `random values against every other writer`() {
        bind(note, type = story)
        bind(color, type = story)
        val type = types.global().single { it.id == epic }
        val extra = fields.create(null, FieldDraft("extra", "Extra", FieldType.TEXT))
        Executors.newCachedThreadPool().use { pool ->
            repeat(ROUNDS) { round ->
                val r = SplittableRandom(round.toLong())
                val root = item(phase)
                val other = item(phase, rank = r.nextInt(3))
                val branch = item(epic, root)
                val leaf = item(story, branch)
                val calls =
                    listOf<() -> Unit>(
                        { set(reload(branch), note, "\"${r.nextInt(9)}\"") },
                        { set(reload(branch), color, listOf(null, "\"$red\"", "\"$blue\"")[r.nextInt(3)]) },
                        { set(reload(leaf), note, "\"${r.nextInt(9)}\"") },
                        { move(reload(branch), listOf(root, other, null)[r.nextInt(3)]) },
                        { setLevel(reload(root), r.nextInt(3)) },
                        {
                            items.create(
                                lead,
                                project.id,
                                NewWorkItem(
                                    story,
                                    "K",
                                    parentNumber = branch.number,
                                    fields =
                                        mapOf(note.id to json("\"x\"")),
                                ),
                            )
                        },
                        { if (r.nextInt(2) == 0) bind(extra) else fields.unbind(null, epic, extra.id) },
                        { bind(note, type = story, default = "\"d\"") },
                        {
                            val current = fields.global().single { it.id == color.id }
                            val archived = r.nextInt(2) == 0
                            fields.setOptions(
                                null,
                                color.id,
                                current.revision,
                                listOf(OptionDraft(red, "Rot", archived), OptionDraft(blue, "Blau")),
                            )
                        },
                        {
                            types.update(
                                null,
                                epic,
                                TypeChange("Epic ${r.nextInt(9)}", type.icon, type.capabilities, type.parentTypeIds, true),
                            )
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
            }
        }
    }

    private companion object {
        const val ROUNDS = 15
        const val CALLS = 8
    }
}
