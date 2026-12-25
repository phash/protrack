package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.project.ProjectException
import org.protrack.project.Projects
import org.protrack.project.SecuritySchemes
import org.protrack.testsupport.whileOpen
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import java.util.SplittableRandom
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Gleichzeitige Änderungen am Baum (Review Focus 1 und 2): erst Paare mit erzwungenem Warten auf die Sperre, dann je
 * [ROUNDS] Runden mit zufälligen Aufrufen in mehreren Threads.
 */
class WorkItemTreeConcurrencyIT : WorkItemTreeTestBase() {
    @Autowired lateinit var transactions: PlatformTransactionManager

    @Autowired lateinit var types: WorkItemTypes

    @Autowired lateinit var securitySchemes: SecuritySchemes

    @Autowired lateinit var projects: Projects

    @Autowired lateinit var comments: Comments

    @AfterEach
    fun treeIsValid() = assertTreeValid()

    private fun <T> whileOpen(
        first: () -> Unit,
        second: () -> T,
    ): T = whileOpen(transactions, jdbc, first, second)

    private fun setOwner(
        item: WorkItem,
        owner: Actor,
        revision: Long = item.revision,
    ) = items.update(lead, project.id, item.number, revision, WorkItemChange(ownerId = Change.Set(owner.id)))

    @Test
    fun `a level change waits for another one`() {
        val root = item(phase)
        val child = item(epic, root)

        val stale = whileOpen({ setLevel(root, 2) }) { failure { setLevel(root, 1) } }
        assertThat(stale).isEqualTo("workItem.revisionConflict" to 412)

        val result = whileOpen({ setLevel(root, 0, revision = 2) }) { setLevel(root, 1, revision = 3) }
        assertThat(result.revision).isEqualTo(4)
        assertThat(reload(child).securityLevelId).isEqualTo(level(1))
        assertThat(reload(child).revision).isEqualTo(4)
    }

    @Test
    fun `a move waits for a level change and takes the new level`() {
        val target = item(phase)
        val moved = item(epic)
        val child = item(story, moved, owner = guest)

        val result = whileOpen({ setLevel(target, 2) }) { move(moved, target) }

        assertThat(result.securityLevelId).isEqualTo(level(2))
        assertThat(reload(child).ownerId).isNull()
    }

    @Test
    fun `a level change waits for a move into and out of the tree`() {
        val root = item(phase)
        val leaving = item(epic, root)
        val left = item(story, leaving)
        val coming = item(epic)
        val came = item(story, coming)

        whileOpen({ move(leaving, null) }) { setLevel(root, 1) }
        assertThat(reload(left).securityLevelId).isEqualTo(level(0))

        whileOpen({ move(coming, root) }) { setLevel(root, 2, revision = 2) }
        assertThat(reload(came).securityLevelId).isEqualTo(level(2))
    }

    @Test
    fun `of two crossing moves the second is refused`() {
        val a = item(phase)
        val b = item(phase)

        val result = whileOpen({ move(a, b) }) { failure { move(b, a) } }

        assertThat(result).isEqualTo("workItem.moveIntoSubtree" to 409)
    }

    @Test
    fun `a cascade clears an owner set while it waited`() {
        val root = item(phase)
        val child = item(epic, root)

        whileOpen({ setOwner(child, guest) }) { setLevel(root, 1) }

        assertThat(reload(child)).isEqualTo(child.copy(securityLevelId = level(1), revision = 3))
        assertThat(history(child).map { Triple(it.field, it.old, it.new) }).containsExactly(
            Triple("owner", null, "${guest.id}"),
            Triple("security_level", "${level(0)}", "${level(1)}"),
            Triple("owner", "${guest.id}", null),
        )
    }

    @Test
    fun `an owner is checked against the level of a cascade it waited for`() {
        val root = item(phase)
        val child = item(epic, root)

        val result = whileOpen({ setLevel(root, 1) }) { failure { setOwner(child, guest, revision = 2) } }

        assertThat(result).isEqualTo("workItem.ownerCannotSee" to 409)
        assertThat(reload(child).ownerId).isNull()
    }

    @Test
    fun `creating a child waits for a level change`() {
        val root = item(phase)

        val child =
            whileOpen({ setLevel(root, 1) }) {
                items.create(member, project.id, NewWorkItem(epic, "Kind", parentNumber = root.number))
            }

        assertThat(child.securityLevelId).isEqualTo(level(1))
    }

    @Test
    fun `a level change waits for a child being created`() {
        val root = item(phase)
        var number = 0L

        whileOpen({ number = items.create(member, project.id, NewWorkItem(epic, "Kind", parentNumber = root.number)).number }) {
            setLevel(root, 1)
        }

        assertThat(items.find(lead, project.id, number).securityLevelId).isEqualTo(level(1))
    }

    @Test
    fun `a move waits for a change of its type and follows the new parent types`() {
        val target = item(phase)
        val moved = item(epic)
        val type = types.global().single { it.id == epic }
        val change = TypeChange(type.name, type.icon, type.capabilities, emptySet(), type.mayBeRoot)

        val result = whileOpen({ types.update(null, epic, change) }) { failure { move(moved, target) } }

        assertThat(result).isEqualTo("workItem.typeNotAllowedHere" to 409)
        assertThat(reload(moved)).isEqualTo(moved)
    }

    @Test
    fun `a level deleted meanwhile is unknown`() {
        val root = item(phase)
        val free = addFreeLevel()

        val result =
            whileOpen({ securitySchemes.deleteLevel(schemeId, free) }) {
                failure { items.setSecurityLevel(lead, project.id, root.number, root.revision, free) }
            }

        assertThat(result).isEqualTo("workItem.levelUnknown" to 400)
    }

    @Test
    fun `a level change against a change of the security scheme does not deadlock`() {
        val root = item(phase)
        val child = item(epic, root)

        val (level, scheme) = bothWaiting(child, { setLevel(root, 1) }, { changeScheme() })

        assertThat(level.getOrThrow().securityLevelId).isEqualTo(level(1))
        assertRefused(scheme, "project.hasWorkItems")
        assertThat(reload(child).securityLevelId).isEqualTo(level(1))
    }

    @Test
    fun `a move with a change of level against a change of the security scheme does not deadlock`() {
        val moved = item(epic)
        val child = item(story, moved)
        val target = item(phase, rank = 1)

        val (move, scheme) = bothWaiting(child, { move(moved, target) }, { changeScheme() })

        assertThat(move.getOrThrow().securityLevelId).isEqualTo(level(1))
        assertRefused(scheme, "project.hasWorkItems")
        assertThat(reload(child).securityLevelId).isEqualTo(level(1))
    }

    @Test
    fun `setting the current level against the deletion of this level does not deadlock`() {
        val free = addFreeLevel()
        val root = item(phase)
        val child = item(epic, root)
        val current = items.setSecurityLevel(lead, project.id, root.number, 1, free)

        val (level, deletion) =
            bothWaiting(
                child,
                { items.setSecurityLevel(lead, project.id, root.number, current.revision, free) },
                { securitySchemes.deleteLevel(schemeId, free) },
            )

        assertThat(level.getOrThrow()).isEqualTo(current)
        assertRefused(deletion, "level.inUse")
    }

    /**
     * Ein laufendes PATCH hält das Elternteil: Der Trigger hat den Rang des Kindes schon gelesen und wartet, bevor er den des
     * Elternteils liest. Rückten die Ränge dazwischen auf, hielte er das Kind für restriktiver.
     */
    @Test
    fun `creating a child holds the ranks against the deletion of a level`() {
        val free = addFreeLevel()
        val parent = item(phase, rank = 1)

        val (created, deletion) =
            bothWaiting(
                parent,
                { items.create(member, project.id, NewWorkItem(epic, "Kind", parentNumber = parent.number)) },
                { securitySchemes.deleteLevel(schemeId, free) },
                adminMayFinish = true,
            )

        assertThat(created.getOrThrow().securityLevelId).isEqualTo(level(1))
        assertThat(deletion.getOrThrow().levels.map { it.id }).isEqualTo(schemeLevels)
    }

    @Test
    fun `a move holds the ranks against the deletion of a level`() {
        val free = addFreeLevel()
        val target = item(phase, rank = 1)
        val moved = item(epic)

        val (move, deletion) =
            bothWaiting(target, { move(moved, target) }, { securitySchemes.deleteLevel(schemeId, free) }, adminMayFinish = true)

        assertThat(move.getOrThrow().securityLevelId).isEqualTo(level(1))
        assertThat(deletion.getOrThrow().levels.map { it.id }).isEqualTo(schemeLevels)
    }

    @Test
    fun `creating a ticket locks the scheme that a change left behind`() {
        otherScheme
        // Mit Zähler wartet das Anlegen erst an der Projektzeile, also mit dem alten Schema in der Hand.
        jdbc.sql("INSERT INTO work_item_number_seq (project_id) VALUES (:id)").param("id", project.id).update()

        val (item, free) =
            whileOpen({ changeScheme() }) {
                TransactionTemplate(transactions).execute {
                    items.create(lead, project.id, NewWorkItem(phase, "Oben")) to unlockedSchemes()
                }
            }

        val expected =
            jdbc
                .sql("SELECT id FROM security_level WHERE project_id = :id AND scheme_level_id = :level")
                .param("id", project.id)
                .param("level", otherScheme.levelIds[0])
                .query(UUID::class.java)
                .single()
        assertThat(item.securityLevelId).isEqualTo(expected)
        assertThat(free).doesNotContain(otherScheme.id)
    }

    /** Schemata, die eine andere Transaktion jetzt ohne Warten ändern könnte. */
    private fun unlockedSchemes(): List<UUID> =
        TransactionTemplate(transactions)
            .apply { propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW }
            .execute {
                jdbc
                    .sql("SELECT id FROM security_scheme FOR UPDATE SKIP LOCKED")
                    .query { rs, _ -> rs.getObject("id", UUID::class.java) }
                    .list()
            }

    /** Stufe ohne Freigabe, damit sie sich ohne Arbeitspaket löschen lässt. */
    private fun addFreeLevel(): UUID {
        val levels = securitySchemes.addLevel(schemeId, "free", "Frei", schemeLevels[0]).levels
        return levels.single { it.key == "free" }.id
    }

    private val otherScheme by lazy { data.securityScheme("other", listOf("x", "y")) }

    private fun changeScheme() = projects.assignSecurityScheme(project.id, otherScheme.id, otherScheme.levelIds[0])

    private fun assertRefused(
        result: Result<*>,
        key: String,
    ) = assertThat(result.exceptionOrNull()).isInstanceOfSatisfying(ProjectException::class.java) {
        assertThat(it.key to it.status).isEqualTo(key to 409)
    }

    /**
     * Hält die Zeile von [child], bis erst [tree] und dann auch [admin] auf eine Sperre warten: [tree] hat dann alle Sperren,
     * die es vor dieser Zeile nimmt, und [admin] trifft auf sie. Danach läuft beides zu Ende. Mit [adminMayFinish] darf
     * [admin] auch schon fertig sein, statt zu warten; ob das schadet, zeigt dann das Ergebnis von [tree].
     */
    private fun <A, B> bothWaiting(
        child: WorkItem,
        tree: () -> A,
        admin: () -> B,
        adminMayFinish: Boolean = false,
    ): Pair<Result<A>, Result<B>> {
        otherScheme
        return Executors.newFixedThreadPool(2).use { pool ->
            val (first, second) =
                TransactionTemplate(transactions).execute {
                    jdbc
                        .sql("SELECT id FROM work_item WHERE id = :id FOR UPDATE")
                        .param("id", child.id)
                        .query()
                        .singleRow()
                    val first = pool.submit(Callable { runCatching(tree) })
                    awaitWaiting(1)
                    val second = pool.submit(Callable { runCatching(admin) })
                    awaitWaiting(2) { adminMayFinish && second.isDone }
                    first to second
                }!!
            first.get(30, TimeUnit.SECONDS) to second.get(30, TimeUnit.SECONDS)
        }
    }

    /** Wartet, bis [backends] andere Transaktionen unmittelbar oder über eine andere auf diese hier warten oder [done] gilt. */
    private fun awaitWaiting(
        backends: Int,
        done: () -> Boolean = { false },
    ) {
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
            if (waiting >= backends || done()) return
            assertThat(System.nanoTime()).`as`("$backends Transaktionen warten auf eine Sperre").isLessThan(deadline)
            Thread.sleep(20)
        }
    }

    /** Alle Schreiber zugleich: Die Reihenfolge der Sperren gilt auch gegen Anlegen, Ändern, Kommentare, Typen und Schemata. */
    @Test
    fun `random tree changes against every other writer`() {
        otherScheme
        val type = types.global().single { it.id == epic }
        var free = addFreeLevel()
        rounds { r ->
            val root = item(phase)
            val other = item(phase, rank = r.nextInt(3))
            val branch = grow(root)
            val targets = listOf(root, other, null)
            listOf(
                { retrying(root) { items.setSecurityLevel(lead, project.id, root.number, it, (schemeLevels + free)[r.nextInt(4)]) } },
                { retrying(branch) { move(branch, targets[r.nextInt(3)], revision = it) } },
                {
                    retrying(branch) { setOwner(branch, editor, revision = it) }
                    retrying(branch) { items.create(lead, project.id, NewWorkItem(story, "Kind", parentNumber = branch.number)) }
                    retrying(root) { items.create(lead, project.id, NewWorkItem(epic, "Oben")) }
                },
                { retrying(branch) { comments.add(lead, project.id, branch.number, "Text") } },
                { types.update(null, epic, TypeChange("Epic ${r.nextInt(100)}", type.icon, type.capabilities, type.parentTypeIds, true)) },
                {
                    refusable { changeScheme() }
                    refusable {
                        securitySchemes.deleteLevel(schemeId, free)
                        free = addFreeLevel()
                    }
                },
            )
        }
    }

    private fun refusable(call: () -> Unit) {
        try {
            call()
        } catch (e: ProjectException) {
            assertThat(e.status).isEqualTo(409)
        }
    }

    @Test
    fun `random level changes in the same tree`() =
        rounds { r ->
            val root = item(phase)
            grow(root)
            listOf(1, 2).map { { retrying(root) { setLevel(root, r.nextInt(3), revision = it) } } }
        }

    @Test
    fun `random level changes against moves`() =
        rounds { r ->
            val root = item(phase)
            val other = item(phase, rank = r.nextInt(3))
            val branch = grow(root)
            val targets = listOf(root, other, null)
            listOf(
                { retrying(root) { setLevel(root, r.nextInt(3), revision = it) } },
                { retrying(branch) { move(branch, targets[r.nextInt(3)], revision = it) } },
            )
        }

    @Test
    fun `random crossing moves`() =
        rounds { r ->
            val a = item(phase, rank = r.nextInt(3))
            val b = item(phase, rank = r.nextInt(3))
            grow(a)
            grow(b)
            listOf(
                { retrying(a) { move(a, b.takeIf { r.nextInt(3) > 0 }, revision = it) } },
                { retrying(b) { move(b, a.takeIf { r.nextInt(3) > 0 }, revision = it) } },
            )
        }

    @Test
    fun `random cascades against new owners`() =
        rounds { r ->
            val root = item(phase)
            val branch = grow(root)
            val owners = listOf(guest, member, editor)
            listOf(
                { retrying(root) { setLevel(root, r.nextInt(3), revision = it) } },
                { retrying(branch) { setOwner(branch, owners[r.nextInt(3)], revision = it) } },
            )
        }

    @Test
    fun `random children against level changes`() =
        rounds { r ->
            val root = item(phase)
            val branch = grow(root)
            listOf(
                { retrying(root) { setLevel(root, r.nextInt(3), revision = it) } },
                { retrying(branch) { items.create(lead, project.id, NewWorkItem(story, "Kind", parentNumber = branch.number)) } },
            )
        }

    /** Hängt einen Ast mit Verantwortlichen unter [root]; liefert seinen obersten Knoten. */
    private fun grow(root: WorkItem): WorkItem {
        val branch = item(epic, root, owner = member.takeIf { root.securityLevelId != level(2) })
        item(subtask, item(story, branch), owner = editor)
        item(story, branch, owner = guest.takeIf { root.securityLevelId == level(0) })
        return branch
    }

    /** Wiederholt [call] mit der aktuellen Revision, solange die andere Seite dazwischenkommt. */
    private fun retrying(
        item: WorkItem,
        call: (Long) -> Unit,
    ) {
        repeat(5) {
            if (failure { call(reload(item).revision) } != "workItem.revisionConflict" to 412) return
        }
    }

    /**
     * Je Runde ein neuer Baum aus [setup] und ein Thread je Aufruf, der ihn je [CALLS]-mal wiederholt. Erlaubt sind Erfolg
     * und [WorkItemException]; alles andere, auch eine Verklemmung, lässt den Test scheitern.
     */
    private fun rounds(setup: (SplittableRandom) -> List<() -> Unit>) {
        Executors.newCachedThreadPool().use { pool ->
            repeat(ROUNDS) { round ->
                // Beide Threads ziehen aus derselben Quelle; dass sie dabei gleiche Werte bekommen können, schadet nicht.
                val calls = setup(SplittableRandom(round.toLong()))
                assertTreeValid()
                val barrier = CyclicBarrier(calls.size)
                calls
                    .map { call ->
                        pool.submit(
                            Callable {
                                barrier.await(10, TimeUnit.SECONDS)
                                repeat(CALLS) { call() }
                            },
                        )
                    }.forEach { it.get(30, TimeUnit.SECONDS) }
                assertTreeValid()
            }
        }
    }

    private companion object {
        const val ROUNDS = 20
        const val CALLS = 10
    }
}
