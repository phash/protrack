package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.testsupport.whileOpen
import org.protrack.workitem.Change
import org.protrack.workitem.Field
import org.protrack.workitem.FieldType
import org.protrack.workitem.NewWorkItem
import org.protrack.workitem.WorkItem
import org.protrack.workitem.WorkItemChange
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Übergang, Anlegen und Wiedereröffnen gegen alles, was gleichzeitig läuft (Spec S1-3, 7.3 und 8). [whileOpen] schreibt die erste
 * Transaktion erst fest, wenn die zweite nachweislich auf sie wartet, und scheitert, wenn sie es nicht tut; kein Test hängt an Zeiten.
 */
class TicketWorkflowConcurrencyIT : TicketWorkflowTestBase() {
    private val notMet = "workflow.conditionNotMet" to 409

    private fun <T> whileOpen(
        first: () -> Unit,
        second: () -> T,
    ): T = whileOpen(transactions, jdbc, first, second)

    /** Läuft in eigener Transaktion, während die äußere offen ist, und scheitert, wenn [block] auf sie wartet. */
    private fun <T : Any> elsewhere(block: () -> T): T {
        val pool = Executors.newSingleThreadExecutor()
        try {
            return pool.submit(Callable(block)).get(20, TimeUnit.SECONDS)
        } finally {
            // Nicht close(): Es wartete auf den anderen Thread, der im Fehlerfall auf diese Transaktion wartet.
            pool.shutdown()
        }
    }

    private fun closedOn(workflow: Workflow): WorkItem {
        bind(epic, workflow.id)
        return newTicket().also {
            fire(it, "start")
            fire(it, "finish")
        }
    }

    private fun leaveProject(actor: Actor) =
        jdbc
            .sql("DELETE FROM group_member WHERE user_id = :id")
            .param("id", actor.principalId)
            .update()

    // Review Focus 1

    @Test
    fun `of two people moving a ticket one wins`() {
        val item = newTicket()

        val second = whileOpen({ fire(item, "start_work", 1) }) { refusal { fire(item, "start_work", 1, member) } }

        assertThat(second).isEqualTo(stale)
        assertThat(state(item).let { it.key to it.revision }).isEqualTo("in_progress" to 2L)
        assertThat(moves(item)).hasSize(1)
    }

    @Test
    fun `of two people reopening a ticket one wins`() {
        val item = closedOn(create())

        assertThat(whileOpen({ reopen(item, revision = 3) }) { refusal { reopen(item, "open", 3, member) } }).isEqualTo(stale)

        assertThat(state(item).key to moves(item).size).isEqualTo("doing" to 3)
    }

    // Review Focus 4

    @Test
    fun `a ticket that vanishes while waiting for it answers like a missing one`() {
        val item = newTicket()
        val missing = refusal { tickets.fire(member, project.id, 999, 1, TransitionKey("start_work")) }
        assertThat(missing).isEqualTo(itemNotFound)

        assertThat(whileOpen({ setLevel(item, 2) }) { refusal { fire(item, "start_work", 1, member) } }).isEqualTo(missing)
        val closed = closedOn(create())
        assertThat(whileOpen({ setLevel(closed, 2) }) { refusal { reopen(closed, null, 3, member) } }).isEqualTo(missing)

        assertThat(listOf(item, closed).map { state(it).revision }).containsExactly(1, 3)
    }

    @Test
    fun `a transition that came first is complete before the level changes`() {
        val item = newTicket()

        whileOpen({ fire(item, "start_work", 1, member) }) { setLevel(item, 2) }

        assertThat(state(item).key to moves(item).size).isEqualTo("in_progress" to 1)
        assertThat(refusal { state(item, member) }).isEqualTo(itemNotFound)
    }

    /** Hier wartet der Übergang erst auf die Ablaufzeile; das Ticket hatte er da schon gesehen und geprüft. */
    @Test
    fun `membership lost while waiting for the workflow row counts, before the revision`() {
        val item = newTicket()
        val moved =
            whileOpen({
                fire(item, "start_work", 1)
                leaveProject(member)
            }) { refusal { fire(item, "start_work", 1, member) } }
        assertThat(moved).isEqualTo(projectNotFound)

        val closed = closedOn(create())
        val reopened =
            whileOpen({
                reopen(closed, revision = 3)
                leaveProject(editor)
            }) { refusal { reopen(closed, null, 3, editor) } }
        assertThat(reopened).isEqualTo(projectNotFound)
    }

    // Umhängen, Felder, Definition

    @Test
    fun `a transition and a move, in both orders`() {
        val parent = item(phase)
        val item = newTicket()

        whileOpen({ fire(item, "start_work", 1) }) { move(item, parent) }
        whileOpen({ move(reload(item), null) }) { fire(item, "finish", 2) }

        assertThat(state(item).key to reload(item).parentId).isEqualTo("done" to null)
    }

    /** Umhängen unter ein geheimes Elternteil ändert die Stufe mit. */
    @Test
    fun `a move that hides the ticket stops a transition waiting for it`() {
        val secret = item(phase, rank = 2)
        val item = newTicket()

        assertThat(whileOpen({ move(item, secret) }) { refusal { fire(item, "start_work", 1, member) } }).isEqualTo(itemNotFound)
        assertThat(state(item).revision).isEqualTo(1)
    }

    private fun setValue(
        item: WorkItem,
        field: Field,
        value: String,
    ) = reload(item).let {
        items.update(lead, project.id, it.number, it.revision, WorkItemChange(fields = mapOf(field.id to json(value))))
    }

    @Test
    fun `a condition sees the value the ticket got meanwhile`() {
        val field = boundField(FieldType.TEXT)
        bind(epic, create(guarded("field.cf_field == 'go'", "field.priority == 1")).id)
        val item = newTicket(new = NewWorkItem(epic, "T", priority = 1, fields = mapOf(field.id to json("\"go\""))))

        val change = WorkItemChange(priority = Change.Set(2))
        assertThat(
            whileOpen({ items.update(lead, project.id, item.number, item.revision, change) }) { refusal { fire(item, "t1", 1) } },
        ).isEqualTo(notMet)
        assertThat(whileOpen({ setValue(item, field, "\"stop\"") }) { refusal { fire(item, "t0", 1) } }).isEqualTo(notMet)
        setValue(item, field, "\"go\"")

        whileOpen({ fire(item, "t0", 1) }) { setValue(item, field, "\"stop\"") }

        assertThat(state(item).key).isEqualTo("doing")
        assertThat(reload(item).fields).isEqualTo(mapOf(field.id to json("\"stop\"")))
    }

    @Test
    fun `a transition and a migration of the field in its condition, in both orders`() {
        val field = boundField(FieldType.TEXT)
        bind(epic, create(guarded("field.cf_field != 'x'")).id)
        val (first, second) =
            List(2) { newTicket(new = NewWorkItem(epic, "T", fields = mapOf(field.id to json("\"5\"")))) }

        whileOpen({ fire(first, "t0", 1) }) { run(field, FieldType.NUMBER) }
        assertThat(state(first).key).isEqualTo("doing")
        run(field, FieldType.TEXT)

        assertThat(whileOpen({ run(field, FieldType.NUMBER) }) { refusal { fire(second, "t0", 1) } }).isEqualTo(notMet)
    }

    /** Das Ticket bleibt auf seiner Version; niemand muss warten. */
    @Test
    fun `saving the definition and moving a ticket do not wait for each other`() {
        val own = create()
        bind(epic, own.id)
        val item = newTicket()

        inTransaction {
            save(own, withReview(draft(key = null).renamed("doing", "Läuft")))
            elsewhere { fire(item, "start", 1) }
        }
        inTransaction {
            fire(item, "back", 2)
            elsewhere { save(own, draft(key = null), revision = 2) }
        }

        assertThat(state(item).let { Triple(it.key, it.version, it.revision) }).isEqualTo(Triple("open", 1, 3L))
    }

    // Bindung

    private fun definitionOf(item: WorkItem) = state(item).definitionId

    @Test
    fun `a new ticket and a new binding with the old definition deleted, in both orders`() {
        val own = create()
        bind(epic, own.id)
        var early: WorkItem? = null

        whileOpen({ early = newTicket() }) { bind(epic, defaultId) }
        assertThat(definitionOf(early!!)).isEqualTo(own.id)
        assertThat(problem { delete(own) }).isEqualTo("workflow.inUse" to 409)

        val other = create(draft("other"))
        bind(epic, other.id)
        val late =
            whileOpen({
                bind(epic, defaultId)
                delete(other)
            }) { newTicket() }
        assertThat(definitionOf(late)).isEqualTo(defaultId)
    }

    @Test
    fun `deleting a definition waits for the ticket that starts in it`() {
        val own = create()
        bind(epic, own.id)

        assertThat(whileOpen({ newTicket() }) { problem { delete(own) } }).isEqualTo("workflow.inUse" to 409)
    }

    @Test
    fun `reopening and a new binding with the old definition deleted, in both orders`() {
        val (first, second) = create(draft("home")).let { home -> List(2) { closedOn(home) } }
        val own = create()
        bind(epic, own.id)

        whileOpen({ reopen(first, revision = 3) }) { bind(epic, defaultId) }
        assertThat(definitionOf(first)).isEqualTo(own.id)
        assertThat(problem { delete(own) }).isEqualTo("workflow.inUse" to 409)

        val other = create(draft("other"))
        bind(epic, other.id)
        val reopened =
            whileOpen({
                bind(epic, defaultId)
                delete(other)
            }) { reopen(second, "open", 3) }
        assertThat(reopened.definitionId).isEqualTo(defaultId)
    }

    @Test
    fun `deleting the bound definition waits for a ticket being reopened in it`() {
        val item = closedOn(create(draft("home")))
        val own = create()
        bind(epic, own.id)

        assertThat(whileOpen({ reopen(item, revision = 3) }) { problem { delete(own) } }).isEqualTo("workflow.inUse" to 409)
    }

    @Test
    fun `reopening and saving the bound definition, in both orders`() {
        val own = create()
        val (first, second) = List(2) { closedOn(own) }

        whileOpen({ reopen(first, revision = 3) }) { save(own, withReview()) }
        assertThat(state(first).version).isEqualTo(1)

        // Die neue Version zählt schon, auch für das Ziel: review ist jetzt gesperrt.
        val guarded =
            withReview().let { draft ->
                val (ask, others) = draft.transitions.partition { it.key.value == "ask" }
                draft.copy(transitions = others + ask.map { it.copy(condition = "hasRole('deputy')") })
            }
        val refused = whileOpen({ save(own, guarded, revision = 2) }) { refusal { reopen(second, "review", 3) } }
        assertThat(refused).isEqualTo("workflow.targetStatusInvalid" to 409)
        assertThat(reopen(second).let { it.key to it.version }).isEqualTo("doing" to 3)
    }

    @Test
    fun `reopening and a move, in both orders`() {
        val item = closedOn(create())
        val parent = item(phase)

        whileOpen({ reopen(item, revision = 3) }) { move(item, parent) }
        fire(item, "finish")
        whileOpen({ move(reload(item), null) }) { reopen(item, revision = 5) }

        assertThat(state(item).key to reload(item).parentId).isEqualTo("doing" to null)
    }

    @Test
    fun `a target counts by the condition as it is after waiting for the ticket`() {
        bind(epic, create(guarded().copy(transitions = guardedOnly("field.priority == 1"))).id)
        val item = newTicket(new = NewWorkItem(epic, "T", priority = 1))
        fire(item, "leave", 1)

        fun priority(value: Int) =
            reload(item).let { items.update(lead, project.id, it.number, it.revision, WorkItemChange(priority = Change.Set(value))) }

        assertThat(whileOpen({ priority(2) }) { refusal { reopen(item, "doing", 2) } }).isEqualTo("workflow.targetStatusInvalid" to 409)
        assertThat(whileOpen({ priority(1) }) { reopen(item, "doing", 2) }.key).isEqualTo("doing")
    }

    /** Nach doing nur mit [condition], nach done auch ohne. */
    private fun guardedOnly(condition: String) =
        listOf(step("leave", "open", "done"), step("enter", "open", "doing", condition), step("finish", "doing", "done"))

    /**
     * Die Migration hält das Feld und braucht bald das Ticket, das Binden hält den Typ und wartet auf das Feld, das Wiedereröffnen
     * wartet auf den Typ. Hielte es dabei schon das Ticket, wäre der Kreis geschlossen.
     */
    @Test
    fun `reopening, a binding and a migration do not deadlock`() {
        val field = boundField(FieldType.TEXT)
        bind(epic, create().id)
        val item = newTicket(new = NewWorkItem(epic, "T", fields = mapOf(field.id to json("\"5\""))))
        fire(item, "start")
        fire(item, "finish")
        val calls =
            listOf<() -> Any>(
                { run(field, FieldType.NUMBER) },
                { fields.bind(null, epic, field.id, false, null, 1) },
                { reopen(item, revision = 3) },
            )

        val results =
            Executors.newFixedThreadPool(calls.size).use { pool ->
                inTransaction {
                    lockCounter()
                    calls.mapIndexed { i, call -> pool.submit(Callable { runCatching(call) }).also { awaitWaiting(i + 1) } }
                }.map { it.get(30, TimeUnit.SECONDS) }
            }

        assertThat(results.map { it.exceptionOrNull() }).containsOnlyNulls()
        assertThat(state(item).key).isEqualTo("doing")
    }

    /** Hält die Migration auf, nachdem sie das Feld und bevor sie Tickets sperrt. */
    private fun lockCounter() =
        jdbc
            .sql("SELECT next_number FROM work_item_number_seq WHERE project_id = :id FOR UPDATE")
            .param("id", project.id)
            .query(Long::class.java)
            .single()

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
}
