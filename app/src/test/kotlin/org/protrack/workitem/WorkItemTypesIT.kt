package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.testsupport.FreshDatabase
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class WorkItemTypesIT : PostgresTestBase() {
    @Autowired lateinit var types: WorkItemTypes

    @Autowired lateinit var transactions: PlatformTransactionManager

    private fun failure(block: () -> Unit) = catchThrowableOfType(WorkItemException::class.java) { block() }.let { it.key to it.status }

    private fun draft(
        key: String,
        capabilities: Set<Capability> = emptySet(),
        parents: Set<UUID> = emptySet(),
        mayBeRoot: Boolean = Capability.SUBITEM !in capabilities,
        icon: String = "flag",
    ) = TypeDraft(key, "Name $key", icon, capabilities, parents, mayBeRoot)

    private fun WorkItemType.asChange() = TypeChange(name, icon, capabilities, parentTypeIds, mayBeRoot)

    private fun project(key: String) = data.projectWithLevels(key)

    /** Fester Typ wie aus den Startdaten; die Testbasis leert diese. */
    private fun fixedType(
        key: String,
        parents: Set<UUID> = emptySet(),
    ): WorkItemType {
        val id = data.type(key, setOf("estimable"), parents)
        jdbc.sql("UPDATE work_item_type SET is_fixed = true WHERE id = :id").param("id", id).update()
        return types.global().single { it.id == id }
    }

    @Test
    fun `create returns the type as it is stored`() {
        val project = project("AA").id
        val parent = types.create(null, draft("container-type", setOf(Capability.CONTAINER)))
        val global =
            types.create(
                null,
                draft("risk", setOf(Capability.ESTIMABLE, Capability.SPRINTABLE), setOf(parent.id), icon = "shield"),
            )
        val own = types.create(project, draft("audit", setOf(Capability.SUBITEM), setOf(parent.id, global.id)))

        assertThat(global)
            .isEqualTo(
                WorkItemType(
                    id = global.id,
                    key = "risk",
                    name = "Name risk",
                    icon = "shield",
                    projectId = null,
                    isFixed = false,
                    mayBeRoot = true,
                    capabilities = setOf(Capability.ESTIMABLE, Capability.SPRINTABLE),
                    parentTypeIds = setOf(parent.id),
                    inUse = false,
                ),
            )
        assertThat(own.projectId).isEqualTo(project)
        assertThat(own.mayBeRoot).isFalse()
        assertThat(types.global()).containsExactly(parent, global)
        assertThat(types.usableIn(project)).containsExactly(own, parent, global)
    }

    @Test
    fun `all capabilities are stored and read by key`() {
        val capabilities = Capability.entries.toSet() - Capability.MILESTONE
        assertThat(types.create(null, draft("most", capabilities)).capabilities).isEqualTo(capabilities)
        assertThat(types.create(null, draft("stone", setOf(Capability.MILESTONE))).capabilities).containsExactly(Capability.MILESTONE)
        assertThat(Capability.entries.map { Capability.fromKey(it.key) }).isEqualTo(Capability.entries)
        assertThat(Capability.fromKey("Container")).isNull()
    }

    @Test
    fun `key rule`() {
        listOf("", "a", "A1", "1a", "a_b", "work_package", "a b", "ab\n", "a".repeat(33)).forEach { key ->
            assertThat(failure { types.create(null, draft(key)) }).`as`(key).isEqualTo("type.keyInvalid" to 400)
        }
        assertThat(types.create(null, draft("a".repeat(32))).key).hasSize(32)
    }

    @Test
    fun `icon must be known, the icons of the fixed types are`() {
        assertThat(failure { types.create(null, draft("risk", icon = "rocket")) }).isEqualTo("type.iconUnknown" to 400)
        val type = types.create(null, draft("risk"))
        assertThat(failure { types.update(null, type.id, type.asChange().copy(icon = "")) }).isEqualTo("type.iconUnknown" to 400)

        FreshDatabase.use(jdbc, postgres) { db ->
            db.migrate()
            val seeded =
                db.jdbc
                    .sql("SELECT icon FROM work_item_type")
                    .query(String::class.java)
                    .list()
            assertThat(seeded).hasSize(8)
            assertThat(WorkItemTypes.ICONS).containsAll(seeded)
        }
    }

    @Test
    fun `conflicting capabilities are refused on create and update`() {
        val conflict = "type.capabilitiesConflict" to 400
        assertThat(failure { types.create(null, draft("sub", setOf(Capability.SUBITEM), mayBeRoot = true)) }).isEqualTo(conflict)
        assertThat(failure { types.create(null, draft("both", setOf(Capability.MILESTONE, Capability.CONTAINER))) }).isEqualTo(conflict)

        val type = types.create(null, draft("free"))
        val change = type.asChange()
        assertThat(failure { types.update(null, type.id, change.copy(capabilities = setOf(Capability.SUBITEM))) }).isEqualTo(conflict)
        assertThat(
            failure { types.update(null, type.id, change.copy(capabilities = setOf(Capability.MILESTONE, Capability.CONTAINER))) },
        ).isEqualTo(conflict)
        assertThat(types.global()).containsExactly(type)
    }

    @Test
    fun `a key is taken within its scope and across global and project types`() {
        val a = project("AA").id
        val b = project("BB").id
        val taken = "type.keyTaken" to 409
        types.create(null, draft("global"))
        types.create(a, draft("own"))

        assertThat(failure { types.create(null, draft("global")) }).isEqualTo(taken)
        assertThat(failure { types.create(a, draft("own")) }).isEqualTo(taken)
        assertThat(failure { types.create(a, draft("global")) }).isEqualTo(taken)
        assertThat(failure { types.create(null, draft("own")) }).isEqualTo(taken)
        assertThat(types.create(b, draft("own")).projectId).isEqualTo(b)
    }

    @Test
    fun `global and project type with the same key in two transactions`() {
        val project = project("AA").id
        listOf<Pair<UUID?, UUID?>>(null to project, project to null).forEachIndexed { index, (first, second) ->
            val key = "risk-$index"
            val error =
                whileOpen({ types.create(first, draft(key)) }) {
                    failure { types.create(second, draft(key)) }
                }
            assertThat(error).isEqualTo("type.keyTaken" to 409)
            assertThat(types.usableIn(project).single { it.key == key }.projectId).isEqualTo(first)
        }
    }

    @Test
    fun `a project type exists only in its project`() {
        val a = project("AA").id
        val b = project("BB").id
        val type = types.create(a, draft("own"))
        val notFound = "type.notFound" to 404

        assertThat(types.usableIn(a)).containsExactly(type)
        assertThat(types.usableIn(b)).isEmpty()
        assertThat(types.global()).isEmpty()
        listOf(b, null).forEach { scope ->
            assertThat(failure { types.update(scope, type.id, type.asChange()) }).isEqualTo(notFound)
            assertThat(failure { types.delete(scope, type.id) }).isEqualTo(notFound)
        }
        assertThat(failure { types.delete(a, UUID.randomUUID()) }).isEqualTo(notFound)
    }

    @Test
    fun `a global type cannot be changed through a project`() {
        val a = project("AA").id
        val type = types.create(null, draft("global"))
        assertThat(failure { types.update(a, type.id, type.asChange()) }).isEqualTo("type.notFound" to 404)
        assertThat(failure { types.delete(a, type.id) }).isEqualTo("type.notFound" to 404)
    }

    @Test
    fun `parents come from the global types and the own project`() {
        val a = project("AA").id
        val b = project("BB").id
        val global = types.create(null, draft("global"))
        val ofA = types.create(a, draft("of-a"))
        val ofB = types.create(b, draft("of-b"))
        val invalid = "type.parentInvalid" to 400

        assertThat(
            types.create(a, draft("child", parents = setOf(global.id, ofA.id))).parentTypeIds,
        ).containsExactlyInAnyOrder(global.id, ofA.id)
        assertThat(failure { types.create(a, draft("other", parents = setOf(global.id, ofB.id))) }).isEqualTo(invalid)
        assertThat(failure { types.create(null, draft("other", parents = setOf(ofA.id))) }).isEqualTo(invalid)
        assertThat(failure { types.create(null, draft("other", parents = setOf(UUID.randomUUID()))) }).isEqualTo(invalid)
        assertThat(failure { types.update(a, ofA.id, ofA.asChange().copy(parentTypeIds = setOf(ofB.id))) }).isEqualTo(invalid)
        assertThat(failure { types.update(null, global.id, global.asChange().copy(parentTypeIds = setOf(ofA.id))) }).isEqualTo(invalid)
        assertThat(types.usableIn(a).map { it.key }).containsExactly("child", "global", "of-a")
    }

    @Test
    fun `a fixed type changes only name and icon and cannot be deleted`() {
        val parent = types.create(null, draft("parent"))
        val fixed = fixedType("task", setOf(parent.id))
        val change = fixed.asChange()
        val refused = "type.fixed" to 409

        assertThat(failure { types.update(null, fixed.id, change.copy(capabilities = emptySet())) }).isEqualTo(refused)
        assertThat(failure { types.update(null, fixed.id, change.copy(parentTypeIds = emptySet())) }).isEqualTo(refused)
        assertThat(failure { types.update(null, fixed.id, change.copy(mayBeRoot = false)) }).isEqualTo(refused)
        assertThat(failure { types.delete(null, fixed.id) }).isEqualTo(refused)
        assertThat(types.global()).containsExactly(parent, fixed)

        val renamed = types.update(null, fixed.id, change.copy(name = "Aufgabe", icon = "star"))
        assertThat(renamed).isEqualTo(fixed.copy(name = "Aufgabe", icon = "star"))
    }

    @Test
    fun `a free type without items changes everything but its key`() {
        val project = project("AA").id
        val parent = types.create(null, draft("parent"))
        val type = types.create(project, draft("own", setOf(Capability.CONTAINER)))

        val changed =
            types.update(project, type.id, TypeChange("Neu", "gear", setOf(Capability.SUBITEM), setOf(parent.id, type.id), false))

        assertThat(changed)
            .isEqualTo(
                type.copy(
                    name = "Neu",
                    icon = "gear",
                    capabilities = setOf(Capability.SUBITEM),
                    parentTypeIds = setOf(parent.id, type.id),
                    mayBeRoot = false,
                ),
            )
        assertThat(types.usableIn(project)).containsExactly(changed, parent)
    }

    @Test
    fun `a used type keeps its capabilities, everything else stays changeable`() {
        val project = project("AA")
        val parent = types.create(null, draft("parent"))
        val type = types.create(null, draft("used", setOf(Capability.ESTIMABLE), setOf(parent.id)))
        val item = data.workItem(project.id, type.id, project.securityLevelIds.first())
        val change = type.asChange()
        val inUse = "type.inUse" to 409

        assertThat(types.global().associate { it.key to it.inUse }).isEqualTo(mapOf("parent" to false, "used" to true))
        assertThat(failure { types.update(null, type.id, change.copy(capabilities = emptySet())) }).isEqualTo(inUse)
        assertThat(failure { types.delete(null, type.id) }).isEqualTo(inUse)

        val changed = types.update(null, type.id, change.copy(name = "Neu", icon = "gear", parentTypeIds = emptySet(), mayBeRoot = false))
        assertThat(changed)
            .isEqualTo(type.copy(name = "Neu", icon = "gear", parentTypeIds = emptySet(), mayBeRoot = false, inUse = true))
        assertThat(
            jdbc
                .sql("SELECT type_id FROM work_item WHERE id = :id")
                .param("id", item)
                .query(UUID::class.java)
                .single(),
        ).isEqualTo(type.id)
    }

    @Test
    fun `delete is refused while another type names it as parent`() {
        val project = project("AA").id
        val parent = types.create(null, draft("parent"))
        val child = types.create(project, draft("child", parents = setOf(parent.id)))

        assertThat(failure { types.delete(null, parent.id) }).isEqualTo("type.usedAsParent" to 409)
        types.delete(project, child.id)
        types.delete(null, parent.id)
        assertThat(types.usableIn(project)).isEmpty()
    }

    @Test
    fun `a type that names only itself as parent can be deleted`() {
        val type = types.create(null, draft("nested"))
        types.update(null, type.id, type.asChange().copy(parentTypeIds = setOf(type.id)))
        types.delete(null, type.id)
        assertThat(types.global()).isEmpty()
    }

    /** Anlegen eines Arbeitspakets sperrt die Typzeile `FOR SHARE` (Task 4); Ändern und Löschen warten darauf. */
    @Test
    fun `capability change and delete wait for an item being created`() {
        val project = project("AA")
        listOf<(WorkItemType) -> Unit>(
            { types.update(null, it.id, it.asChange().copy(capabilities = setOf(Capability.CONTAINER))) },
            { types.delete(null, it.id) },
        ).forEachIndexed { index, action ->
            val type = types.create(null, draft("type-$index"))
            val error =
                whileOpen({
                    jdbc
                        .sql("SELECT id FROM work_item_type WHERE id = :id FOR SHARE")
                        .param("id", type.id)
                        .query(UUID::class.java)
                        .single()
                    data.workItem(project.id, type.id, project.securityLevelIds.first())
                }) { failure { action(type) } }
            assertThat(error).isEqualTo("type.inUse" to 409)
            assertThat(types.global().single { it.id == type.id }).isEqualTo(type.copy(inUse = true))
        }
    }

    @Test
    fun `two types naming each other as parent at the same time do not deadlock`() {
        val a = types.create(null, draft("aa"))
        val b = types.create(null, draft("bb"))
        whileOpen({ types.update(null, a.id, a.asChange().copy(name = "Neu")) }) {
            types.update(null, b.id, b.asChange().copy(parentTypeIds = setOf(a.id)))
        }
        repeat(20) { round ->
            val name = "Runde $round"
            Executors.newFixedThreadPool(2).use { pool ->
                pool
                    .invokeAll(
                        listOf(
                            Callable { types.update(null, a.id, a.asChange().copy(name = name, parentTypeIds = setOf(b.id))) },
                            Callable { types.update(null, b.id, b.asChange().copy(name = name, parentTypeIds = setOf(a.id))) },
                        ),
                    ).forEach { it.get(30, TimeUnit.SECONDS) }
            }
        }
        assertThat(types.global().associate { it.key to it.parentTypeIds }).isEqualTo(mapOf("aa" to setOf(b.id), "bb" to setOf(a.id)))
    }

    /**
     * Führt [first] in einer Transaktion aus, startet [second] in einem anderen Thread und schreibt die erste erst fest, wenn
     * die zweite nachweislich auf eine Sperre wartet. Wartet sie nicht, scheitert der Test.
     */
    private fun <T> whileOpen(
        first: () -> Unit,
        second: () -> T,
    ): T =
        Executors.newSingleThreadExecutor().use { pool ->
            val waiting =
                TransactionTemplate(transactions).execute {
                    first()
                    val future = pool.submit(Callable { second() })
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
                    while (!someoneWaitsForMe()) {
                        assertThat(System.nanoTime()).`as`("zweite Transaktion wartet auf eine Sperre").isLessThan(deadline)
                        Thread.sleep(20)
                    }
                    future
                }!!
            waiting.get(30, TimeUnit.SECONDS)
        }

    private fun someoneWaitsForMe() =
        jdbc
            .sql("SELECT EXISTS (SELECT 1 FROM pg_locks l WHERE NOT l.granted AND pg_backend_pid() = ANY (pg_blocking_pids(l.pid)))")
            .query(Boolean::class.java)
            .single()
}
