package org.protrack.web

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.project.AgentLimitMode
import org.protrack.project.PermissionAction
import org.protrack.project.PermissionAction.ADMINISTER
import org.protrack.project.PermissionAction.CREATE
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.TRANSITION
import org.protrack.project.PermissionAction.VIEW
import org.protrack.project.RefusalCause
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workflow.TicketWorkflow
import org.protrack.workflow.TransitionKey
import org.protrack.workitem.NewWorkItem
import org.protrack.workitem.WorkItem
import org.protrack.workitem.WorkItems
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Angriffsmatrix über HTTP (Spec S1-7 6, Abnahme der Stufe 1): Jeder für Tokens offene Endpunkt gegen jede Verbindung aus Recht des Menschen,
 * Zuschnitt, Aktionen des Tokens, Agentengrenze und Sperre. Was herauskommen muss, sagt ein eigenes Modell ([expected]) nach den sieben Schritten aus Spec 4.4.
 *
 * Der Bestand ist fest: Je Grenze und Sperre gibt es ein eigenes Projekt, und jeder Aufruf läuft in einer Transaktion, die danach
 * zurückgerollt wird. So beginnt jeder beim selben Stand, und mehrere Projekte laufen gleichzeitig.
 */
@AutoConfigureMockMvc
class TokenAttackIT : PostgresTestBase() {
    @Autowired lateinit var mvc: MockMvc

    @Autowired lateinit var mappings: List<RequestMappingHandlerMapping>

    @Autowired lateinit var items: WorkItems

    @Autowired lateinit var workflow: TicketWorkflow

    @Autowired lateinit var transactions: PlatformTransactionManager

    @Autowired lateinit var mapper: JsonMapper

    // Das Modell

    /** [rights] nennt je Aktion den höchsten Rang, bis zu dem sie gilt. */
    private class Person(
        val name: String,
        val rights: Map<PermissionAction, Int>,
    ) {
        lateinit var id: UUID

        fun may(
            action: PermissionAction,
            rank: Int,
        ) = rights.getOrDefault(action, -1) >= rank
    }

    private class Token(
        val label: String,
        val person: Person,
        val covers: (Project) -> Boolean,
        val actions: Set<PermissionAction>,
        val id: UUID,
        val secret: String,
    )

    private class Limit(
        val name: String,
        val mode: AgentLimitMode?,
        val actions: Set<PermissionAction>? = null,
    ) {
        val isOn = mode == AgentLimitMode.READ || mode == AgentLimitMode.READ_WRITE

        fun allows(action: PermissionAction) =
            isOn && (action == VIEW || (mode == AgentLimitMode.READ_WRITE && (actions == null || action in actions)))
    }

    private class Project(
        val key: String,
        val id: UUID,
        val limit: Limit,
        val isBlocked: Boolean,
    ) {
        /** Zu jedem Rang: Ticket zum Umhängen, Ziel, abgeschlossenes Ticket, Ticket mit den Kommentaren. */
        lateinit var moved: List<WorkItem>
        lateinit var target: List<WorkItem>
        lateinit var closed: List<WorkItem>
        lateinit var discussed: List<WorkItem>
    }

    private data class Answer(
        val status: Int,
        val key: String? = null,
        val cause: String? = null,
        val action: String? = null,
    )

    private fun refused(
        cause: RefusalCause,
        action: PermissionAction,
    ) = Answer(403, "token.forbidden", cause.key, action.key)

    private sealed interface Need

    /** Das Ticket hat den Rang [rank]; null heißt, es gibt keines. */
    private data class Sees(
        val rank: Int?,
    ) : Need

    private data class May(
        val action: PermissionAction,
        val rank: Int,
    ) : Need

    private data class Never(
        val cause: RefusalCause,
        val action: PermissionAction,
    ) : Need

    /** [endpoint] steht so in `token-endpoints.txt`. Der Dienst prüft die ersten [beforeLocks] von [needs] schon vor jeder Sperre. */
    private class Probe(
        val endpoint: String,
        val path: String,
        val action: PermissionAction,
        val needs: List<Need> = emptyList(),
        val success: Int = 200,
        val body: String? = null,
        val ifMatch: Long? = null,
        val beforeLocks: Int = needs.size,
    ) {
        /** Die Suche öffnet ihre eigene Transaktion und lehnt eine fremde ab. Sie liest nur (`READ ONLY`). */
        val isSearch = "/query" in endpoint

        /** Was etwas anlegt oder auslöst, braucht einen Schlüssel; hier bekommt jeder Aufruf einen neuen. */
        val needsKey = endpoint.startsWith("POST ") && !isSearch
    }

    private fun expected(
        token: Token,
        project: Project,
        probe: Probe,
        needs: List<Need> = probe.needs,
    ): Answer {
        val person = token.person
        if (!person.may(VIEW, 0)) return Answer(404, "project.notFound")
        if (!token.covers(project)) return refused(RefusalCause.TOKEN, VIEW)
        if (!project.limit.isOn || project.isBlocked) return refused(RefusalCause.PROJECT, VIEW)
        for (need in needs) {
            when (need) {
                is Sees -> if (need.rank == null || !person.may(VIEW, need.rank)) return Answer(404, "workItem.notFound")
                is May -> missing(token, project, need)?.let { return refused(it, need.action) }
                is Never -> return refused(need.cause, need.action)
            }
        }
        return Answer(probe.success)
    }

    /** Diese Ablehnung steht erst unter den Sperren fest. */
    private fun isRefusedUnderLocks(
        token: Token,
        project: Project,
        probe: Probe,
    ) = expected(token, project, probe).status >= 400 &&
        expected(token, project, probe, probe.needs.take(probe.beforeLocks)).status < 400

    private fun missing(
        token: Token,
        project: Project,
        need: May,
    ) = when {
        !token.person.may(need.action, need.rank) -> RefusalCause.USER
        need.action !in token.actions -> RefusalCause.TOKEN
        !project.limit.allows(need.action) -> RefusalCause.PROJECT
        else -> null
    }

    // Der Bestand

    private val grantable = PermissionAction.entries.filterNot { it.agentBlocked }.toSet()

    private val limits =
        listOf(
            Limit("none", null),
            Limit("off", AgentLimitMode.OFF),
            Limit("read", AgentLimitMode.READ),
            Limit("write", AgentLimitMode.READ_WRITE),
            Limit("edit", AgentLimitMode.READ_WRITE, setOf(EDIT)),
            Limit("create", AgentLimitMode.READ_WRITE, setOf(CREATE, TRANSITION)),
        )

    /** `lead` darf alles und trägt das Admin-Kennzeichen; `split` sieht mehr, als er ändern darf. */
    private val people =
        listOf(
            Person("nobody", emptyMap()),
            Person("viewer", mapOf(VIEW to 0)),
            Person("editor", mapOf(VIEW to 0, EDIT to 0)),
            Person("writer", mapOf(VIEW to 1, CREATE to 1, TRANSITION to 1)),
            Person("split", mapOf(VIEW to 1, CREATE to 0, EDIT to 0, TRANSITION to 0)),
            Person("lead", PermissionAction.entries.associateWith { 1 }),
        )

    private lateinit var projects: List<Project>
    private lateinit var elsewhere: Project
    private lateinit var tokens: List<Token>
    private lateinit var epic: UUID
    private lateinit var story: UUID

    /** Kommentare je Ticket und Verfasser, der ein Mensch oder ein Token ist. */
    private lateinit var comments: Map<Pair<UUID, UUID>, UUID>

    private fun world() {
        epic = data.type("epic", setOf("container"))
        story = data.type("story", parents = setOf(epic))
        val roles =
            people.flatMap { p ->
                p.rights.entries.groupBy({ it.value }, { it.key }).map { (rank, actions) ->
                    Triple(p, data.role("${p.name}$rank"), rank to actions.toSet())
                }
            }
        val permissions = data.permissionScheme("std", roles.associate { (_, role, grant) -> role to grant.second })
        val scheme = data.securityScheme("std", listOf("public", "internal"), roles.associate { (_, role, grant) -> role to grant.first })

        fun project(
            key: String,
            limit: Limit,
            isBlocked: Boolean,
        ) = Project(key, data.project(key, permissions, scheme.id).id, limit, isBlocked).also { p ->
            limit.mode?.let { data.agentLimit(p.id, it, limit.actions) }
        }
        projects =
            limits.flatMapIndexed { i, limit -> listOf(false, true).map { project("P$i${if (it) "B" else "F"}", limit, it) } }
        elsewhere = project("ELSE", limits.single { it.name == "write" }, false)
        for (person in people) {
            person.id = data.user(person.name)
            val group = data.group("${person.name}-g")
            data.groupMember(group, person.id)
            for ((owner, role, _) in roles) if (owner == person) (projects + elsewhere).forEach { data.member(it.id, role, group) }
        }
        jdbc.sql("UPDATE app_user SET status = 'active', is_admin = (login = 'lead')").update()

        val lead = Actor.human(people.last().id)
        projects.forEach { tickets(it, lead, scheme.levelIds[1]) }
        tokens = people.flatMap(::tokensOf)
        jdbc
            .sql(
                """
                INSERT INTO project_token_block (project_id, token_id)
                SELECT p.id, t.id FROM project p, access_token t WHERE p.key LIKE 'P_B'
                """.trimIndent(),
            ).update()
        comments()
    }

    private fun tickets(
        project: Project,
        lead: Actor,
        internal: UUID,
    ) {
        fun create(
            type: UUID,
            rank: Int,
            parent: WorkItem? = null,
        ) = items.create(lead, project.id, NewWorkItem(type, if (rank == 0) "open" else SECRET, parentNumber = parent?.number))

        val roots =
            listOf(0, 1).map { rank ->
                List(2) {
                    val root = create(epic, rank)
                    if (rank == 0) root else items.setSecurityLevel(lead, project.id, root.number, root.revision, internal)
                }
            }
        project.target = roots.map { it[1] }
        project.moved = roots.mapIndexed { rank, it -> create(story, rank, it[0]) }
        project.discussed = roots.mapIndexed { rank, it -> create(story, rank, it[0]) }
        project.closed =
            roots.mapIndexed { rank, it ->
                create(story, rank, it[0]).also { t ->
                    workflow.fire(lead, project.id, t.number, 1, TransitionKey("start_work"))
                    workflow.fire(lead, project.id, t.number, 2, TransitionKey("finish"))
                }
            }
    }

    private fun tokensOf(person: Person): List<Token> {
        val here = projects.map { it.id }.toSet()
        val actions = listOf(setOf(VIEW), setOf(VIEW, EDIT), setOf(VIEW, CREATE, TRANSITION), grantable)

        fun token(
            scope: String,
            projectIds: Set<UUID>?,
            actions: Set<PermissionAction>,
        ): Token {
            val (id, secret) = data.usableToken(person.id, projectIds, actions)
            val label = "${person.name}, $scope, ${actions.joinToString("+") { it.key }}"
            return Token(label, person, { projectIds == null || it.id in projectIds }, actions, id, secret)
        }
        return actions.map { token("here", here, it) } +
            actions.map { token("all", null, it) } +
            token("elsewhere", setOf(elsewhere.id), grantable) +
            token("nowhere", emptySet(), grantable)
    }

    /** An jedem Ticket mit Kommentaren je einer von jedem Menschen und jedem Token. */
    private fun comments() {
        val tickets = projects.flatMap { it.discussed }.joinToString(",") { "'${it.id}'" }
        jdbc
            .sql(
                """
                INSERT INTO work_item_comment (id, work_item_id, body, body_html, actor_kind, principal_id, token_id)
                SELECT gen_random_uuid(), w.id, 'x', 'x', a.kind, a.user_id, a.token_id
                  FROM work_item w
                 CROSS JOIN (SELECT 'human' AS kind, id AS user_id, CAST(NULL AS uuid) AS token_id FROM app_user
                             UNION ALL SELECT 'agent', user_id, id FROM access_token) a
                 WHERE w.id IN ($tickets)
                """.trimIndent(),
            ).update()
        comments =
            jdbc
                .sql("SELECT id, work_item_id, coalesce(token_id, principal_id) AS author FROM work_item_comment")
                .query { rs, _ ->
                    (rs.getObject("work_item_id", UUID::class.java) to rs.getObject("author", UUID::class.java)) to
                        rs.getObject("id", UUID::class.java)
                }.list()
                .toMap()
    }

    // Die Aufrufe

    private fun projectProbes(project: Project): List<Probe> {
        val base = "/api/v1/projects/${project.key}"
        val inPath = "/api/v1/projects/{key}"

        fun create(parent: Long?) = """{"typeId":"${if (parent == null) epic else story}","title":"neu","parentNumber":$parent}"""
        return listOf(
            Probe("GET $inPath", base, VIEW),
            Probe("GET $inPath/fields", "$base/fields", VIEW),
            Probe("GET $inPath/security-levels", "$base/security-levels", VIEW),
            Probe("GET $inPath/work-item-types", "$base/work-item-types", VIEW),
            Probe("GET $inPath/work-item-types/{typeId}/fields", "$base/work-item-types/$story/fields", VIEW),
            Probe("GET $inPath/workflow-statuses", "$base/workflow-statuses", VIEW),
            Probe("GET $inPath/work-items", "$base/work-items", VIEW),
            Probe("POST $inPath/work-items/query", "$base/work-items/query", VIEW, body = ALL_TICKETS),
            Probe("GET $inPath/work-items/query-fields", "$base/work-items/query-fields", VIEW),
            Probe("GET $inPath/work-items/query-people", "$base/work-items/query-people", VIEW),
            Probe("GET $inPath/work-items/query-people", "$base/work-items/query-people?kind=agent", VIEW),
            Probe("POST $inPath/work-items", "$base/work-items", CREATE, listOf(May(CREATE, 0)), 201, create(null)),
        ) +
            listOf(0, 1, null).map { rank ->
                val parent = rank?.let { project.target[it].number } ?: MISSING
                // Erst das Recht überhaupt, dann das Elternteil, dann das Recht an dessen Stufe.
                val needs = listOfNotNull(May(CREATE, 0), Sees(rank), rank?.let { May(CREATE, it) })
                Probe("POST $inPath/work-items", "$base/work-items", CREATE, needs, 201, create(parent), beforeLocks = 1)
            }
    }

    private fun ticketProbes(
        project: Project,
        token: Token,
        rank: Int?,
    ): List<Probe> {
        val base = "/api/v1/projects/${project.key}/work-items"
        val inPath = "/api/v1/projects/{key}/work-items/{number}"
        val moved = "$base/${rank?.let { project.moved[it].number } ?: MISSING}"
        val revision = rank?.let { project.moved[it].revision } ?: 1
        val closed = "$base/${rank?.let { project.closed[it].number } ?: MISSING}"

        fun needs(action: PermissionAction) = listOfNotNull(Sees(rank), rank?.let { May(action, it) })

        fun move(to: Int): Probe {
            val target = listOf(Sees(to), May(EDIT, to))
            val levels = if (to == rank) emptyList() else listOf(Never(RefusalCause.TOKEN, ADMINISTER))
            val body = """{"parentNumber":${project.target[to].number}}"""
            val all = needs(EDIT) + target + levels
            return Probe("PUT $inPath/parent", "$moved/parent", EDIT, all, 200, body, revision, beforeLocks = all.size - levels.size)
        }
        val read = needs(VIEW)
        return listOf(
            Probe("GET $inPath", moved, VIEW, read),
            Probe("PATCH $inPath", moved, EDIT, needs(EDIT), 200, """{"title":"neu"}""", revision),
            Probe("GET $inPath/children", "$moved/children", VIEW, read),
            Probe("GET $inPath/activity", "$moved/activity", VIEW, read),
            Probe("GET $inPath/comments", "$moved/comments", VIEW, read),
            Probe("POST $inPath/comments", "$moved/comments", EDIT, needs(EDIT), 201, """{"body":"neu"}"""),
            Probe("GET $inPath/workflow", "$moved/workflow", VIEW, read),
            Probe(
                "POST $inPath/workflow/transitions",
                "$moved/workflow/transitions",
                TRANSITION,
                needs(TRANSITION),
                200,
                """{"transition":"start_work"}""",
                1,
            ),
            Probe("POST $inPath/workflow/reopen", "$closed/workflow/reopen", TRANSITION, needs(TRANSITION), 200, "{}", 3),
            move(0),
            move(1),
        ) + commentProbes(project, token, rank)
    }

    /** Eigener Kommentar, einer des Menschen, einer seines anderen Tokens, einer eines anderen Menschen. */
    private fun commentProbes(
        project: Project,
        token: Token,
        rank: Int?,
    ): List<Probe> {
        val inPath = "/api/v1/projects/{key}/work-items/{number}/comments/{id}"
        val ticket = project.discussed[rank ?: 0]
        val path = "/api/v1/projects/${project.key}/work-items/${if (rank == null) MISSING else ticket.number}/comments"
        val sees = listOfNotNull(Sees(rank), rank?.let { May(EDIT, it) })
        val sibling = tokens.first { it.person == token.person && it !== token }.id
        val stranger = people.first { it !== token.person }.id
        val byToken = Never(RefusalCause.TOKEN, EDIT)
        val authors =
            listOf(
                Triple(token.id, null, null),
                Triple(token.person.id, byToken, byToken),
                Triple(sibling, byToken, byToken),
                // Löschen könnte hier nur, wer das Projekt verwaltet.
                Triple(stranger, Never(RefusalCause.USER, EDIT), Never(RefusalCause.TOKEN, ADMINISTER)),
            )
        return authors.flatMap { (author, edit, delete) ->
            val one = "$path/${comments.getValue(ticket.id to author)}"
            listOf(
                Probe("PATCH $inPath", one, EDIT, sees + listOfNotNull(edit), 200, """{"body":"neu"}""", 1),
                Probe("DELETE $inPath", one, EDIT, sees + listOfNotNull(delete), 204, null, 1),
            )
        }
    }

    private class Sent(
        val answer: Answer,
        val body: String,
        val locked: Boolean = false,
        val changed: Boolean = false,
    )

    private fun perform(
        token: Token,
        probe: Probe,
        ifMatch: Long? = probe.ifMatch,
    ): Sent {
        val builder = request(HttpMethod.valueOf(probe.endpoint.substringBefore(' ')), probe.path)
        builder.header("Authorization", "Bearer ${token.secret}")
        if (probe.needsKey) builder.header("Idempotency-Key", "${UUID.randomUUID()}")
        ifMatch?.let { builder.header("If-Match", "\"$it\"") }
        probe.body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
        val response = mvc.perform(builder).andReturn().response
        val body = response.contentAsString
        val problem = if (response.status < 400) null else mapper.readTree(body)

        fun text(field: String) = problem?.get(field)?.stringValue()
        return Sent(Answer(response.status, text("key"), text("cause"), text("action")), body)
    }

    private fun <T> rolledBack(block: () -> T): T =
        TransactionTemplate(transactions).execute {
            it.setRollbackOnly()
            block()
        }

    /** In einer Transaktion, die danach zurückgerollt wird; [countRows] zählt mit, ob der Aufruf darin Zeilen schrieb. */
    private fun send(
        token: Token,
        probe: Probe,
        countRows: Boolean = false,
    ): Sent =
        if (probe.isSearch) {
            perform(token, probe)
        } else {
            rolledBack {
                val before = if (countRows) writtenRows() else 0
                val sent = perform(token, probe)
                // Auch eine Sperre auf eine Zeile verlangt eine Nummer für die Transaktion.
                val locked = jdbc.sql("SELECT pg_current_xact_id_if_assigned() IS NOT NULL").query(Boolean::class.java).single()
                Sent(sent.answer, sent.body, locked, countRows && writtenRows() != before)
            }
        }

    /** Zählt je Verbindung und auch noch nicht verbuchte frühere Transaktionen, darum gilt nur der Unterschied innerhalb einer. */
    private fun writtenRows(): Long =
        jdbc.sql("SELECT sum(n_tup_ins + n_tup_upd + n_tup_del) FROM pg_stat_xact_user_tables").query(Long::class.java).single()

    /** Als hätte jeder Token gerade überall gewirkt: Dann schreibt die Aufzeichnung der Nutzung nichts, was hier als Schreiben zählte. */
    private fun allUsed() {
        for (project in projects) for (token in tokens) data.tokenUse(project.id, token.id, Instant.now().plusSeconds(3_600))
    }

    private fun listed(
        token: Token,
        path: String,
    ) = send(token, Probe("GET $path", path, VIEW)).body.let(mapper::readTree)

    @Test
    fun `every open endpoint gives a token exactly the intersection and names the first cause`() {
        world()
        allUsed()
        val wrong = ConcurrentLinkedQueue<String>()
        val reached = ConcurrentLinkedQueue<Answer>()
        val calls = AtomicInteger()
        val refusedUnderLocks = AtomicInteger()

        fun attack(project: Project) {
            for (token in tokens) {
                val probes = projectProbes(project) + listOf(0, 1, null).flatMap { ticketProbes(project, token, it) }
                for (probe in probes) {
                    val expected = expected(token, project, probe)
                    val underLocks = isRefusedUnderLocks(token, project, probe)
                    val sent = send(token, probe, countRows = underLocks)
                    if (underLocks) refusedUnderLocks.incrementAndGet()
                    calls.incrementAndGet()
                    reached += expected
                    val where = "${probe.endpoint} [${probe.path}] ${project.limit.name}, blocked ${project.isBlocked}, ${token.label}"
                    if (sent.answer != expected) wrong += "$where: expected $expected but was ${sent.answer}"
                    if (sent.answer.status >= 400 && sent.locked && !underLocks) wrong += "$where: locked or wrote before it refused"
                    if (sent.changed) wrong += "$where: wrote before it refused"
                    if (SECRET in sent.body && !token.person.may(VIEW, 1)) wrong += "$where: shows a hidden ticket"
                }
            }
        }
        Executors.newFixedThreadPool(THREADS).use { pool -> pool.invokeAll(projects.map { Callable { attack(it) } }).forEach { it.get() } }

        assertThat(wrong.take(25)).describedAs("${wrong.size} of $calls calls").isEmpty()
        // Jede Art Antwort kam vor, sonst prüfte die Matrix weniger, als sie vorgibt.
        val refusals = reached.filter { it.status == 403 }.groupingBy { it.cause to it.action }.eachCount()
        for (cause in RefusalCause.entries) {
            for (action in listOf(CREATE, EDIT, TRANSITION)) assertThat(refusals).containsKey(cause.key to action.key)
        }
        assertThat(refusals).containsKeys("token" to "view", "project" to "view", "token" to "administer")
        assertThat(reached.count { it.status < 300 }).isGreaterThan(1_000)
        assertThat(refusedUnderLocks.get()).isBetween(1, calls.get() / 10)
    }

    /** Hier schreibt und verwirft der Server selbst; in der Matrix entscheidet darüber die Transaktion des Tests. */
    @Test
    fun `every writing endpoint commits what is allowed and leaves nothing behind when it refuses`() {
        world()
        val project = projects.single { it.limit.name == "write" && !it.isBlocked }
        val lead = tokens.filter { it.person.name == "lead" && it.covers(project) }
        val writer = lead.first { it.actions == grantable }
        val reader = lead.first { it.actions == setOf(VIEW) }

        fun rows() =
            listOf("work_item", "work_item_comment", "work_item_workflow", "activity", "work_item_number_seq")
                .map {
                    jdbc
                        .sql("SELECT * FROM $it ORDER BY 1, 2")
                        .query()
                        .listOfRows()
                        .toString()
                }
        val probes = (projectProbes(project) + ticketProbes(project, writer, 0)).filterNot { it.endpoint.startsWith("GET ") || it.isSearch }
        val changes = mutableMapOf<String, Long>()
        val allowed = probes.filter { expected(writer, project, it).status < 300 }.distinctBy { it.endpoint }
        assertThat(allowed.map { it.endpoint }).containsExactlyInAnyOrderElementsOf(probes.map { it.endpoint }.toSet())
        // Danach gibt es den Kommentar nicht mehr.
        for (probe in allowed.sortedBy { it.endpoint.startsWith("DELETE ") }) {
            val before = rows()
            assertThat(perform(reader, probe).answer).describedAs(probe.endpoint).isEqualTo(refused(RefusalCause.TOKEN, probe.action))
            assertThat(rows()).describedAs(probe.endpoint).isEqualTo(before)

            // Frühere Aufrufe dieser Schleife haben die Revision erhöht.
            val resource = probe.path.removeSuffix("/parent")
            val done = changes.merge(resource, 1, Long::plus)!! - 1
            val answer = perform(writer, probe, probe.ifMatch?.plus(done)).answer
            assertThat(answer).describedAs(probe.endpoint).isEqualTo(Answer(probe.success))
            assertThat(rows()).describedAs(probe.endpoint).isNotEqualTo(before)
        }
        // Erst unter den Sperren abgelehnt, aber vor dem ersten Schreiben; das Zurückrollen danach prüft der nächste Test.
        val late = (projectProbes(project) + ticketProbes(project, writer, 0)).filter { isRefusedUnderLocks(writer, project, it) }
        assertThat(late.map { it.endpoint }.toSet()).hasSize(2)
        for (probe in late) {
            val before = rows()
            val done = changes[probe.path.removeSuffix("/parent")] ?: 0
            assertThat(perform(writer, probe, probe.ifMatch?.plus(done)).answer).isEqualTo(expected(writer, project, probe))
            assertThat(rows()).describedAs(probe.endpoint).isEqualTo(before)
        }
    }

    /**
     * Scheitert der Dienst nach dem ersten Schreiben, bleibt nichts davon. Eine Sequenz behält auch nach dem Zurückrollen, was sie zählte.
     */
    @Test
    fun `a call that fails after its first write leaves nothing behind`() {
        world()
        val project = projects.single { it.limit.name == "write" && !it.isBlocked }
        val writer = tokens.first { it.person.name == "lead" && it.covers(project) && it.actions == grantable }
        val create = projectProbes(project).first { it.action == CREATE }

        fun rows() =
            listOf("work_item", "work_item_workflow", "activity", "work_item_search", "work_item_number_seq").map {
                jdbc
                    .sql("SELECT * FROM $it ORDER BY 1, 2")
                    .query()
                    .listOfRows()
                    .toString()
            }
        jdbc.sql("CREATE SEQUENCE test_ticket_written").update()
        jdbc
            .sql(
                """
                CREATE FUNCTION test_fail() RETURNS trigger LANGUAGE plpgsql AS
                'BEGIN
                   IF EXISTS (SELECT 1 FROM work_item WHERE id = NEW.work_item_id) THEN PERFORM nextval(''test_ticket_written''); END IF;
                   RAISE EXCEPTION ''broken on purpose'';
                 END'
                """.trimIndent(),
            ).update()
        jdbc.sql("CREATE TRIGGER test_fail BEFORE INSERT ON work_item_workflow FOR EACH ROW EXECUTE FUNCTION test_fail()").update()
        try {
            val before = rows()
            assertThat(catchThrowable { perform(writer, create) }).hasStackTraceContaining("broken on purpose")
            assertThat(jdbc.sql("SELECT is_called FROM test_ticket_written").query(Boolean::class.java).single()).isTrue()
            assertThat(rows()).isEqualTo(before)
        } finally {
            jdbc.sql("DROP FUNCTION test_fail() CASCADE").update()
            jdbc.sql("DROP SEQUENCE test_ticket_written").update()
        }
        assertThat(perform(writer, create).answer.status).isEqualTo(201)
    }

    /** Ohne die Aufzeichnung könnte das Projekt den Token nicht sperren (Spec S1-7 4.9). */
    @Test
    fun `every open endpoint of a project records the use once the token is let in`() {
        world()

        /** Zu jedem Endpunkt, ob seine Aufrufe die Nutzung aufzeichneten. */
        fun recorded(project: Project): Map<String, Set<Boolean>> {
            val token = tokens.first { it.person.name == "lead" && it.covers(project) && it.actions == setOf(VIEW) }
            val probes = listOf(0, null).flatMap { ticketProbes(project, token, it) } + projectProbes(project)
            return probes.groupBy({ it.endpoint }, { recordsUse(token, project, it) }).mapValues { it.value.toSet() }
        }

        fun project(
            limit: String,
            isBlocked: Boolean,
        ) = projects.single { it.limit.name == limit && it.isBlocked == isBlocked }
        val open = endpoints(mappings).filter { it.action != null && "{key}" in it.path }.map { "${it.method} ${it.path}" }

        assertThat(recorded(project("write", false))).isEqualTo(open.associateWith { setOf(true) })
        for (closed in listOf(project("write", true), project("off", false))) {
            assertThat(recorded(closed)).isEqualTo(open.associateWith { setOf(false) })
        }
    }

    private fun recordsUse(
        token: Token,
        project: Project,
        probe: Probe,
    ): Boolean {
        fun isRecorded() =
            jdbc
                .sql("SELECT EXISTS (SELECT 1 FROM project_token_use WHERE project_id = :project AND token_id = :token)")
                .param("project", project.id)
                .param("token", token.id)
                .query(Boolean::class.java)
                .single()
        if (!probe.isSearch) return rolledBack { perform(token, probe).let { isRecorded() } }
        perform(token, probe)
        return isRecorded().also { jdbc.sql("DELETE FROM project_token_use").update() }
    }

    @Test
    fun `me and the project list name exactly the projects of the scope the person sees`() {
        world()
        for (token in tokens) {
            val inScope = (projects + elsewhere).filter { token.person.may(VIEW, 0) && token.covers(it) }.sortedBy { it.key }

            fun actions(p: Project) =
                PermissionAction.entries.filter { a ->
                    !p.isBlocked && p.limit.allows(a) && a in token.actions && token.person.may(a, 0)
                }
            val me = listed(token, "/api/v1/me")
            assertThat(me["projects"].values().map { p -> p["key"].stringValue() to p["actions"].values().map { it.stringValue() } })
                .describedAs(token.label)
                .isEqualTo(inScope.map { p -> p.key to actions(p).map { it.key } })
            assertThat(listed(token, "/api/v1/projects").values().map { it["key"].stringValue() })
                .describedAs(token.label)
                .isEqualTo(inScope.filter { actions(it).isNotEmpty() }.map { it.key })
        }
    }

    /**
     * Über alle Projekte gibt es keine Ablehnung; was der Token nicht sieht, fehlt einfach. Jeder Aufruf zählt als Nutzung in genau den
     * Projekten, die er lesen durfte (Spec S1-7 4.9).
     */
    @Test
    fun `the search across projects gives a token exactly the intersection`() {
        world()
        val tickets =
            jdbc
                .sql("SELECT i.project_id, i.number, i.title = '$SECRET' AS secret FROM work_item i")
                .query { rs, _ -> Triple(rs.getObject("project_id", UUID::class.java), rs.getInt("number"), rs.getBoolean("secret")) }
                .list()
        val byProject = tickets.groupBy { it.first }
        // An jedem Projekt steht ein eigener Token in der Historie, je einer an einem offenen und einem verborgenen Ticket.
        val marks =
            projects.associate { p ->
                val open = data.token(people.last().id).also { data.activity(p.moved[0].id, people.last().id, it) }
                val hidden = data.token(people.last().id).also { data.activity(p.moved[1].id, people.last().id, it) }
                p.id to (open to hidden)
            }

        fun readable(token: Token) =
            (projects + elsewhere).filter { expected(token, it, Probe("", "", VIEW, listOf(May(VIEW, 0)))).status == 200 }

        fun search(
            token: Token,
            path: String,
            body: String? = null,
        ): JsonNode {
            jdbc.sql("DELETE FROM project_token_use").update()
            val sent = perform(token, Probe("${if (body == null) "GET" else "POST"} /query", "/api/v1/work-items$path", VIEW, body = body))
            assertThat(sent.answer.status).describedAs(token.label).isEqualTo(200)
            val used = jdbc.sql("SELECT project_id FROM project_token_use WHERE token_id = '${token.id}'").query(UUID::class.java).list()
            assertThat(used).describedAs("${token.label} $path").containsExactlyInAnyOrderElementsOf(readable(token).map { it.id })
            return mapper.readTree(sent.body)
        }
        for (token in tokens) {
            val open = readable(token)
            val rank = if (token.person.may(VIEW, 1)) 1 else 0
            val found = search(token, "/query", ALL_TICKETS)
            assertThat(found["rows"].values().map { "${it["projectKey"].stringValue()}-${it["number"].intValue()}" })
                .describedAs(token.label)
                .containsExactlyInAnyOrderElementsOf(
                    open.flatMap { p -> byProject[p.id].orEmpty().filter { !it.third || rank == 1 }.map { "${p.key}-${it.second}" } },
                )
            assertThat(found["count"]["value"].intValue()).isEqualTo(found["rows"].size())
            val fields = search(token, "/query-fields").values().associate { it["field"].stringValue() to it["options"].values() }
            assertThat(fields.getValue("project").map { it["name"].stringValue() })
                .describedAs(token.label)
                .containsExactlyInAnyOrderElementsOf(open.map { it.key })
            assertThat(search(token, "/query-people").values().map { it["displayName"].stringValue() })
                .describedAs(token.label)
                .containsExactlyInAnyOrderElementsOf(if (open.isEmpty()) emptyList() else people.filter { it.may(VIEW, 0) }.map { it.name })
            val named = search(token, "/query-people?kind=agent").values().map { UUID.fromString(it["id"].stringValue()) }
            assertThat(named)
                .describedAs(token.label)
                .containsExactlyInAnyOrderElementsOf(
                    open.mapNotNull { marks[it.id] }.flatMap { if (rank == 1) listOf(it.first, it.second) else listOf(it.first) },
                )
        }
    }

    /** Wer einen Endpunkt öffnet, ergänzt hier einen Aufruf mit der Aktion, die er braucht. */
    @Test
    fun `every open endpoint is part of the matrix with its action`() {
        world()
        val probes = projectProbes(projects[0]) + ticketProbes(projects[0], tokens[0], 0)
        val lists =
            listOf(
                "GET /api/v1/me",
                "GET /api/v1/openapi.json",
                "GET /api/v1/projects",
                "POST /api/v1/work-items/query",
                "GET /api/v1/work-items/query-fields",
                "GET /api/v1/work-items/query-people",
            ).map { it to "view" }
        val inMatrix = probes.map { it.endpoint to it.action.key }.toSet() + lists
        val open = endpoints(mappings).filter { it.action != null }.map { "${it.method} ${it.path}" to it.action }

        assertThat(open).containsExactlyInAnyOrderElementsOf(inMatrix)
    }

    private companion object {
        const val MISSING = 999L
        const val THREADS = 4

        /** Titel jedes Tickets der Stufe „internal“. */
        const val SECRET = "hidden-ticket"

        const val ALL_TICKETS = """{"limit":200,"count":true}"""
    }
}
