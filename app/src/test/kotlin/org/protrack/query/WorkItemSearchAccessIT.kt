package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.query.QueryField.Fixed
import java.util.UUID

/** Wer ein Ticket nicht sehen darf, erfährt es auch nicht über Zahl, Seitengrenze, Cursor, Relevanz, `not` oder eine Fehlermeldung. */
class WorkItemSearchAccessIT : SearchTestBase() {
    private lateinit var world: SearchWorld
    private lateinit var low: UUID
    private val search by lazy { searchAt() }

    /** Sieht in P1 und P2 nur die offenste Stufe, P3 gar nicht. */
    @BeforeEach
    fun world() {
        world = SearchWorld(data, jdbc, 99, tickets = 60)
        low = world.users[1]
    }

    private fun answers(cases: List<Triple<WorldProject?, QueryNode?, List<QuerySort>>>): List<Any?> =
        cases.map { (project, where, sort) ->
            try {
                val first = search.run(low, project?.id, where, sort, limit = 3)
                listOf(first, first.next?.let { search.run(low, project?.id, where, sort, limit = 3, after = it) })
            } catch (e: QueryException) {
                listOf(e.key, e.path)
            }
        }

    @Test
    fun `whatever happens to hidden tickets, no answer changes`() {
        val hidden = world.tickets.filterNot { world.sees(low, it) }
        assertThat(hidden).hasSizeGreaterThan(20)
        val cases =
            List(300) {
                val project =
                    world.projects
                        .take(2)
                        .plus(null)
                        .random(kotlin.random.Random(it))
                Triple(project, world.tree(project), world.sort())
            } +
                listOf("alpha", "bravo or delta", "${hidden[0]}", "P1-1").map {
                    Triple(null, matching(it), listOf(QuerySort(QuerySortField.RELEVANCE)))
                } +
                hidden
                    .flatMap { ticket ->
                        listOf(QueryOp.EQ, QueryOp.UNDER).flatMap { op ->
                            condition(Fixed.PARENT, op, text(ticket.id)).let { listOf(it, QueryNode.Not(it)) }
                        }
                    }.map { Triple(null, it, emptyList()) }
        val before = answers(cases)
        assertThat(before.count { (it as List<*>)[1] is SearchPage }).isGreaterThan(50)

        for (ticket in hidden) {
            jdbc
                .sql(
                    "UPDATE work_item SET title = 'alpha bravo delta', description = 'kilo golf', priority = 1, owner_id = :user, " +
                        "reporter_id = :user, custom = '{}' WHERE id = :id",
                ).param("user", low)
                .param("id", ticket.id)
                .update()
            data.comment(ticket.id, low, "alpha alpha alpha hotel")
            data.activity(ticket.id, low, UUID.randomUUID())
        }
        val version = jdbc.sql("SELECT DISTINCT definition_version_id FROM work_item_workflow").query(UUID::class.java).single()!!
        repeat(30) { world.addTicket(version, rank = 2) }
        assertThat(world.tickets.count { world.sees(low, it) }).isEqualTo(60 - hidden.size)

        assertThat(answers(cases)).isEqualTo(before)
    }

    @Test
    fun `a hidden ticket, its key, project and children answer like something that does not exist`() {
        val hidden = world.tickets.filterNot { world.sees(low, it) }
        val visible = world.tickets.count { world.sees(low, it) }
        for (ticket in hidden) {
            val nothing =
                listOf(
                    matching("$ticket"),
                    condition(Fixed.PARENT, QueryOp.EQ, text(ticket.id)),
                    condition(Fixed.PARENT, QueryOp.UNDER, text(ticket.id)),
                )
            for (where in nothing) {
                val page = search.run(low, null, where)
                assertThat(page).describedAs("$ticket $where").isEqualTo(SearchPage(emptyList(), null, SearchCount(0, false)))
                assertThat(search.run(low, null, QueryNode.Not(where)).count).isEqualTo(SearchCount(visible, false))
            }
        }
        val foreign = condition(Fixed.PROJECT, QueryOp.EQ, text(world.projects[2].id))
        assertThat(search.run(low, null, foreign).count).isEqualTo(SearchCount(0, false))
        assertThat(search.run(low, null, QueryNode.Not(foreign)).count).isEqualTo(SearchCount(visible, false))
    }

    /** Der Dienst hält die Stufe von Kindern gleich; steht doch einmal ein offenes Kind unter einem verborgenen Ticket, fehlt dessen Name. */
    @Test
    fun `a visible child does not name its hidden parent`() {
        val parent = world.tickets.first { world.sees(low, it.project) && !world.sees(low, it) }
        val project = parent.project
        val child = data.workItem(project.id, world.types[0], project.levels[0], parent.id)
        val version = jdbc.sql("SELECT DISTINCT definition_version_id FROM work_item_workflow").query(UUID::class.java).single()!!
        data.workflowRow(child, world.statuses[0].first, version)

        fun row(user: UUID) = search.run(user, project.id, null).rows.single { it.id == child }
        assertThat(row(low).parent).isNull()
        assertThat(row(world.users[0]).parent).isEqualTo(SearchRow.Parent(parent.id, parent.number))
        listOf(QueryOp.EQ, QueryOp.UNDER).forEach { op ->
            val where = condition(Fixed.PARENT, op, text(parent.id))
            assertThat(search.run(low, null, where).rows).isEmpty()
            assertThat(search.run(world.users[0], null, where).rows.map { it.id }).contains(child)
        }
    }

    @Test
    fun `a cursor behind a hidden ticket shows only visible ones`() {
        val all = world.users[0]
        val expected = world.tickets.filter { world.sees(low, it) }.map { "$it" }
        var cursor: String? = null
        repeat(world.tickets.size - 1) {
            val page = search.run(all, null, null, limit = 1, after = cursor)
            cursor = page.next
            val rest = search.run(low, null, null, after = cursor)
            assertThat(rest.rows.map { "${it.projectKey}-${it.number}" }).isSubsetOf(expected)
            assertThat(rest.count).isEqualTo(SearchCount(expected.size, false))
        }
    }

    @Test
    fun `a field, type or status of a hidden project answers like an unknown one`() {
        val project = world.projects[2]
        val field = data.field("geheim", "text", project.id)
        val type = data.type("geheim", projectId = project.id)
        data.workflowDefinition("geheim", project.id)

        val fields = search.fields(Actor.human(low), null)
        assertThat(fields.map { it.field }).doesNotContain(QueryField.Custom(field))
        assertThat(fields.flatMap { it.options }.map { it.id }).doesNotContain(type, project.id)
        assertThat(fields.flatMap { it.options }.mapNotNull { it.project }.toSet()).isSubsetOf("P1", "P2")

        val errors =
            listOf(field, UUID.randomUUID()).flatMap { id ->
                listOf(null, world.projects[0].id).map { scope ->
                    val e = failure { search.run(low, scope, QueryNode.Not(condition(QueryField.Custom(id), QueryOp.EQ, text("x")))) }
                    listOf(e.key, e.status, e.path, e.problem)
                }
            }
        assertThat(errors.toSet()).containsExactly(listOf("query.fieldUnknown", 400, "where.not.field", null))
    }

    @Test
    fun `people of a hidden project stay unknown`() {
        // users[3] sieht P1 und P3, users[2] nur P1, users[4] nichts.
        val names = search.people(Actor.human(low), null, null).map { it.id }
        assertThat(names).containsExactlyInAnyOrder(world.users[0], world.users[1], world.users[2], world.users[3])
        assertThat(search.people(Actor.human(low), world.projects[1].id, null).map { it.id })
            .containsExactlyInAnyOrder(world.users[0], world.users[1])
        assertThat(failure { search.people(Actor.human(low), world.projects[2].id, null) }.key).isEqualTo("project.notFound")
        assertThat(search.people(Actor.human(world.users[4]), null, null)).isEmpty()
    }

    @Test
    fun `a revoked membership counts at the next call, even with a cursor`() {
        val page = search.run(low, null, null, limit = 1)
        jdbc.sql("DELETE FROM group_member WHERE user_id = :user").param("user", low).update()
        assertThat(
            search.run(low, null, null, limit = 1, after = page.next),
        ).isEqualTo(SearchPage(emptyList(), null, SearchCount(0, false)))
    }
}
