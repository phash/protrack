package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.project.PermissionAction.CREATE
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.project.Projects
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.TestData
import org.protrack.testsupport.whileOpen
import org.protrack.workitem.internal.ActivityField
import org.protrack.workitem.internal.ActivityLog
import org.protrack.workitem.internal.RichText
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class WorkItemsIT : PostgresTestBase() {
    @Autowired lateinit var items: WorkItems

    @Autowired lateinit var projects: Projects

    @Autowired lateinit var activityLog: ActivityLog

    @Autowired lateinit var types: WorkItemTypes

    @Autowired lateinit var transactions: PlatformTransactionManager

    private data class Entry(
        val field: String,
        val old: String?,
        val new: String?,
        val actorKind: String,
        val principalId: UUID?,
        val tokenId: UUID?,
        val cause: String,
        val causeItem: UUID?,
        val commentId: UUID?,
    )

    private lateinit var project: TestData.ProjectIds
    private lateinit var schemeLevels: List<UUID>
    private lateinit var epic: UUID
    private lateinit var story: UUID
    private lateinit var subtask: UUID

    /** Ansehen, anlegen und bearbeiten bis „internal“ (Rang 1). */
    private lateinit var memberId: UUID
    private lateinit var member: Actor

    /** Nur ansehen, bis „internal“. */
    private lateinit var reader: Actor

    /** Alle Rechte nur bis „public“, ansehen bis „secret“. */
    private lateinit var mixed: Actor

    /** Anlegen und bearbeiten ohne „ansehen“. */
    private lateinit var blind: Actor

    @BeforeEach
    fun scenario() {
        val memberRole = data.role("member")
        val readerRole = data.role("reader")
        val writerRole = data.role("writer")
        val watcherRole = data.role("watcher")
        val blindRole = data.role("blind")
        val permissions =
            data.permissionScheme(
                "std",
                mapOf(
                    memberRole to setOf(VIEW, CREATE, EDIT),
                    readerRole to setOf(VIEW),
                    writerRole to setOf(VIEW, CREATE, EDIT),
                    watcherRole to setOf(VIEW),
                    blindRole to setOf(CREATE, EDIT),
                ),
            )
        val levels =
            data.securityScheme(
                "std",
                listOf("public", "internal", "secret"),
                mapOf(memberRole to 1, readerRole to 1, watcherRole to 2, blindRole to 2),
            )
        schemeLevels = levels.levelIds
        project = data.project("PT", permissions, levels.id)
        memberId = userWith("member", memberRole)
        member = Actor.human(memberId)
        reader = Actor.human(userWith("reader", readerRole))
        mixed = Actor.human(userWith("mixed", writerRole, watcherRole))
        blind = Actor.human(userWith("blind", blindRole))
        epic = data.type("epic", setOf("container"))
        story = data.type("story", parents = setOf(epic))
        subtask = data.type("subtask", setOf("subitem"), parents = setOf(story))
    }

    private fun userWith(
        login: String,
        vararg roles: UUID,
    ): UUID {
        val user = data.user(login)
        val group = data.group("$login-g")
        data.groupMember(group, user)
        roles.forEach { data.member(project.id, it, group) }
        return user
    }

    /** Agent im Auftrag von `member` mit einem Token für alles, was Tokens dürfen. */
    private fun agent(): Actor {
        data.agentLimit(project.id)
        return Actor.agent(memberId, data.token(memberId))
    }

    private fun level(rank: Int) = project.securityLevelIds[rank]

    private fun defaultLevel(rank: Int) = projects.setDefaultLevel(project.id, schemeLevels[rank])

    private fun failure(block: () -> Unit) = catchThrowableOfType(WorkItemException::class.java) { block() }?.let { it.key to it.status }

    private fun create(
        typeId: UUID = story,
        title: String = "Ticket",
        description: String? = null,
        parentNumber: Long? = null,
        ownerId: UUID? = null,
        priority: Int? = null,
        actor: Actor = member,
    ) = items.create(actor, project.id, NewWorkItem(typeId, title, description, parentNumber, ownerId, priority))

    private fun update(
        item: WorkItem,
        change: WorkItemChange,
        actor: Actor = member,
        revision: Long = item.revision,
    ) = items.update(actor, item.projectId, item.number, revision, change)

    /** Legt ein Ticket an den Diensten vorbei an, zum Beispiel mit einer Stufe, die der Anlegende nicht sähe. */
    private fun rawItem(
        rank: Int,
        parentId: UUID? = null,
        typeId: UUID = story,
    ): Long =
        jdbc
            .sql("SELECT number FROM work_item WHERE id = :id")
            .param("id", data.workItem(project.id, typeId, level(rank), parentId))
            .query(Long::class.java)
            .single()

    private fun count(table: String) = jdbc.sql("SELECT count(*) FROM $table").query(Long::class.java).single()

    private fun history(item: WorkItem): List<Entry> =
        jdbc
            .sql(
                """
                SELECT field, old_value::text AS old, new_value::text AS new, actor_kind, principal_id, token_id, cause_kind,
                       cause_work_item_id, comment_id
                  FROM activity WHERE work_item_id = :id ORDER BY created_at
                """.trimIndent(),
            ).param("id", item.id)
            .query { rs, _ ->
                Entry(
                    rs.getString("field"),
                    rs.getString("old"),
                    rs.getString("new"),
                    rs.getString("actor_kind"),
                    rs.getObject("principal_id", UUID::class.java),
                    rs.getObject("token_id", UUID::class.java),
                    rs.getString("cause_kind"),
                    rs.getObject("cause_work_item_id", UUID::class.java),
                    rs.getObject("comment_id", UUID::class.java),
                )
            }.list()

    private fun direct(
        field: String,
        old: String?,
        new: String?,
        principalId: UUID? = memberId,
    ) = Entry(field, old, new, "human", principalId, null, "direct", null, null)

    @Test
    fun `create without parent takes the default level of the project`() {
        defaultLevel(1)

        val item = create(epic, "  Ein Epic \n", "**fett**", ownerId = memberId, priority = 2)

        assertThat(item).isEqualTo(
            WorkItem(
                id = item.id,
                projectId = project.id,
                number = 1,
                typeId = epic,
                title = "Ein Epic",
                description = "**fett**",
                descriptionHtml = "<p><strong>fett</strong></p>\n",
                parentId = null,
                parentNumber = null,
                path = "1",
                ownerId = memberId,
                reporterId = memberId,
                priority = 2,
                securityLevelId = level(1),
                revision = 1,
            ),
        )
        assertThat(items.find(member, project.id, 1)).isEqualTo(item)
        assertThat(history(item)).containsExactly(direct("created", null, null))
        val version = jdbc.sql("SELECT render_version FROM work_item").query(Int::class.java).single()
        assertThat(version).isEqualTo(RichText.VERSION.toInt())
    }

    @Test
    fun `create below a parent takes path and level of the parent`() {
        defaultLevel(1)
        val root = create(epic)
        defaultLevel(0)
        create()

        val child = create(parentNumber = root.number)
        val grandchild = create(subtask, parentNumber = child.number)

        assertThat(child.number).isEqualTo(3)
        assertThat(child.path).isEqualTo("1.3")
        assertThat(child.parentId).isEqualTo(root.id)
        assertThat(child.parentNumber).isEqualTo(1)
        assertThat(child.securityLevelId).isEqualTo(level(1))
        assertThat(grandchild.path).isEqualTo("1.3.4")
        assertThat(grandchild.parentNumber).isEqualTo(3)
        assertThat(grandchild.securityLevelId).isEqualTo(level(1))
        assertThat(history(grandchild)).containsExactly(direct("created", null, null))
    }

    @Test
    fun `an agent is recorded with its principal and token`() {
        val agent = agent()
        val token = agent.tokenId

        val item = create(actor = agent)
        update(item, WorkItemChange(priority = Change.Set(1)), agent)

        assertThat(item.reporterId).isEqualTo(memberId)
        assertThat(history(item)).allMatch { it.actorKind == "agent" && it.principalId == memberId && it.tokenId == token }.hasSize(2)
    }

    @Test
    fun `the system has no rights of its own`() {
        val item = create()

        assertThat(failure { create(actor = Actor.SYSTEM) }).isEqualTo("project.notFound" to 404)
        assertThat(failure { items.find(Actor.SYSTEM, project.id, item.number) }).isEqualTo("project.notFound" to 404)
    }

    @Test
    fun `type rules`() {
        val other = data.projectWithLevels("QQ").id
        val foreign = data.type("foreign", projectId = other)
        val own = data.type("own", parents = setOf(epic), projectId = project.id)
        val root = create(epic)
        val child = create(own, parentNumber = root.number)

        assertThat(child.typeId).isEqualTo(own)
        assertThat(failure { create(foreign) }).isEqualTo("type.notFound" to 404)
        assertThat(failure { create(UUID.randomUUID()) }).isEqualTo("type.notFound" to 404)
        assertThat(failure { create(subtask) }).isEqualTo("workItem.typeNotRoot" to 409)
        assertThat(failure { create(subtask, parentNumber = root.number) }).isEqualTo("workItem.typeNotAllowedHere" to 409)
        assertThat(failure { create(epic, parentNumber = root.number) }).isEqualTo("workItem.typeNotAllowedHere" to 409)
        assertThat(count("work_item")).isEqualTo(2)
        assertThat(count("activity")).isEqualTo(2)
    }

    @Test
    fun `create needs the right up to the resulting level`() {
        assertThat(failure { create(actor = reader) }).isEqualTo("auth.forbidden" to 403)
        assertThat(failure { create(actor = blind) }).isEqualTo("project.notFound" to 404)
        assertThat(create(actor = mixed).securityLevelId).isEqualTo(level(0))

        // Sichtbar, aber „anlegen“ reicht nur bis „public“.
        defaultLevel(1)
        assertThat(failure { create(actor = mixed) }).isEqualTo("auth.forbidden" to 403)
        val internal = rawItem(1, typeId = epic)
        assertThat(failure { create(parentNumber = internal, actor = mixed) }).isEqualTo("auth.forbidden" to 403)

        defaultLevel(2)
        assertThat(failure { create() }).isEqualTo("workItem.levelNotVisible" to 409)
    }

    @Test
    fun `an invisible parent answers like a missing one`() {
        val secret = rawItem(2, typeId = epic)

        assertThat(failure { create(parentNumber = 999) }).isEqualTo("workItem.notFound" to 404)
        assertThat(failure { create(parentNumber = secret) }).isEqualTo("workItem.notFound" to 404)
        // Auch dann, wenn der Typ nicht passt.
        assertThat(failure { create(UUID.randomUUID(), parentNumber = secret) }).isEqualTo("workItem.notFound" to 404)
        assertThat(failure { create(UUID.randomUUID(), parentNumber = 999) }).isEqualTo("workItem.notFound" to 404)
    }

    @Test
    fun `a parent of another project is missing`() {
        val other = data.projectWithLevels("QQ")
        repeat(3) { data.workItem(other.id, epic, other.securityLevelIds[0]) }

        assertThat(failure { create(parentNumber = 2) }).isEqualTo("workItem.notFound" to 404)
    }

    @Test
    fun `invalid input is refused on create and update`() {
        val item = create()
        val cases =
            listOf(
                Triple("", null, null) to "workItem.titleInvalid",
                Triple(" \t\n", null, null) to "workItem.titleInvalid",
                Triple("\u0085", null, null) to "workItem.titleInvalid",
                Triple("x".repeat(256), null, null) to "workItem.titleInvalid",
                Triple("a\u0000b", null, null) to "request.invalid",
                Triple("x", "a\u0000b", null) to "request.invalid",
                Triple("a\uD83D", null, null) to "request.invalid",
                Triple("x", "\uDE00b", null) to "request.invalid",
                Triple("x", "x".repeat(100_001), null) to "workItem.descriptionTooLong",
                Triple("x", null, 0) to "workItem.priorityInvalid",
                Triple("x", null, 6) to "workItem.priorityInvalid",
                Triple("x", null, 65_537) to "workItem.priorityInvalid",
            )
        cases.forEach { (input, key) ->
            val (title, description, priority) = input
            assertThat(failure { create(title = title, description = description, priority = priority) }).isEqualTo(key to 400)
            val change = WorkItemChange(Change.Set(title), Change.Set(description), Change.Keep, Change.Set(priority))
            assertThat(failure { update(item, change) }).isEqualTo(key to 400)
        }
        assertThat(count("work_item")).isEqualTo(1)
        assertThat(items.find(member, project.id, item.number)).isEqualTo(item)
    }

    @Test
    fun `limits count characters after trimming`() {
        // Ein Zeichen außerhalb der BMP belegt zwei Char, zählt aber wie in PostgreSQL einfach.
        val title = "\uD83D\uDE00".repeat(255)
        val description = "\uD83D\uDE00".repeat(100_000)

        val item = create(title = "  $title  ", description = description)

        assertThat(item.title).isEqualTo(title)
        assertThat(item.description).isEqualTo(description)
    }

    @Test
    fun `find hides invisible tickets and projects`() {
        val public = rawItem(0)
        val secret = rawItem(2)

        assertThat(items.find(reader, project.id, public).number).isEqualTo(public)
        assertThat(failure { items.find(member, project.id, secret) }).isEqualTo("workItem.notFound" to 404)
        assertThat(failure { items.find(member, project.id, 999) }).isEqualTo("workItem.notFound" to 404)
        assertThat(items.find(mixed, project.id, secret).number).isEqualTo(secret)
        assertThat(failure { items.find(blind, project.id, public) }).isEqualTo("project.notFound" to 404)
        assertThat(failure { items.find(member, UUID.randomUUID(), public) }).isEqualTo("project.notFound" to 404)
    }

    @Test
    fun `the admin flag opens nothing`() {
        val item = create()
        val admin = data.user("admin")
        jdbc.sql("UPDATE app_user SET is_admin = true WHERE id = :id").param("id", admin).update()
        val actor = Actor.human(admin)

        assertThat(failure { items.find(actor, project.id, item.number) }).isEqualTo("project.notFound" to 404)
        assertThat(failure { items.roots(actor, project.id, null, 10) }).isEqualTo("project.notFound" to 404)
        assertThat(failure { items.children(actor, project.id, item.number, null, 10) }).isEqualTo("project.notFound" to 404)
        assertThat(failure { create(actor = actor) }).isEqualTo("project.notFound" to 404)
        assertThat(failure { update(item, WorkItemChange(title = Change.Set("x")), actor) }).isEqualTo("project.notFound" to 404)
    }

    @Test
    fun `roots are paged by number and hide children and invisible tickets`() {
        val a = create(epic)
        create(parentNumber = a.number)
        val b = create()
        rawItem(2)
        val c = create()
        val other = data.projectWithLevels("QQ")
        data.workItem(other.id, story, other.securityLevelIds[0])

        assertThat(items.roots(member, project.id, null, 100)).containsExactly(a.summary(), b.summary(), c.summary())
        assertThat(items.roots(member, project.id, null, 2)).containsExactly(a.summary(), b.summary())
        assertThat(items.roots(member, project.id, b.number, 2)).containsExactly(c.summary())
        assertThat(items.roots(member, project.id, c.number, 1)).isEmpty()
        listOf(0, 101).forEach { limit ->
            assertThat(failure { items.roots(member, project.id, null, limit) }).isEqualTo("request.invalid" to 400)
        }
        assertThat(failure { items.roots(blind, project.id, null, 10) }).isEqualTo("project.notFound" to 404)
    }

    @Test
    fun `children are the direct children by number`() {
        val root = create(epic)
        val a = create(parentNumber = root.number)
        create(subtask, parentNumber = a.number)
        val b = create(parentNumber = root.number)
        val secret = rawItem(2, typeId = epic)

        assertThat(items.children(reader, project.id, root.number, null, 100)).containsExactly(a.summary(), b.summary())
        assertThat(items.children(reader, project.id, b.number, null, 100)).isEmpty()
        assertThat(failure { items.children(reader, project.id, secret, null, 100) }).isEqualTo("workItem.notFound" to 404)
        assertThat(failure { items.children(reader, project.id, 999, null, 100) }).isEqualTo("workItem.notFound" to 404)
    }

    /** Kinder einer anderen Stufe gibt es nur an den Diensten vorbei; hier zeigen sie, dass die Seite erst nach den Rechten zugeschnitten wird. */
    @Test
    fun `children are paged by number, and a full page never shows that something is hidden`() {
        val root = create(epic)
        val seen = mutableListOf<WorkItem>()
        repeat(4) {
            seen += create(parentNumber = root.number)
            hideChild(create(parentNumber = root.number))
        }
        create(subtask, parentNumber = seen[0].number)

        fun page(
            after: Long?,
            limit: Int,
        ) = items.children(member, project.id, root.number, after, limit)
        val all = seen.map { it.summary() }
        assertThat(page(null, 100)).isEqualTo(all)
        for (limit in 1..5) {
            val pages = generateSequence(page(null, limit)) { p -> page(p.last().number, limit).ifEmpty { null } }.take(20).toList()
            assertThat(pages.dropLast(1)).describedAs("$limit").allMatch { it.size == limit }
            assertThat(pages.flatten()).describedAs("$limit").isEqualTo(all)
        }
        // Eine verborgene Nummer als Anfang verhält sich wie eine, die es nicht gibt.
        assertThat(page(seen[0].number + 1, 2)).isEqualTo(all.subList(1, 3))
        assertThat(page(9_999, 2)).isEmpty()
        listOf(0, 101).forEach { assertThat(failure { page(null, it) }).isEqualTo("request.invalid" to 400) }
    }

    /** Ein Trigger verbietet ein Kind, das strenger ist als sein Elternteil; für diese Transaktion gilt er nicht. */
    private fun hideChild(item: WorkItem) {
        TransactionTemplate(transactions).executeWithoutResult {
            jdbc.sql("SET LOCAL session_replication_role = replica").update()
            jdbc
                .sql("UPDATE work_item SET security_level_id = :level WHERE id = :id")
                .param("level", project.securityLevelIds[2])
                .param("id", item.id)
                .update()
        }
    }

    private fun WorkItem.summary() =
        WorkItemSummary(
            id,
            projectId,
            number,
            typeId,
            title,
            parentId,
            parentNumber,
            path,
            ownerId,
            reporterId,
            priority,
            securityLevelId,
            revision,
            fields,
        )

    @Test
    fun `update writes one entry per changed field`() {
        val other = userWith("other", jdbc.sql("SELECT id FROM role WHERE key = 'reader'").query(UUID::class.java).single())
        val item = create(title = "Alt", description = "alt \"1\"", priority = 3)

        val changed =
            update(
                item,
                WorkItemChange(Change.Set(" Neu "), Change.Set("*neu*"), Change.Set(other), Change.Set(1)),
            )

        assertThat(changed).isEqualTo(
            item.copy(
                title = "Neu",
                description = "*neu*",
                descriptionHtml = "<p><em>neu</em></p>\n",
                ownerId = other,
                priority = 1,
                revision = 2,
            ),
        )
        assertThat(items.find(member, project.id, item.number)).isEqualTo(changed)
        assertThat(history(item).drop(1)).containsExactly(
            direct("title", "\"Alt\"", "\"Neu\""),
            direct("description", "\"alt \\\"1\\\"\"", "\"*neu*\""),
            direct("owner", null, "\"$other\""),
            direct("priority", "3", "1"),
        )

        val cleared = update(changed, WorkItemChange(Change.Keep, Change.Set(null), Change.Set(null), Change.Set(null)))

        assertThat(cleared).isEqualTo(
            changed.copy(description = null, descriptionHtml = null, ownerId = null, priority = null, revision = 3),
        )
        assertThat(history(item).drop(5)).containsExactly(
            direct("description", "\"*neu*\"", null),
            direct("owner", "\"$other\"", null),
            direct("priority", "1", null),
        )
    }

    @Test
    fun `unchanged values leave no entry and keep the revision`() {
        val item = create(title = "Titel", description = "Text", ownerId = memberId, priority = 3)

        assertThat(update(item, WorkItemChange())).isEqualTo(item)
        val same = WorkItemChange(Change.Set(" Titel "), Change.Set("Text"), Change.Set(memberId), Change.Set(3))
        assertThat(update(item, same)).isEqualTo(item)
        assertThat(history(item)).hasSize(1)

        // Ein geändertes Feld neben unveränderten: nur dieses erscheint.
        assertThat(update(item, same.copy(priority = Change.Set(4)))).isEqualTo(item.copy(priority = 4, revision = 2))
        assertThat(history(item).drop(1)).containsExactly(direct("priority", "3", "4"))
    }

    @Test
    fun `a wrong revision is refused, even without a change`() {
        val item = create()

        listOf(0L, 2L).forEach { revision ->
            assertThat(failure { update(item, WorkItemChange(title = Change.Set("Neu")), revision = revision) })
                .isEqualTo("workItem.revisionConflict" to 412)
            assertThat(failure { update(item, WorkItemChange(), revision = revision) }).isEqualTo("workItem.revisionConflict" to 412)
        }
        assertThat(items.find(member, project.id, item.number)).isEqualTo(item)
    }

    @Test
    fun `update needs edit up to the level of the ticket`() {
        val change = WorkItemChange(title = Change.Set("Neu"))
        val public = create()
        val internal = items.find(member, project.id, rawItem(1))
        val secret = items.find(mixed, project.id, rawItem(2))

        assertThat(failure { update(public, change, reader) }).isEqualTo("auth.forbidden" to 403)
        // Ohne Recht verrät die Antwort nicht, ob die Revision passt.
        assertThat(failure { update(public, change, reader, revision = 9) }).isEqualTo("auth.forbidden" to 403)
        assertThat(failure { update(internal, change, mixed) }).isEqualTo("auth.forbidden" to 403)
        assertThat(update(public, change, mixed).title).isEqualTo("Neu")
        assertThat(failure { update(secret, change) }).isEqualTo("workItem.notFound" to 404)
        assertThat(failure { update(public.copy(number = 999), change) }).isEqualTo("workItem.notFound" to 404)
        assertThat(failure { update(public, change, blind) }).isEqualTo("project.notFound" to 404)
    }

    @Test
    fun `the owner must see the ticket`() {
        val outsider = data.user("outsider")
        val low = userWith("low", jdbc.sql("SELECT id FROM role WHERE key = 'writer'").query(UUID::class.java).single())
        val public = create(ownerId = low)
        val internal = items.find(member, project.id, rawItem(1))

        assertThat(public.ownerId).isEqualTo(low)
        listOf(outsider, blind.principalId!!, UUID.randomUUID()).forEach { owner ->
            assertThat(failure { create(ownerId = owner) }).isEqualTo("workItem.ownerCannotSee" to 409)
            assertThat(failure { update(public, WorkItemChange(ownerId = Change.Set(owner))) })
                .isEqualTo("workItem.ownerCannotSee" to 409)
        }
        assertThat(failure { update(internal, WorkItemChange(ownerId = Change.Set(low))) }).isEqualTo("workItem.ownerCannotSee" to 409)
        defaultLevel(1)
        assertThat(failure { create(ownerId = low) }).isEqualTo("workItem.ownerCannotSee" to 409)
    }

    /** Der Aufrufer dürfte alles hier sehen; gefragt ist aber das Konto, das verantwortlich werden soll. */
    @Test
    fun `an agent cannot make somebody the owner who does not see the ticket`() {
        val low = userWith("low", jdbc.sql("SELECT id FROM role WHERE key = 'writer'").query(UUID::class.java).single())
        val agent = agent()
        assertThat(create(ownerId = low, actor = agent).ownerId).isEqualTo(low)
        defaultLevel(1)

        assertThat(failure { create(ownerId = low, actor = agent) }).isEqualTo("workItem.ownerCannotSee" to 409)
        assertThat(create(ownerId = reader.principalId, actor = agent).ownerId).isEqualTo(reader.principalId)
    }

    @Test
    fun `without history there is no change`() {
        val item = create()
        jdbc.sql("ALTER TABLE activity ADD CONSTRAINT test_refuse CHECK (field = 'title') NOT VALID").update()
        try {
            assertThatThrownBy { update(item, WorkItemChange(title = Change.Set("Neu"), priority = Change.Set(1))) }
                .isInstanceOf(DataIntegrityViolationException::class.java)
            assertThatThrownBy { create() }.isInstanceOf(DataIntegrityViolationException::class.java)
        } finally {
            jdbc.sql("ALTER TABLE activity DROP CONSTRAINT test_refuse").update()
        }
        assertThat(items.roots(member, project.id, null, 10)).containsExactly(item.summary())
        assertThat(history(item)).hasSize(1)
        assertThat(create().number).isEqualTo(item.number + 1)
    }

    @Test
    fun `history is only written inside a transaction`() {
        val item = create()

        assertThatThrownBy { activityLog.record(member, item.id, ActivityField.TITLE, "a", "b") }
            .isInstanceOf(IllegalTransactionStateException::class.java)
        assertThat(history(item)).hasSize(1)
    }

    @Test
    fun `parallel creation numbers without gaps, also for the first ticket`() {
        val created = parallel(8) { create() }.map { it.getOrThrow() }

        assertThat(created.map { it.number }).containsExactlyInAnyOrderElementsOf(1L..8L)
        assertThat(created).allMatch { it.path == "${it.number}" }
    }

    @Test
    fun `of two updates with the same revision one wins`() {
        val item = create()

        val results = parallel(2) { i -> update(item, WorkItemChange(title = Change.Set("Titel $i"))) }

        assertThat(results.count { it.isSuccess }).isEqualTo(1)
        val lost = results.single { it.isFailure }.exceptionOrNull()
        assertThat(lost).isInstanceOfSatisfying(WorkItemException::class.java) { assertThat(it.status).isEqualTo(412) }
        assertThat(items.find(member, project.id, item.number).revision).isEqualTo(2)
        assertThat(history(item)).hasSize(2)
    }

    @Test
    fun `create waits for a change of its type and follows the new rules`() {
        val root = create(epic)
        val type = types.global().single { it.id == story }
        val change = TypeChange(type.name, type.icon, type.capabilities, emptySet(), type.mayBeRoot)

        val result = whileOpen(transactions, jdbc, { types.update(null, story, change) }) { failure { create(parentNumber = root.number) } }

        assertThat(result).isEqualTo("workItem.typeNotAllowedHere" to 409)
    }

    @Test
    fun `create waits for a change of the default level`() {
        val item = whileOpen(transactions, jdbc, { defaultLevel(1) }) { create() }

        assertThat(item.securityLevelId).isEqualTo(level(1))
    }

    @Test
    fun `the owner is checked against the level after waiting for the ticket`() {
        val low = userWith("low", jdbc.sql("SELECT id FROM role WHERE key = 'writer'").query(UUID::class.java).single())
        val item = create()

        val result =
            whileOpen(transactions, jdbc, {
                jdbc
                    .sql("UPDATE work_item SET security_level_id = :level WHERE id = :id")
                    .param("level", level(1))
                    .param("id", item.id)
                    .update()
            }) { failure { update(item, WorkItemChange(ownerId = Change.Set(low))) } }

        assertThat(result).isEqualTo("workItem.ownerCannotSee" to 409)
        assertThat(items.find(member, project.id, item.number).ownerId).isNull()
    }

    @Test
    fun `without the right nobody waits for a lock`() {
        val public = create()
        val secret = items.find(mixed, project.id, rawItem(2))
        val change = WorkItemChange(title = Change.Set("Neu"))

        val answers =
            answersWhileLocked {
                listOf(
                    failure { update(secret, change) },
                    failure { update(public, change, reader) },
                    failure { update(public, change, blind) },
                    failure { create(actor = reader) },
                )
            }

        assertThat(answers).containsExactly(
            "workItem.notFound" to 404,
            "auth.forbidden" to 403,
            "project.notFound" to 404,
            "auth.forbidden" to 403,
        )
    }

    @Test
    fun `history follows the order of the changes, not of the transactions`() {
        val item = create()

        TransactionTemplate(transactions).executeWithoutResult {
            // Legt den Beginn dieser Transaktion vor die Änderung in der anderen.
            jdbc.sql("SELECT now()").query(String::class.java).single()
            Executors.newSingleThreadExecutor().use { pool ->
                pool.submit(Callable { update(item, WorkItemChange(title = Change.Set("Erst"))) }).get(20, TimeUnit.SECONDS)
            }
            update(item, WorkItemChange(title = Change.Set("Dann")), revision = 2)
        }

        listOf("created_at", "id").forEach { order ->
            val titles =
                jdbc
                    .sql("SELECT new_value #>> '{}' FROM activity WHERE field = 'title' ORDER BY $order")
                    .query(String::class.java)
                    .list()
            assertThat(titles).`as`(order).containsExactly("Erst", "Dann")
        }
    }

    /** Führt [block] aus, während eine andere Transaktion alle Tickets und Zähler sperrt; wartet er, scheitert der Test. */
    private fun <T> answersWhileLocked(block: () -> T): T =
        Executors.newSingleThreadExecutor().use { pool ->
            TransactionTemplate(transactions).execute {
                jdbc.sql("SELECT id FROM work_item FOR UPDATE").query(UUID::class.java).list()
                jdbc.sql("SELECT project_id FROM work_item_number_seq FOR UPDATE").query(UUID::class.java).list()
                pool.submit(Callable { block() }).get(10, TimeUnit.SECONDS)
            }!!
        }

    private fun <T> parallel(
        threads: Int,
        block: (Int) -> T,
    ): List<Result<T>> {
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val barrier = CyclicBarrier(threads)
            return (0 until threads)
                .map { i ->
                    pool.submit(
                        Callable {
                            barrier.await(10, TimeUnit.SECONDS)
                            runCatching { block(i) }
                        },
                    )
                }.map { it.get(30, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }
}
