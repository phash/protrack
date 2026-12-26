package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.SqlFragment
import org.protrack.project.PermissionAction
import org.protrack.project.Project
import org.protrack.project.ProjectAccess
import org.protrack.project.ProjectException
import org.protrack.project.TokenForbiddenException
import org.protrack.project.TokenInvalidException
import org.protrack.query.QueryField.Fixed
import org.protrack.query.internal.CheckedQuery.QueryRules
import org.protrack.query.internal.QuerySql
import org.protrack.query.internal.queryUnprepared
import org.springframework.jdbc.core.JdbcTemplate
import java.util.UUID

/**
 * Suche mit einem Token (Spec S1-7 4.2, 4.4, 6): Er findet, was sein Mensch findet, nur in den Projekten, die Zuschnitt, Agentengrenze und
 * Sperre ihm lassen, und erfährt von allem anderen nichts.
 */
class WorkItemSearchTokenIT : SearchTestBase() {
    private val search by lazy { searchAt() }

    /** Woran ein Aufruf scheitert, in der Schreibweise von [SearchTokens.refusal]. */
    private fun refusal(block: () -> Unit): String? =
        when (val e = catchThrowable { block() }) {
            null -> null
            is TokenForbiddenException -> "${e.action.key} ${e.reason.key}"
            is TokenInvalidException -> "token.invalid"
            is ProjectException -> e.key
            is QueryException -> e.key
            else -> throw e
        }

    @Test
    fun `random trees find the same tickets as the model, for every token`() {
        var found = 0
        var cut = 0
        val refusals = mutableMapOf<String, Int>()
        for (seed in 20261301L..20261310L) {
            cleanDatabase()
            val world = SearchWorld(data, jdbc, seed)
            val tokens = SearchTokens(world, data, jdbc, seed)
            val titles =
                jdbc
                    .sql("SELECT DISTINCT lower(title) AS t FROM work_item ORDER BY t")
                    .query(String::class.java)
                    .list()
            val model = SearchModel(world, titles.withIndex().associate { (i, title) -> title!! to i })
            repeat(TREES_PER_WORLD) { round ->
                if (round % 10 == 9) tokens.shuffle()
                val project = if (round % 2 == 0) null else world.projects[round / 2 % 3]
                val where = world.tree(project)
                val sort = world.sort()
                for (token in tokens.tokens) {
                    val case = "Saat $seed, Runde $round, $token, Projekt ${project?.key}, Sortierung $sort\n$where\n"
                    val refusal = if (project == null) "token.invalid".takeIf { token.ending != null } else tokens.refusal(token, project)
                    if (refusal != null) {
                        assertThat(refusal { search.run(token.actor, project?.id, where, sort) }).describedAs(case).isEqualTo(refusal)
                        refusals.merge(refusal, 1, Int::plus)
                        continue
                    }
                    val all = model.search(token.user, project, where, sort)
                    val expected = all.filter { tokens.refusal(token, it.project) == null }
                    val rows =
                        try {
                            if (round % 4 < 2) {
                                val page = search.run(token.actor, project?.id, where, sort)
                                assertThat(page.count).describedAs(case).isEqualTo(SearchCount(expected.size, false))
                                assertThat(page.next).describedAs(case).isNull()
                                page.rows
                            } else {
                                search.pages(token.actor, project?.id, where, sort, limit = 4 + round % 9)
                            }
                        } catch (e: Exception) {
                            throw AssertionError(case, e)
                        }
                    assertThat(rows.map { "${it.projectKey}-${it.number}" }).describedAs(case).isEqualTo(expected.map { "$it" })
                    found += rows.size
                    if (expected.isNotEmpty() && expected.size < all.size) cut++
                }
            }
        }
        // Sonst bewiese der Vergleich nichts: Oft muss der Token weniger finden als sein Mensch, aber nicht nichts.
        assertThat(found).isGreaterThan(10_000)
        assertThat(cut).isGreaterThan(200)
        assertThat(refusals.keys).containsExactlyInAnyOrder("token.invalid", "project.notFound", "view token", "view project")
        assertThat(refusals.values).allMatch { it > 50 }
    }

    /** Die Bedingung der Anweisung schneidet selbst, auch wenn ihr die Projekte des Menschen statt der des Tokens genannt werden. */
    @Test
    fun `the statement alone keeps to the reach of the token`() {
        val world = SearchWorld(data, jdbc, 7)
        world.projects.forEach { data.agentLimit(it.id) }
        val all = world.users[0]
        val near = world.projects[0]
        val token = data.token(all, setOf(near.id), setOf(PermissionAction.VIEW))
        jdbc.sql("TRUNCATE activity").update()
        world.tickets.forEach { data.activity(it.id, all, if (it.project == near) token else data.token(all)) }
        val query = QueryRules.check(WorkItemQuery(), Fixed.entries.map { QueryFieldInfo.fixed(it) })

        fun ids(
            actor: Actor,
            statement: QuerySql.() -> SqlFragment,
        ) = (listOf(null) + world.projects.map { it.id }).flatMap { scope ->
            val sql = QuerySql(actor, scope, world.projects.map { it.id }.takeIf { scope == null }, { emptyList() }) { _, _ -> null }
            JdbcTemplate(dataSource).queryUnprepared(sql.statement()) { rs, _ -> rs.getObject("id", UUID::class.java) }
        }
        val agent = Actor.agent(all, token)
        assertThat(ids(agent) { page(query) }.toSet()).isEqualTo(
            world.tickets
                .filter { it.project == near }
                .map { it.id }
                .toSet(),
        )
        assertThat(ids(agent) { agents("", 50) }.toSet()).containsExactly(token)
        assertThat(ids(Actor.human(all)) { page(query) }.toSet()).hasSize(world.tickets.size)
    }

    /** Hier zählt jede Angabe, die eine Antwort ausmacht, nicht nur die Tickets. */
    @Test
    fun `nothing outside the reach of a token changes any of its answers`() {
        val world = SearchWorld(data, jdbc, 99, tickets = 60)
        val (near, far) = world.projects
        world.projects.forEach { data.agentLimit(it.id) }
        val narrow = Actor.agent(world.users[0], data.token(world.users[0], setOf(near.id), setOf(PermissionAction.VIEW)))
        val cases =
            List(200) { Triple(near.takeIf { _ -> it % 2 == 0 }, world.tree(null), world.sort()) } +
                listOf("alpha", "bravo or delta", "${world.tickets.first { it.project == far }}").map {
                    Triple(null, matching(it), listOf(QuerySort(QuerySortField.RELEVANCE)))
                } +
                world.tickets.filter { it.project != near }.flatMap { ticket ->
                    listOf(QueryOp.EQ, QueryOp.UNDER).map { Triple(null, condition(Fixed.PARENT, it, text(ticket.id)), emptyList()) }
                }

        fun answers() =
            cases.map { (project, where, sort) ->
                val first = search.run(narrow, project?.id, where, sort, limit = 3)
                first to first.next?.let { search.run(narrow, project?.id, where, sort, limit = 3, after = it) }
            } + search.fields(narrow, null) {}.map { listOf(it.field, it.name, it.ops, it.options) } +
                search.people(narrow, null, null) {} + search.agents(narrow, null, null) {}
        val before = answers()
        assertThat(before.count { it is Pair<*, *> && it.second != null }).isGreaterThan(30)

        // `label` trägt der Token nur im anderen Projekt.
        val label = data.token(world.users[0])
        for (ticket in world.tickets.filter { it.project != near }) {
            jdbc
                .sql("UPDATE work_item SET title = 'alpha bravo delta', priority = 1, owner_id = :user WHERE id = :id")
                .param("user", world.users[0])
                .param("id", ticket.id)
                .update()
            data.comment(ticket.id, world.users[0], "alpha alpha hotel")
            data.activity(ticket.id, world.users[0], label)
        }
        data.type("fern", projectId = far.id)
        val outsider = data.user("nur-dort")
        val group = data.group("nur-dort")
        data.groupMember(group, outsider)
        val role = jdbc.sql("SELECT role_id FROM project_member LIMIT 1").query(UUID::class.java).single()
        data.member(far.id, role, group)

        assertThat(answers()).isEqualTo(before)
        val wide = Actor.agent(world.users[0], data.token(world.users[0]))
        assertThat(search.people(wide, null, "nur-dort") {}).hasSize(1)
        assertThat(search.agents(wide, null, null) {}.map { it.id }).contains(label)
    }

    @Test
    fun `lists name only projects, types, status, people and fields of the reach`() {
        val world = SearchWorld(data, jdbc, 5)
        world.projects.forEach { data.agentLimit(it.id) }
        val (p1, p2, p3) = world.projects
        val all = world.users[0]
        val field = data.field("nur-in-p3", "text", p3.id)
        data.workflowDefinition("nur-in-p3", p3.id)
        val token = Actor.agent(all, data.token(all, setOf(p1.id, p3.id)))
        jdbc.sql("INSERT INTO project_token_block (project_id, token_id) VALUES ('${p3.id}', '${token.tokenId}')").update()

        val fields = search.fields(token, null) {}
        assertThat(fields.single { it.field == Fixed.PROJECT }.options.map { it.id }).containsExactly(p1.id)
        assertThat(fields.flatMap { it.options }.mapNotNull { it.project }).isEmpty()
        assertThat(search.fields(Actor.human(all), null).flatMap { it.options }.mapNotNull { it.project }).contains("P2")
        assertThat(search.fields(token, p1.id).map { it.field }).doesNotContain(QueryField.Custom(field))

        // users[1] sieht P1 und P2, users[2] und users[3] sehen P1, users[4] nichts.
        val seen = search.people(token, null, null) {}.map { it.id }
        assertThat(seen).containsExactlyInAnyOrderElementsOf(world.users.take(4))
        jdbc.sql("INSERT INTO project_token_block (project_id, token_id) VALUES ('${p1.id}', '${token.tokenId}')").update()
        assertThat(search.people(token, null, null) {}).isEmpty()
        assertThat(search.agents(token, null, null) {}).isEmpty()
        assertThat(search.run(token, null, null)).isEqualTo(SearchPage(emptyList(), null, SearchCount(0, false)))

        val calls =
            listOf<(UUID) -> Any>(
                { search.run(token, it, null) },
                { search.fields(token, it) },
                { search.people(token, it, null) },
                { search.agents(token, it, null) },
            )
        for (call in calls) {
            assertThat(refusal { call(p2.id) }).isEqualTo("view token")
            assertThat(refusal { call(p1.id) }).isEqualTo("view project")
            assertThat(refusal { call(UUID.randomUUID()) }).isEqualTo("project.notFound")
        }
    }

    @Test
    fun `me is the person, and a change can be narrowed to one token`() {
        val world = SearchWorld(data, jdbc, 3, tickets = 6)
        world.projects.forEach { data.agentLimit(it.id) }
        val user = world.users[0]
        val token = data.token(user)
        val other = data.token(user)
        val (mine, byOther) = world.tickets
        jdbc.sql("UPDATE work_item SET owner_id = NULL").update()
        jdbc.sql("UPDATE work_item SET owner_id = '$user' WHERE id = '${mine.id}'").update()
        jdbc.sql("TRUNCATE activity").update()
        data.activity(mine.id, user, token)
        data.activity(byOther.id, user, other)
        val agent = Actor.agent(user, token)

        fun found(where: QueryNode) = search.run(agent, null, where).rows.map { it.id }

        fun changed(change: QueryValue.Change) = condition(Fixed.CHANGED, QueryOp.MATCHES, change)
        assertThat(found(condition(Fixed.OWNER, QueryOp.EQ, text("me")))).containsExactly(mine.id)
        assertThat(found(changed(QueryValue.Change(principal = QueryPerson.Me)))).containsExactlyInAnyOrder(mine.id, byOther.id)
        assertThat(found(changed(QueryValue.Change(token = other)))).containsExactly(byOther.id)
        assertThat(found(changed(QueryValue.Change(by = ActorKind.AGENT, token = token)))).containsExactly(mine.id)
        assertThat(found(changed(QueryValue.Change(by = ActorKind.HUMAN, token = token)))).isEmpty()
    }

    /** Die Auswahl zu `changed.token`: nur aus Einträgen, die der Aufrufer sehen darf (Spec S1-7 4.4). */
    @Test
    fun `the choice of tokens comes from the history the caller sees`() {
        val world = SearchWorld(data, jdbc, 11)
        world.projects.forEach { data.agentLimit(it.id) }
        jdbc.sql("TRUNCATE activity").update()
        val (all, low) = world.users
        val project = world.projects[0]

        fun token(
            name: String,
            owner: UUID = all,
        ) = data
            .token(
                owner,
            ).also {
                jdbc
                    .sql("UPDATE access_token SET name = :name WHERE id = :id")
                    .param("name", name)
                    .param("id", it)
                    .update()
            }

        fun ticket(rank: Int) = world.tickets.first { it.project == project && it.rank == rank }.id
        val open = token("Triage")
        val secret = token("Geheim")
        val revoked = token("alt 100%", low)
        token("Nie gewirkt")
        data.activity(ticket(0), all, open)
        data.activity(ticket(2), all, open)
        data.activity(ticket(2), all, secret)
        data.activity(ticket(0), low, revoked)
        data.activity(ticket(0), all)
        jdbc.sql("UPDATE access_token SET revoked_at = now() WHERE id = '$revoked'").update()
        val lowName = jdbc.sql("SELECT display_name FROM app_user WHERE id = '$low'").query(String::class.java).single()
        val reader = Actor.agent(low, data.token(low, setOf(project.id), setOf(PermissionAction.VIEW)))
        val elsewhere = Actor.agent(low, data.token(low, setOf(world.projects[1].id)))

        for (scope in listOf(null, project.id)) {
            for (actor in listOf(Actor.human(low), reader)) {
                val seen = search.agents(actor, scope, null) {}
                assertThat(seen.map { it.id }).containsExactly(revoked, open)
                assertThat(seen.first()).isEqualTo(AgentToken(revoked, "alt 100%", lowName))
                assertThat(search.agents(actor, scope, "GEHEIM") {}).isEmpty()
                assertThat(search.agents(actor, scope, " riAG ") {}.map { it.id }).containsExactly(open)
                assertThat(search.agents(actor, scope, "%") {}.map { it.id }).containsExactly(revoked)
            }
            assertThat(search.agents(Actor.human(all), scope, null).map { it.name }).containsExactly("alt 100%", "Geheim", "Triage")
        }
        assertThat(search.agents(elsewhere, null, null) {}).isEmpty()
        assertThat(search.agents(Actor.human(world.users[4]), null, null)).isEmpty()
        assertThat(failure { search.agents(reader, null, "x".repeat(201)) {} }.path).isEqualTo("text")

        repeat(60) { data.activity(ticket(0), all, token("viele $it")) }
        assertThat(search.agents(reader, null, "viele") {}).hasSize(50)
    }

    /** Sonst läse er in Projekten, die davon nie erfahren und ihn nicht sperren könnten (Spec S1-7 4.9). */
    @Test
    fun `an agent cannot search all projects without saying who records its use`() {
        val world = SearchWorld(data, jdbc, 3, tickets = 6)
        world.projects.forEach { data.agentLimit(it.id) }
        val agent = Actor.agent(world.users[0], data.token(world.users[0]))
        val calls =
            listOf<(Actor, UUID?) -> Any>(
                { actor, project -> search.search(actor, project, WorkItemQuery()) },
                { actor, project -> search.fields(actor, project) },
                { actor, project -> search.people(actor, project, null) },
                { actor, project -> search.agents(actor, project, null) },
            )
        for (call in calls) {
            assertThatThrownBy { call(agent, null) }.isInstanceOf(IllegalArgumentException::class.java).hasMessageContaining("onScope")
            call(agent, world.projects[0].id)
            call(Actor.human(world.users[0]), null)
        }
    }

    /** Ohne die Prüfung am Ende hielte der Agent eine abgeschnittene Antwort für vollständig. */
    @Test
    fun `a token that ends while it searches gets no half answer`() {
        val world = SearchWorld(data, jdbc, 3, tickets = 6)
        world.projects.forEach { data.agentLimit(it.id) }
        val token = data.token(world.users[0])
        val expiring =
            object : ProjectAccess by access {
                override fun visibleProjects(actor: Actor): List<Project> =
                    access.visibleProjects(actor).also {
                        dataSource.connection.use { c ->
                            c.createStatement().use { s ->
                                s.execute("UPDATE access_token SET revoked_at = clock_timestamp() WHERE id = '$token'")
                            }
                        }
                    }
            }
        val agent = Actor.agent(world.users[0], token)

        // Ein Lesevorgang behält den Stand seines Beginns; ein Widerruf zählt erst beim nächsten Aufruf.
        assertThat(searchAt(access = expiring).run(agent, null, null).rows).hasSize(6)
        assertThat(refusal { search.run(agent, null, null) }).isEqualTo("token.invalid")

        // Der Ablauf misst dagegen die Uhr und wirkt mitten im Lesen.
        val short = data.token(world.users[0])
        val waiting =
            object : ProjectAccess by access {
                override fun visibleProjects(actor: Actor): List<Project> = access.visibleProjects(actor).also { Thread.sleep(1_500) }
            }
        jdbc.sql("UPDATE access_token SET expires_at = clock_timestamp() + interval '1 second' WHERE id = '$short'").update()
        assertThat(refusal { searchAt(access = waiting).run(Actor.agent(world.users[0], short), null, null) }).isEqualTo("token.invalid")
    }

    private companion object {
        const val TREES_PER_WORLD = 60
    }
}
