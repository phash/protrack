package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.TestData.Companion.DEFAULT_WORKFLOW
import org.protrack.testsupport.whileOpen
import org.protrack.workitem.FieldType
import org.protrack.workitem.TypeDraft
import org.protrack.workitem.WorkItemTypes
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Sperren aus Spec S1-3, 7.3. [whileOpen] schreibt die erste Transaktion erst fest, wenn die zweite nachweislich auf sie wartet, und
 * scheitert, wenn sie es nicht tut; kein Test hängt an Zeiten.
 */
class WorkflowsConcurrencyIT : WorkflowsTestBase() {
    @Autowired lateinit var types: WorkItemTypes

    private val conflict = "workflow.revisionConflict" to 412
    private val inUse = "workflow.inUse" to 409
    private val notFound = "workflow.notFound" to 404

    private fun <T> whileOpen(
        first: () -> Unit,
        second: () -> T,
    ): T = whileOpen(transactions, jdbc, first, second)

    /** Sperrt den Typ wie das Anlegen eines Tickets. */
    private fun holdType(typeId: UUID) {
        jdbc
            .sql("SELECT id FROM work_item_type WHERE id = :id FOR SHARE")
            .param("id", typeId)
            .query(UUID::class.java)
            .single()
    }

    /** Anlegen eines Tickets, wie es ab Task 3 abläuft: Typ, Bindung, Definition, Ticket mit Ablauf. */
    private fun start(typeId: UUID): UUID {
        holdType(typeId)
        return ticketOn(workflows.modelFor(project.id, typeId), typeId)
    }

    private fun definitionOf(ticket: UUID) =
        jdbc
            .sql(
                "SELECT v.definition_id FROM work_item_workflow w JOIN workflow_definition_version v ON v.id = w.definition_version_id " +
                    "WHERE w.work_item_id = :id",
            ).param("id", ticket)
            .query(UUID::class.java)
            .single()

    @Test
    fun `of two saves the second is stale and adds no version`() {
        val own = create()

        assertThat(whileOpen({ save(own, withReview()) }) { problem { save(own, draft(null, name = "Zwei")) } }).isEqualTo(conflict)

        val stored = workflows.find(project.id, own.id, withUsage = false)
        assertThat(Triple(stored.version, stored.name, stored.revision)).isEqualTo(Triple(2, "Eigener", 2L))
    }

    @Test
    fun `saving and deleting, in both orders`() {
        val first = create()
        assertThat(whileOpen({ save(first, withReview()) }) { problem { delete(first) } }).isNull()
        val second = create()
        assertThat(whileOpen({ delete(second) }) { problem { save(second, withReview()) } }).isEqualTo(notFound)

        assertThat(workflows.usableIn(project.id, withUsage = true).map { it.key }).containsExactly("simple")
    }

    @Test
    fun `binding and deleting the definition, in both orders`() {
        val own = create()
        assertThat(whileOpen({ bind(epic, own.id) }) { problem { delete(own) } }).isEqualTo(inUse)
        workflows.unbind(lead, project.id, epic)

        assertThat(whileOpen({ delete(own) }) { problem { bind(epic, own.id) } }).isEqualTo(notFound)

        assertThat(count("workflow_binding")).isZero()
    }

    @Test
    fun `a definition can go as soon as its last binding is gone`() {
        val own = create()
        bind(epic, own.id)

        assertThat(whileOpen({ workflows.unbind(lead, project.id, epic) }) { problem { delete(own) } }).isNull()

        assertThat(count("workflow_definition")).isEqualTo(1)
    }

    @Test
    fun `binding and deleting the type, in both orders`() {
        val (first, second) = data.type("first") to data.type("second")
        val own = create()

        assertThat(whileOpen({ bind(first, own.id) }) { failure { types.delete(null, first) } }).isNull()
        assertThat(whileOpen({ types.delete(null, second) }) { failure { bind(second, own.id) } }).isEqualTo("type.notFound" to 404)

        assertThat(types.global().map { it.id }).doesNotContain(first, second)
        assertThat(count("workflow_binding")).isZero()
    }

    /** Der Zuhörer sperrt keine Definition: Hielte jemand sie und wartete auf den Typ, wäre sonst der Kreis geschlossen. */
    @Test
    fun `deleting a type does not wait for the definition`() {
        val type = data.type("free")
        val own = create()
        bind(type, own.id)

        inTransaction {
            lockDefinition(own.id)
            elsewhere { failure { types.delete(null, type) } ?: "deleted" }
        }

        assertThat(count("workflow_binding")).isZero()
    }

    /** Läuft in einem anderen Thread, also in eigener Transaktion, und scheitert, wenn [block] auf diese hier wartet. */
    private fun <T : Any> elsewhere(block: () -> T): T {
        val pool = Executors.newSingleThreadExecutor()
        try {
            return pool.submit(Callable(block)).get(20, TimeUnit.SECONDS)
        } finally {
            // Nicht close(): Es wartete auf den anderen Thread, der im Fehlerfall auf diese Transaktion wartet.
            pool.shutdown()
        }
    }

    private fun lockDefinition(id: UUID) =
        jdbc
            .sql("SELECT id FROM workflow_definition WHERE id = :id FOR UPDATE NOWAIT")
            .param("id", id)
            .query(UUID::class.java)
            .single()

    @Test
    fun `two bindings of the same type follow each other`() {
        val own = create()
        val other = create(draft("other"))

        whileOpen({ bind(epic, own.id) }) { bind(epic, other.id) }
        assertThat(effective(epic).definitionId).isEqualTo(other.id)
        whileOpen({ bind(story, own.id) }) { bind(story, defaultId, null) }

        assertThat(effective(story).definitionId).isEqualTo(own.id)
        assertThat(count("workflow_binding")).isEqualTo(3)
    }

    @Test
    fun `binding a workflow and a field to the same type, in both orders`() {
        val own = create()
        val field = boundField(FieldType.TEXT)

        whileOpen({ bind(story, own.id) }) { fields.bind(null, story, field.id, false, null, 0) }
        whileOpen({ fields.unbind(null, story, field.id) }) { workflows.unbind(lead, project.id, story) }

        assertThat(fields.bindings(null, story)).isEmpty()
        assertThat(count("workflow_binding")).isZero()
    }

    /**
     * Die Migration hält das Feld, das Binden des Felds den Typ und wartet auf sie, das Binden des Workflows wartet auf den Typ. Es darf
     * die Definition dann noch nicht halten, sonst schlösse ein Ticket, das auf sie wartet, den Kreis über die Zählerzeile.
     */
    @Test
    fun `whoever waits for the type holds no definition yet`() {
        val own = create()
        val field = boundField(FieldType.TEXT)
        Executors.newFixedThreadPool(2).use { pool ->
            val futures =
                inTransaction {
                    run(field, FieldType.NUMBER)
                    val bindField = pool.submit(Callable { fields.bind(null, epic, field.id, false, null, 0) })
                    awaitWaiting(1)
                    val bindWorkflow = pool.submit(Callable { bind(epic, own.id) })
                    awaitWaiting(2)
                    lockDefinition(own.id)
                    listOf(bindField, bindWorkflow)
                }
            futures.forEach { it.get(30, TimeUnit.SECONDS) }
        }

        assertThat(effective(epic).definitionId).isEqualTo(own.id)
        assertThat(current(field).dataType).isEqualTo(FieldType.NUMBER)
    }

    @Test
    fun `whoever waits to unbind holds no definition yet`() {
        val own = create()
        bind(epic, own.id)
        Executors.newSingleThreadExecutor().use { pool ->
            val unbind =
                inTransaction {
                    holdType(epic)
                    pool.submit(Callable { workflows.unbind(lead, project.id, epic) }).also {
                        awaitWaiting(1)
                        lockDefinition(own.id)
                    }
                }
            unbind.get(30, TimeUnit.SECONDS)
        }

        assertThat(count("workflow_binding")).isZero()
    }

    @Test
    fun `a key is taken once, global against project, in both orders`() {
        val taken = "workflow.keyTaken" to 409

        assertThat(whileOpen({ create(draft("first")) }) { problem { create(draft("first"), scope = null) } }).isEqualTo(taken)
        assertThat(whileOpen({ create(draft("second"), scope = null) }) { problem { create(draft("second")) } }).isEqualTo(taken)

        assertThat(workflows.usableIn(project.id, withUsage = true).map { it.key }).containsExactly("first", "second", "simple")
    }

    @Test
    fun `a new version and a new ticket, in both orders`() {
        val own = create()
        bind(epic, own.id)
        var early: UUID? = null

        val v2 = whileOpen({ early = start(epic) }) { save(own, withReview()) }
        val late = whileOpen({ save(v2, draft(null)) }) { inTransaction { start(epic) } }

        val versions =
            jdbc
                .sql(
                    "SELECT w.work_item_id, v.version FROM work_item_workflow w JOIN workflow_definition_version v " +
                        "ON v.id = w.definition_version_id",
                ).query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getInt(2) }
                .list()
        assertThat(versions).containsExactlyInAnyOrder(early!! to 1, late to 3)
    }

    /** Umbinden und Löschen der alten Definition gegen ein Ticket, das die alte Bindung schon gelesen hat. */
    @Test
    fun `a ticket being created keeps its definition alive`() {
        val own = create()
        bind(epic, own.id)
        var ticket: UUID? = null

        whileOpen({ ticket = start(epic) }) { bind(epic, defaultId) }
        assertThat(definitionOf(ticket!!)).isEqualTo(own.id)
        assertThat(problem { delete(own) }).isEqualTo(inUse)

        val other = create(draft("other"))
        bind(story, other.id)
        assertThat(whileOpen({ start(story) }) { problem { delete(other) } }).isEqualTo(inUse)
    }

    @Test
    fun `a ticket waits for the new binding and then follows it`() {
        val own = create()
        bind(epic, own.id)

        val ticket =
            whileOpen({
                bind(epic, defaultId)
                delete(own)
            }) { inTransaction { start(epic) } }

        assertThat(definitionOf(ticket)).isEqualTo(DEFAULT_WORKFLOW.definitionId)
    }

    @Test
    fun `rights lost while waiting count`() {
        val own = create()
        val forbidden = "auth.forbidden" to 403

        val saved = whileOpen({ save(own, withReview()).also { revokeDeploy() } }) { problem { save(own, draft(null)) } }
        assertThat(saved).isEqualTo(forbidden)
        grant("lead")
        assertThat(whileOpen({ save(own, draft(null), 2).also { revokeDeploy() } }) { problem { delete(own) } }).isEqualTo(forbidden)
        grant("lead")
        assertThat(whileOpen({ bind(epic, own.id).also { revokeDeploy() } }) { problem { bind(epic, defaultId) } }).isEqualTo(forbidden)
        grant("lead")
        val unbound = whileOpen({ bind(epic, own.id).also { revokeDeploy() } }) { problem { workflows.unbind(lead, project.id, epic) } }
        assertThat(unbound).isEqualTo(forbidden)
        grant("lead")
        assertThat(whileOpen({ create(draft("one")).also { revokeDeploy() } }) { problem { create(draft("two")) } }).isEqualTo(forbidden)

        assertThat(effective(epic).definitionId).isEqualTo(own.id)
    }

    /** Sonst verriete die Wartezeit, dass es die Definition gibt. */
    @Test
    fun `binding a definition of another project does not wait for it`() {
        val foreign = create(scope = secondProject().id)

        val result =
            inTransaction {
                lockDefinition(foreign.id)
                elsewhere { problem { bind(epic, foreign.id) } ?: "bound" }
            }

        assertThat(result).isEqualTo(notFound)
    }

    @Test
    fun `creating a type does not wait for a binding`() {
        val own = create()
        inTransaction {
            bind(epic, own.id)
            val new = TypeDraft("new", "Neu", "flag", emptySet(), emptySet(), true)
            elsewhere { types.create(null, new) }
        }
        assertThat(types.global().map { it.key }).contains("new")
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
}
