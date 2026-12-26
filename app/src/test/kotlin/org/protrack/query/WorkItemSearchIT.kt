package org.protrack.query

import com.zaxxer.hikari.HikariDataSource
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.Projects
import org.protrack.query.QueryField.Custom
import org.protrack.query.QueryField.Fixed
import org.protrack.query.internal.SearchLimits
import org.protrack.testsupport.TestData
import org.protrack.workflow.StatusCategory
import org.protrack.workitem.Fields
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/** Verhalten von [WorkItemSearch] im Einzelnen (Spec S1-5 5, 6.3); die Breite prüft [WorkItemSearchRandomIT]. */
class WorkItemSearchIT : SearchTestBase() {
    private lateinit var anna: UUID
    private lateinit var pt: TestData.ProjectIds
    private lateinit var qq: TestData.ProjectIds
    private lateinit var task: UUID
    private lateinit var open: UUID
    private lateinit var done: UUID
    private lateinit var version: UUID
    private val search by lazy { searchAt() }

    @BeforeEach
    fun scenario() {
        val role = data.role("r")
        val permissions = data.permissionScheme("s", mapOf(role to setOf(PermissionAction.VIEW)))
        val security = data.securityScheme("s", listOf("public")).id
        pt = data.project("PT", permissions, security, "Europe/Kiev")
        qq = data.project("QQ", permissions, security, "America/Los_Angeles")
        anna = data.user("anna")
        val group = data.group("g")
        data.groupMember(group, anna)
        listOf(pt, qq).forEach { data.member(it.id, role, group) }
        task = data.type("task")
        data.workflowStatus(statusKey = "open", category = "open").let { (status, v) ->
            open = status
            version = v
        }
        done = data.workflowStatus(statusKey = "done", category = "done", isEnd = true).first
    }

    private fun item(
        title: String = "item",
        project: TestData.ProjectIds = pt,
        parent: UUID? = null,
        description: String? = null,
        status: UUID = open,
        type: UUID = task,
    ): UUID =
        data.workItem(project.id, type, project.securityLevelIds[0], parent, title, description).also {
            data.workflowRow(it, status, version)
        }

    private fun set(
        item: UUID,
        assignment: String,
    ) {
        jdbc.sql("UPDATE work_item SET $assignment WHERE id = :id").param("id", item).update()
    }

    private fun ids(
        where: QueryNode?,
        project: UUID? = pt.id,
        search: WorkItemSearch = this.search,
    ) = search.run(anna, project, where).rows.map { it.id }

    @Test
    fun `a row names type, status, owner and parent`() {
        val parent = item("Eltern")
        val child = item("Kind", parent = parent, status = done)
        set(child, "owner_id = '$anna', priority = 2")

        val page = search.search(Actor.human(anna), null, WorkItemQuery())

        assertThat(page.count).isNull()
        assertThat(page.next).isNull()
        assertThat(page.rows).containsExactly(
            SearchRow(
                id = parent,
                projectId = pt.id,
                projectKey = "PT",
                number = 1,
                title = "Eltern",
                type = SearchRow.Type(task, "task"),
                parent = null,
                status = SearchRow.Status(open, "open", StatusCategory.OPEN),
                priority = null,
                owner = null,
            ),
            SearchRow(
                id = child,
                projectId = pt.id,
                projectKey = "PT",
                number = 2,
                title = "Kind",
                type = SearchRow.Type(task, "task"),
                parent = SearchRow.Parent(parent, 1),
                status = SearchRow.Status(done, "done", StatusCategory.DONE),
                priority = 2,
                owner = Person(anna, "anna"),
            ),
        )
    }

    @Test
    fun `the system is refused, a project without view is missing`() {
        val calls =
            listOf<(Actor, UUID?) -> Any>(
                { actor, project -> search.search(actor, project, WorkItemQuery()) },
                { actor, project -> search.fields(actor, project) },
                { actor, project -> search.people(actor, project, null) },
                { actor, project -> search.agents(actor, project, null) },
            )
        val nobody = Actor.human(data.user("nobody"))
        for (call in calls) {
            listOf(null, pt.id).forEach { project ->
                val e = failure { call(Actor.SYSTEM, project) }
                assertThat(e.key to e.status).isEqualTo("auth.forbidden" to 403)
            }
            listOf(pt.id, UUID.randomUUID()).forEach { project ->
                val e = failure { call(nobody, project) }
                assertThat(e.key to e.status).isEqualTo("project.notFound" to 404)
            }
            call(nobody, null)
            assertThatThrownBy { TransactionTemplate(transactions).execute { call(Actor.human(anna), null) } }
                .isInstanceOf(IllegalStateException::class.java)
        }
        assertThat(search.search(nobody, null, WorkItemQuery(count = true))).isEqualTo(SearchPage(emptyList(), null, SearchCount(0, false)))
    }

    @Test
    fun `today is the day in the time zone of the project of the ticket`() {
        val due = data.field("due", "date")
        data.binding(task, due)
        val kiev = item(project = pt)
        val angeles = item(project = qq)
        listOf(kiev, angeles).forEach { set(it, "custom = '{\"$due\":\"2026-12-26\"}'") }

        fun today(
            at: String,
            days: Int = 0,
        ) = ids(condition(Custom(due), QueryOp.EQ, QueryValue.Today(days)), null, searchAt(Instant.parse(at)))

        // Kiew beginnt den 26. um 22:00 UTC am 25., Los Angeles um 08:00 UTC am 26.
        assertThat(today("2026-12-25T21:59:59Z")).isEmpty()
        assertThat(today("2026-12-25T22:00:00Z")).containsExactly(kiev)
        assertThat(today("2026-12-26T08:00:00Z")).containsExactly(kiev, angeles)
        assertThat(today("2026-12-26T21:59:59Z")).containsExactly(kiev, angeles)
        assertThat(today("2026-12-26T22:00:00Z")).containsExactly(angeles)
        assertThat(today("2026-12-27T08:00:00Z")).isEmpty()
        assertThat(today("2026-12-27T08:00:00Z", -1)).containsExactly(kiev, angeles)

        val before = condition(Custom(due), QueryOp.LT, QueryValue.Today(0))
        assertThat(ids(before, pt.id, searchAt(Instant.parse("2026-12-26T21:59:59Z")))).isEmpty()
        assertThat(ids(before, pt.id, searchAt(Instant.parse("2026-12-26T22:00:00Z")))).containsExactly(kiev)
        val mixed = condition(Custom(due), QueryOp.IN, QueryValue.Many(listOf(text("2026-12-01"), QueryValue.Today(0))))
        assertThat(ids(QueryNode.Not(mixed), null, searchAt(Instant.parse("2026-12-26T22:00:00Z")))).containsExactly(kiev)
    }

    @Test
    fun `under takes the whole tree of one project, without its root`() {
        val root = item()
        val child = item(parent = root)
        val grandchild = item(parent = child)
        val twin = item(project = qq)
        val twinChild = item(project = qq, parent = twin)

        fun under(root: UUID) = condition(Fixed.PARENT, QueryOp.UNDER, text(root))
        assertThat(ids(under(root), null)).containsExactly(child, grandchild)
        assertThat(ids(under(twin), null)).containsExactly(twinChild)
        assertThat(ids(under(child), null)).containsExactly(grandchild)
        assertThat(ids(under(twin), pt.id)).isEmpty()
        assertThat(ids(QueryNode.Not(under(root)), null)).containsExactly(root, twin, twinChild)
        assertThat(ids(condition(Fixed.PARENT, QueryOp.EQ, text(root)), null)).containsExactly(child)
    }

    /** Jede Bedingung und ihr `not` teilen die Tickets genau auf, auch bei leeren, nicht gebundenen und alten Werten. */
    @Test
    fun `not is the exact inverse of every condition`() {
        val world = SearchWorld(data, jdbc, 7)
        val user = world.users[0]
        for (project in listOf(null, world.projects[1])) {
            val all = search.run(user, project?.id, null).rows.map { it.id }
            var split = 0
            repeat(300) {
                val leaf = world.tree(project, depth = 1)
                val hits = search.run(user, project?.id, leaf).rows.map { it.id }
                val others = search.run(user, project?.id, QueryNode.Not(leaf)).rows.map { it.id }
                assertThat(hits + others).describedAs("$leaf").containsExactlyInAnyOrderElementsOf(all)
                assertThat(search.run(user, project?.id, QueryNode.Not(QueryNode.Not(leaf))).rows.map { it.id }).isEqualTo(hits)
                if (hits.isNotEmpty() && others.isNotEmpty()) split++
            }
            assertThat(split).isGreaterThan(100)
        }
    }

    @Test
    fun `an empty field meets empty, ne, notIn and hasNone, and so does a stale value`() {
        val other = data.type("other")
        val color = data.field("color", "select")
        val tags = data.field("tags", "multi_select")
        val (red, blue) = List(2) { data.option(color, "Farbe $it", it) }
        val tag = data.option(tags, "Marke", 0)
        listOf(color, tags).forEach { data.binding(task, it) }
        val filled = item()
        val empty = item()
        val stale = item(type = other)
        listOf(filled, stale).forEach { set(it, "custom = '{\"$color\":\"$red\",\"$tags\":[\"$tag\"]}'") }

        val c = Custom(color)
        val t = Custom(tags)
        assertThat(ids(condition(c, QueryOp.EQ, text(red)))).containsExactly(filled)
        assertThat(ids(condition(c, QueryOp.IN, many(red, blue)))).containsExactly(filled)
        assertThat(ids(condition(c, QueryOp.NOT_EMPTY))).containsExactly(filled)
        assertThat(ids(condition(t, QueryOp.HAS_ANY, many(tag)))).containsExactly(filled)
        assertThat(ids(condition(t, QueryOp.HAS_ALL, many(tag)))).containsExactly(filled)
        assertThat(ids(condition(c, QueryOp.NE, text(red)))).containsExactly(empty, stale)
        assertThat(ids(condition(c, QueryOp.NOT_IN, many(red, blue)))).containsExactly(empty, stale)
        assertThat(ids(condition(c, QueryOp.EMPTY))).containsExactly(empty, stale)
        assertThat(ids(condition(t, QueryOp.HAS_NONE, many(tag)))).containsExactly(empty, stale)
        assertThat(ids(condition(c, QueryOp.NE, text(blue)))).containsExactly(filled, empty, stale)
    }

    @Test
    fun `a data type that changes while a query runs does not disturb it`() {
        val size = data.field("size", "number")
        data.binding(task, size)
        val item = item()
        set(item, "custom = '{\"$size\":5}'")
        var changes = 0
        val changing =
            object : Fields by fields {
                override fun usableIn(
                    projectId: UUID,
                    withUsage: Boolean,
                ) = fields.usableIn(projectId, withUsage).also {
                    // Eigene Verbindung: festgeschrieben, bevor die Abfrage der Tickets beginnt.
                    if (changes++ == 0) {
                        dataSource.connection.use { c ->
                            c.createStatement().use { s ->
                                s.execute("UPDATE field_definition SET data_type = 'text' WHERE id = '$size'")
                                s.execute("UPDATE work_item SET custom = '{\"$size\":\"abc\"}', title = 'neu' WHERE id = '$item'")
                            }
                        }
                    }
                }
            }
        val target = searchAt(fields = changing)
        val greater = condition(Custom(size), QueryOp.GT, number("4"))

        val page = target.run(anna, pt.id, greater)
        assertThat(page.rows.map { it.title }).containsExactly("item")
        assertThat(page.count).isEqualTo(SearchCount(1, false))

        val e = failure { target.run(anna, pt.id, greater) }
        assertThat(e.key to e.path).isEqualTo("query.invalid" to "where.op")
        assertThat(ids(condition(Custom(size), QueryOp.CONTAINS, text("B")))).containsExactly(item)
    }

    @Test
    fun `text without a searched word is refused with its path, on each side of or`() {
        val item = item("Fehler beim Drucken")
        for (text in listOf(
            "!!!",
            "\"\"",
            "-login",
            "-login -drucken",
            "fehler or -login",
            "-login or fehler",
            "fehler or drucken or -x",
            "- fehler",
        )) {
            val tree =
                QueryNode.And(
                    listOf(
                        condition(Fixed.PRIORITY, QueryOp.EMPTY),
                        QueryNode.Not(QueryNode.Or(listOf(matching("fehler"), matching(text)))),
                    ),
                )
            val e = failure { search.run(anna, null, tree) }
            assertThat(
                listOf(e.key, e.status, e.path),
            ).describedAs(text).containsExactly("query.textEmpty", 400, "where.and[1].not.or[1].value")
        }
        for (text in listOf(
            "fehler",
            "die or fehler",
            "fehler -login or drucken",
            "or fehler or drucken",
            "x or fehler -y",
            "fehler or !!!",
        )) {
            assertThat(ids(matching(text))).describedAs(text).containsExactly(item)
        }
    }

    @Test
    fun `a text finds each source on its own, and a ticket key exactly its ticket`() {
        val title = item("Drucker defekt")
        val described = item("Anmeldung", description = "der Drucker, siehe https://example.org/login?a=1.")
        val commented = item("Scanner")
        data.comment(commented, anna, "Drucker und <Toner> bestellt")
        data.comment(commented, anna, null)
        val mention = item("Wie PT-3")
        val elsewhere = item(project = qq)

        assertThat(ids(matching("drucker"))).containsExactly(title, described, commented)
        assertThat(ids(matching("scanner drucker"))).isEmpty()
        assertThat(ids(matching("\"und <Toner> bestellt\""))).containsExactly(commented)
        assertThat(ids(matching("https://example.org/login?a=1"))).containsExactly(described)
        assertThat(ids(matching("PT-3"))).containsExactly(commented, mention)
        assertThat(ids(matching(" pt-1 "))).containsExactly(title)
        assertThat(ids(matching("QQ-1"), null)).containsExactly(elsewhere)
        assertThat(ids(matching("QQ-1"))).isEmpty()
        assertThat(ids(QueryNode.Not(matching("QQ-1")), qq.id)).isEmpty()
        listOf("PT-99999999999999999999", "PT-0", "PT-999999999999999999").forEach { assertThat(ids(matching(it))).isEmpty() }
        assertThat(ids(matching("x".repeat(200)))).isEmpty()
        assertThat(ids(matching("😀 or drucker"))).hasSize(3)
    }

    @Test
    fun `relevance puts the ticket of the key first, then title, description and comment`() {
        val commented = item("Ticket")
        data.comment(commented, anna, "drucker")
        data.comment(commented, anna, "drucker und noch viel anderes")
        val described = item("Ticket", description = "drucker")
        val titled = item("drucker")
        val twins = List(5) { item("drucker", project = qq) }
        val relevance = listOf(QuerySort(QuerySortField.RELEVANCE))

        fun ranked(
            text: String,
            limit: Int,
        ) = search.pages(anna, null, QueryNode.And(listOf(matching(text))), relevance, limit).map { it.id }
        for (limit in listOf(1, 2, 3, 200)) {
            assertThat(ranked("drucker", limit)).describedAs("$limit").isEqualTo(listOf(titled) + twins + described + commented)
        }
        set(described, "title = 'Siehe PT-3 und PT-3'")
        for (limit in listOf(1, 200)) assertThat(ranked("PT-3", limit)).containsExactly(titled, described)
    }

    @Test
    fun `pages are complete and without duplicates for equal and empty values`() {
        val priorities = listOf(null, 1, 1, null, 3, 3, 3, null, 5)
        val all =
            priorities.mapIndexed { i, p ->
                item(
                    "Gleich",
                    if (i % 2 ==
                        0
                    ) {
                        pt
                    } else {
                        qq
                    },
                ).also { id -> p?.let { set(id, "priority = $it") } }
            }
        val sorts = listOf(QuerySort(QuerySortField.PRIORITY), QuerySort(QuerySortField.PRIORITY, true))
        for (sort in sorts) {
            for (limit in listOf(1, 2, 4)) {
                val rows = search.pages(anna, null, null, listOf(sort, QuerySort(QuerySortField.TITLE, true)), limit)
                assertThat(rows.map { it.id }).containsExactlyInAnyOrderElementsOf(all)
                assertThat(rows.takeLast(3)).allMatch { it.priority == null }
                val given = rows.mapNotNull { it.priority }
                assertThat(given).isEqualTo(if (sort.descending) given.sortedDescending() else given.sorted())
            }
        }
    }

    @Test
    fun `a ticket that changes between two pages disturbs no other`() {
        val items = List(6) { item("Ticket $it") }
        val byTitle = listOf(QuerySort(QuerySortField.TITLE))
        val first = search.run(anna, pt.id, null, byTitle, limit = 3)
        assertThat(first.rows.map { it.id }).isEqualTo(items.take(3))

        set(items[2], "title = 'Ticket 9'")
        set(items[4], "title = 'Ticket 0a'")
        val second = search.run(anna, pt.id, null, byTitle, limit = 3, after = first.next)
        // items[2] ist gewandert und erscheint erneut, items[4] rutscht vor die Grenze; alle anderen genau einmal.
        assertThat(second.rows.map { it.id }).containsExactly(items[3], items[5], items[2])

        // Die Zeile am Cursor selbst verschwindet.
        jdbc
            .sql(
                "UPDATE work_item_workflow SET status_id = :done WHERE work_item_id = :id",
            ).param("done", done)
            .param("id", items[2])
            .update()
        val open = condition(Fixed.STATUS, QueryOp.EQ, text(open))
        val page = search.run(anna, pt.id, open, limit = 2)
        jdbc
            .sql("UPDATE work_item_workflow SET status_id = :done WHERE work_item_id = :id")
            .param("done", done)
            .param("id", page.rows.last().id)
            .update()
        assertThat(search.run(anna, pt.id, open, limit = 2, after = page.next).rows.map { it.id }).containsExactly(items[3], items[4])
    }

    @Test
    fun `a cursor of another query, order or scope is refused`() {
        repeat(3) { item() }
        val sort = listOf(QuerySort(QuerySortField.TITLE))
        val cursor = search.run(anna, pt.id, null, sort, limit = 1).next!!
        assertThat(search.run(anna, pt.id, null, sort, limit = 2, after = cursor).rows).hasSize(2)
        val calls =
            listOf(
                { search.run(anna, null, null, sort, after = cursor) },
                { search.run(anna, qq.id, null, sort, after = cursor) },
                { search.run(anna, pt.id, null, after = cursor) },
                { search.run(anna, pt.id, matching("item"), sort, after = cursor) },
                { search.run(anna, pt.id, null, sort, after = cursor.reversed()) },
                { search.run(anna, pt.id, null, sort, after = "\u0000") },
            )
        for (call in calls) {
            val e = failure { call() }
            assertThat(listOf(e.key, e.status, e.path)).containsExactly("query.cursorInvalid", 400, "after")
        }
    }

    @Test
    fun `the count ends at ten thousand`() {
        jdbc
            .sql(
                """
                WITH new AS (
                    INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id)
                    SELECT gen_random_uuid(), :project, g, :type, 'T', CAST(g::text AS ltree), :level FROM generate_series(1, 10001) g
                    RETURNING id, project_id
                )
                SELECT count(*) FROM new
                """.trimIndent(),
            ).param("project", pt.id)
            .param("type", task)
            .param("level", pt.securityLevelIds[0])
            .query(Long::class.java)
            .single()
        jdbc
            .sql(
                "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                    "SELECT id, project_id, :open, :version FROM work_item",
            ).param("open", open)
            .param("version", version)
            .update()
        assertThat(search.run(anna, null, null, limit = 1).count).isEqualTo(SearchCount(10_000, true))
        val exactly = condition(Fixed.NUMBER, QueryOp.LE, number("10000"))
        assertThat(search.run(anna, null, exactly, limit = 1).count).isEqualTo(SearchCount(10_000, false))
    }

    @Test
    fun `text of the request is only ever a value`() {
        val note = data.field("note", "text")
        data.binding(task, note)
        val items = attacks.map { item(it) }
        attacks.zip(items).forEach { (attack, id) ->
            jdbc
                .sql("UPDATE work_item SET custom = jsonb_build_object(CAST(:field AS text), CAST(:text AS text)) WHERE id = :id")
                .param("field", "$note")
                .param("text", attack)
                .param("id", id)
                .update()
        }
        val tables = jdbc.sql("SELECT count(*) FROM pg_tables").query(Long::class.java).single()
        for ((attack, id) in attacks.zip(items)) {
            for (field in listOf(Fixed.TITLE, Custom(note))) {
                assertThat(ids(condition(field, QueryOp.EQ, text(attack)))).describedAs(attack).containsExactly(id)
                assertThat(ids(condition(field, QueryOp.CONTAINS, text(attack.drop(1))))).describedAs(attack).contains(id)
            }
            // Als Suchtext, Cursor und Name darf jeder nur Treffer oder einen bekannten Fehler ergeben.
            runCatching { ids(matching(attack)) }.onFailure { assertThat((it as QueryException).key).isEqualTo("query.textEmpty") }
            assertThat(failure { search.run(anna, null, null, after = attack) }.key).isEqualTo("query.cursorInvalid")
            val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(attack.toByteArray())
            assertThat(failure { search.run(anna, null, null, after = encoded) }.key).isEqualTo("query.cursorInvalid")
            assertThat(search.people(Actor.human(anna), null, attack)).isEmpty()
        }
        assertThat(ids(condition(Fixed.TITLE, QueryOp.CONTAINS, text("%")))).containsExactly(items[attacks.indexOf("100%")])
        assertThat(jdbc.sql("SELECT count(*) FROM pg_tables").query(Long::class.java).single()).isEqualTo(tables)
        assertThat(ids(null)).isEqualTo(items)
    }

    @Test
    fun `the widest and deepest allowed tree runs`() {
        val item = item()
        val leaf = condition(Fixed.TITLE, QueryOp.EQ, text("item"))
        val wide = QueryNode.Or(List(50) { condition(Fixed.PROJECT, QueryOp.IN, QueryValue.Many(List(100) { text(UUID.randomUUID()) })) })
        assertThat(ids(wide)).isEmpty()
        assertThat(ids(QueryNode.Not(wide))).containsExactly(item)
        assertThat(ids(QueryNode.And(List(50) { leaf }))).containsExactly(item)
        assertThat(ids(QueryNode.Not(QueryNode.Not(QueryNode.Not(QueryNode.Not(leaf)))))).containsExactly(item)
    }

    @Test
    fun `fields name types, states, projects and options`() {
        val local = data.type("local", projectId = qq.id)
        val color = data.field("color", "select")
        val red = data.option(color, "Rot", 0)
        val old = data.option(color, "Alt", 1)
        jdbc.sql("UPDATE field_option SET archived = true WHERE id = :id").param("id", old).update()
        val own = data.field("own", "number", qq.id)
        val definition = data.workflowDefinition("flow", qq.id)
        val state = UUID.randomUUID()
        jdbc
            .sql(
                "INSERT INTO workflow_status (id, definition_id, key, name, category, is_end) " +
                    "VALUES (:id, :definition, 'open', 'Neu', 'open', false)",
            ).param("id", state)
            .param("definition", definition)
            .update()

        fun fields(project: UUID?) = search.fields(Actor.human(anna), project).associateBy { it.field }
        val inPt = fields(pt.id)
        val inQq = fields(qq.id)
        val across = fields(null)

        assertThat(across.keys.take(Fixed.entries.size)).isEqualTo(Fixed.entries.toList())
        assertThat(inPt.keys - Fixed.entries.toSet()).containsExactly(Custom(color))
        assertThat(inQq.keys - Fixed.entries.toSet()).containsExactly(Custom(color), Custom(own))
        assertThat(across.keys - Fixed.entries.toSet()).containsExactly(Custom(color))
        assertThat(inQq.getValue(Custom(own)).ops).contains(QueryOp.LT)
        across.getValue(Custom(color)).let {
            assertThat(it.name).isEqualTo("color")
            assertThat(it.options).containsExactly(QueryOption(red, "Rot"), QueryOption(old, "Alt", archived = true))
        }
        assertThat(across.getValue(Fixed.PROJECT).options).containsExactly(QueryOption(pt.id, "PT"), QueryOption(qq.id, "QQ"))
        assertThat(inPt.getValue(Fixed.PROJECT).options).containsExactly(QueryOption(pt.id, "PT"))
        assertThat(inPt.getValue(Fixed.TYPE).options).containsExactly(QueryOption(task, "task"))
        assertThat(
            across.getValue(Fixed.TYPE).options,
        ).containsExactly(QueryOption(task, "task"), QueryOption(local, "local", project = "QQ"))
        val foreign = QueryOption(state, "Neu", category = StatusCategory.OPEN, workflow = "flow", project = "QQ")
        val global = QueryOption(done, "done", category = StatusCategory.DONE, workflow = "default")
        assertThat(inPt.getValue(Fixed.STATUS).options).contains(global).doesNotContain(foreign)
        assertThat(across.getValue(Fixed.STATUS).options).contains(global).endsWith(foreign)
        assertThat(inQq.getValue(Fixed.STATUS).options).isEqualTo(across.getValue(Fixed.STATUS).options)
    }

    @Test
    fun `people are the accounts that may view, by name`() {
        fun person(
            login: String,
            name: String,
            project: UUID?,
        ): UUID {
            val user = data.user(login)
            jdbc
                .sql("UPDATE app_user SET display_name = :name WHERE id = :id")
                .param("name", name)
                .param("id", user)
                .update()
            if (project != null) {
                val group = data.group("group-$login")
                data.groupMember(group, user)
                data.member(project, jdbc.sql("SELECT id FROM role").query(UUID::class.java).single()!!, group)
            }
            return user
        }
        val zoe = person("zoe", "Zoé Übel", pt.id)
        val ben = person("ben", "ben 100%", qq.id)
        person("carl", "Carl", null)
        jdbc.sql("UPDATE app_user SET status = 'locked' WHERE id = :id").param("id", zoe).update()

        fun people(
            project: UUID?,
            text: String? = null,
        ) = search.people(Actor.human(anna), project, text).map { it.displayName }
        assertThat(people(null)).containsExactly("anna", "ben 100%", "Zoé Übel")
        assertThat(people(pt.id)).containsExactly("anna", "Zoé Übel")
        assertThat(people(qq.id)).containsExactly("anna", "ben 100%")
        assertThat(people(null, " übel ")).containsExactly("Zoé Übel")
        assertThat(people(null, "%")).containsExactly("ben 100%")
        assertThat(people(null, "_")).isEmpty()
        assertThat(people(null, " ")).hasSize(3)
        // Der Anmeldename ist nicht zu erraten.
        assertThat(people(null, "zoe")).isEmpty()
        listOf("x".repeat(201) to QueryProblem.TOO_LONG, "\u0000" to QueryProblem.INVALID_CHARACTERS).forEach { (text, problem) ->
            val e = failure { people(null, text) }
            assertThat(listOf(e.key, e.status, e.path, e.problem)).containsExactly("query.invalid", 400, "text", problem)
        }
        assertThat(search.people(Actor.human(ben), null, null).map { it.displayName }).containsExactly("anna", "ben 100%")
        repeat(60) { person("many$it", "Viele ${100 + it}", pt.id) }
        assertThat(people(pt.id, "viele")).hasSize(50).startsWith("Viele 100").endsWith("Viele 149")
    }

    /** Eine Sperre hält die Abfrage beliebig lange auf; nur die Zeitgrenze beendet sie. */
    private fun <T> whileLocked(
        table: String = "work_item",
        block: () -> T,
    ): T =
        dataSource.connection.use { c ->
            c.autoCommit = false
            try {
                c.createStatement().use { it.execute("LOCK TABLE $table IN ACCESS EXCLUSIVE MODE") }
                block()
            } finally {
                c.rollback()
                c.autoCommit = true
            }
        }

    @Test
    fun `a query over its time is refused and frees its places`() {
        item()
        val limited = searchAt(limits = SearchLimits(perServer = 1, perAccount = 1, wait = Duration.ZERO, time = Duration.ofMillis(300)))
        repeat(3) {
            whileLocked {
                val e = failure { limited.run(anna, null, null) }
                assertThat(e.key to e.status).isEqualTo("query.tooSlow" to 422)
            }
            assertThat(limited.run(anna, null, null).rows).hasSize(1)
        }
        for (call in listOf({ limited.fields(Actor.human(anna), null) }, { limited.people(Actor.human(anna), null, null) })) {
            whileLocked("app_user, work_item_type") { assertThat(failure { call() }.key).isEqualTo("query.tooSlow") }
        }
        // Andere Fehler geben die Plätze auch frei, und keine Verbindung behält die Zeitgrenze.
        repeat(3) { failure { limited.run(anna, null, matching("!!!")) } }
        assertThat(limited.run(anna, null, null).rows).hasSize(1)
        val connections = List((dataSource as HikariDataSource).maximumPoolSize) { dataSource.connection }
        try {
            connections.forEach { c ->
                c.createStatement().use { s ->
                    s.executeQuery("SHOW statement_timeout").use {
                        it.next()
                        assertThat(it.getString(1)).isEqualTo("0")
                    }
                }
            }
        } finally {
            connections.forEach { it.close() }
        }
    }

    @Test
    fun `fields and people take the same places as a search and always free them`() {
        item()
        val actor = Actor.human(anna)
        val limited = searchAt(limits = SearchLimits(perServer = 1, perAccount = 1, wait = Duration.ZERO, time = Duration.ofSeconds(30)))
        val calls: Map<String, (WorkItemSearch, UUID?) -> Any> =
            mapOf(
                "search" to { target, project -> target.run(anna, project, null) },
                "fields" to { target, project -> target.fields(actor, project) },
                "people" to { target, project -> target.people(actor, project, null) },
                "agents" to { target, project -> target.agents(actor, project, null) },
            )
        Executors.newVirtualThreadPerTaskExecutor().use { threads ->
            for ((name, call) in calls) {
                // Die Sperre trifft Tickets, Typen und Konten; so hält jeder der drei Aufrufe seinen Platz, bis sie fällt.
                val running =
                    whileLocked("work_item, work_item_type, app_user") {
                        val first = threads.submit(Callable { call(limited, null) })
                        awaitWaiting(1)
                        for ((other, refused) in calls) {
                            val e = failure { refused(limited, null) }
                            assertThat(e.key to e.status).describedAs("$other neben $name").isEqualTo("query.tooMany" to 429)
                        }
                        first
                    }
                running.get(20, TimeUnit.SECONDS)
            }
        }

        val short = searchAt(limits = SearchLimits(perServer = 1, perAccount = 1, wait = Duration.ZERO, time = Duration.ofMillis(300)))
        for (call in calls.values) {
            repeat(2) { call(short, null) }
            repeat(2) { assertThat(failure { call(short, UUID.randomUUID()) }.key).isEqualTo("project.notFound") }
            repeat(2) {
                whileLocked("work_item, work_item_type, app_user") {
                    assertThat(failure { call(short, null) }.key).isEqualTo("query.tooSlow")
                }
            }
        }
        repeat(2) { assertThat(failure { short.people(actor, null, "\u0000") }.key).isEqualTo("query.invalid") }
        assertThat(short.run(anna, null, null).rows).hasSize(1)
    }

    /** Eine Uhr, die bei jeder Frage um [step] weitergeht: Jede Anweisung kostet damit gleich viel, ohne dass der Test wartet. */
    @Test
    fun `rows and count share one time limit`() {
        item()
        var now = 0L
        var step = 0L

        val limited = searchAt(limits = SearchLimits(perServer = 1, nanoTime = { (now + step).also { now = it } }))

        fun asked(count: Boolean): Long {
            step = 1
            val before = now
            limited.search(Actor.human(anna), null, WorkItemQuery(count = count))
            return now - before
        }
        val rowsOnly = asked(count = false)
        assertThat(asked(count = true)).isGreaterThan(rowsOnly)

        step = Duration.ofSeconds(5).toNanos() / rowsOnly
        limited.search(Actor.human(anna), null, WorkItemQuery(count = false))
        assertThat(failure { limited.search(Actor.human(anna), null, WorkItemQuery(count = true)) }.key).isEqualTo("query.tooSlow")
    }

    @Test
    fun `every read gets only the time that is left`() {
        item()
        val given = mutableListOf<Pair<String, Int>>()

        fun note(name: String) {
            val time = jdbc.sql("SELECT setting FROM pg_settings WHERE name = 'statement_timeout'").query(Int::class.java).single()
            // Felder und ihre Auswahl sind zwei Anweisungen, ebenso ein Projekt; jede bekommt die Hälfte.
            given += name to if (name == "fields" || name == "project") 2 * time else time
        }
        val watchedAccess =
            object : ProjectAccess by access {
                override fun can(
                    actor: Actor,
                    projectId: UUID,
                    action: PermissionAction,
                ) = note("can").let { access.can(actor, projectId, action) }

                override fun visibleProjects(actor: Actor) = note("visible").let { access.visibleProjects(actor) }
            }
        val watchedFields =
            object : Fields by fields {
                override fun usableIn(
                    projectId: UUID,
                    withUsage: Boolean,
                ) = note("fields").let { fields.usableIn(projectId, withUsage) }
            }
        val watchedProjects =
            object : Projects by projects {
                override fun find(id: UUID) = note("project").let { projects.find(id) }
            }
        var now = 0L
        val limits = SearchLimits(perServer = 1, nanoTime = { (now + 10_000_000).also { now = it } })
        val watched = searchAt(limits = limits, fields = watchedFields, access = watchedAccess, projects = watchedProjects)
        val actor = Actor.human(anna)
        val calls: List<Pair<List<String>, () -> Any>> =
            listOf(
                listOf("can", "fields") to { watched.search(actor, pt.id, WorkItemQuery(matching("item"))) },
                listOf("fields", "visible") to { watched.search(actor, null, WorkItemQuery()) },
                listOf("can", "project", "fields") to { watched.fields(actor, pt.id) },
                listOf("visible", "fields") to { watched.fields(actor, null) },
            )
        for ((names, call) in calls) {
            given.clear()
            call()
            assertThat(given.map { it.first }).isEqualTo(names)
            assertThat(given.map { it.second }).allMatch { it in 1..4_990 }.isSortedAccordingTo(reverseOrder()).doesNotHaveDuplicates()
        }
    }

    @Test
    fun `three queries of an account run at once, the fourth waits without a connection`() {
        item()
        val ben = data.user("ben")
        val pool = dataSource as HikariDataSource
        val limited = searchAt(limits = SearchLimits(perServer = 4, wait = Duration.ofMillis(100), time = Duration.ofSeconds(30)))
        Executors.newVirtualThreadPerTaskExecutor().use { threads ->
            fun start(user: UUID): Future<SearchPage> = threads.submit(Callable { limited.run(user, null, null) })
            val running =
                whileLocked {
                    val three = List(3) { start(anna) }
                    awaitWaiting(3)
                    val busy = pool.hikariPoolMXBean.activeConnections
                    val e = failure { limited.run(anna, null, null) }
                    assertThat(e.key to e.status).isEqualTo("query.tooMany" to 429)
                    assertThat(pool.hikariPoolMXBean.activeConnections).isEqualTo(busy)

                    val other = start(ben)
                    awaitWaiting(4)
                    assertThat(failure { limited.run(data.user("carl"), null, null) }.key).isEqualTo("query.tooMany")
                    three + other
                }
            running.forEach { it.get(20, TimeUnit.SECONDS) }
        }
        assertThat(limited.run(anna, null, null).rows).hasSize(1)
    }

    private fun awaitWaiting(count: Int) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (true) {
            val waiting = jdbc.sql("SELECT count(DISTINCT pid) FROM pg_locks WHERE NOT granted").query(Int::class.java).single()
            if (waiting == count) return
            assertThat(System.nanoTime()).describedAs("$waiting statt $count warten auf die Sperre").isLessThan(deadline)
            Thread.sleep(20)
        }
    }

    private companion object {
        val attacks =
            listOf(
                "'; DROP TABLE work_item; --",
                "x' OR '1'='1",
                "\\' OR 1=1 --",
                ":userId",
                ":p0 ?? ? ::text",
                "$1 $$ \$tag\$",
                "100%",
                "a_b\\_c",
                "\"} , {\"x\":\"",
                "' & !'a' | :*",
                "/* */ -- x",
            )
    }
}
