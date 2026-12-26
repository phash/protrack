package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.UuidV7
import org.protrack.project.PermissionAction.ADMINISTER
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.RefusalCause
import org.protrack.testsupport.tokenRefusal
import org.protrack.testsupport.whileOpen
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CommentsIT : WorkItemTreeTestBase() {
    @Autowired lateinit var comments: Comments

    @Autowired lateinit var transactions: PlatformTransactionManager

    private fun list(
        item: WorkItem,
        actor: Actor = lead,
        after: UUID? = null,
        limit: Int = 100,
    ) = comments.list(actor, project.id, item.number, after, limit)

    private fun add(
        item: WorkItem,
        body: String = "Text",
        actor: Actor = member,
    ) = comments.add(actor, project.id, item.number, body)

    private fun edit(
        item: WorkItem,
        comment: Comment,
        body: String,
        actor: Actor = member,
        revision: Long = comment.revision,
    ) = comments.edit(actor, project.id, item.number, comment.id, revision, body)

    private fun delete(
        item: WorkItem,
        comment: Comment,
        actor: Actor = member,
        revision: Long = comment.revision,
    ) = comments.delete(actor, project.id, item.number, comment.id, revision)

    private fun activity(
        item: WorkItem,
        actor: Actor = lead,
        before: UUID? = null,
        limit: Int = 100,
    ) = items.activity(actor, project.id, item.number, before, limit)

    private fun revoke(
        role: String,
        action: String,
    ) = jdbc
        .sql("DELETE FROM permission_scheme_grant WHERE action = :action AND role_id = (SELECT id FROM role WHERE key = :role)")
        .param("action", action)
        .param("role", role)
        .update()

    @Test
    fun `a comment is stored as Markdown and sanitized HTML`() {
        val ticket = item(epic)

        val first = add(ticket, "**fett** <script>x</script>")
        val second = add(ticket, "zwei", editor)

        assertThat(first).isEqualTo(
            Comment(
                id = first.id,
                workItemId = ticket.id,
                body = "**fett** <script>x</script>",
                bodyHtml = first.bodyHtml,
                actorKind = ActorKind.HUMAN,
                principalId = member.id,
                tokenId = null,
                createdAt = first.createdAt,
                editedAt = null,
                deletedAt = null,
                revision = 1,
            ),
        )
        assertThat(first.bodyHtml).contains("<strong>fett</strong>").doesNotContain("<script")
        assertThat(list(ticket, guest)).containsExactly(first, second)
        assertThat(reload(ticket)).isEqualTo(ticket)
        val entry = activity(ticket).last()
        assertThat(entry).isEqualTo(
            ActivityEntry(
                id = entry.id,
                createdAt = entry.createdAt,
                actorKind = ActorKind.HUMAN,
                principalId = member.id,
                tokenId = null,
                field = "comment_added",
                oldValue = null,
                newValue = null,
                causeKind = "direct",
                causeWorkItemId = null,
                commentId = first.id,
                truncated = false,
            ),
        )
    }

    @Test
    fun `an edit keeps old and new text in the history`() {
        val ticket = item(epic)
        val comment = add(ticket, "alt")

        val edited = edit(ticket, comment, "*neu*")

        assertThat(edited).isEqualTo(
            comment.copy(body = "*neu*", bodyHtml = "<p><em>neu</em></p>\n", editedAt = edited.editedAt, revision = 2),
        )
        assertThat(edited.editedAt).isAfter(comment.createdAt)
        assertThat(list(ticket)).containsExactly(edited)
        val entry = activity(ticket).first()
        assertThat(listOf(entry.field, entry.oldValue, entry.newValue, entry.commentId))
            .containsExactly("comment_edited", "alt", "*neu*", comment.id)
    }

    @Test
    fun `the same text changes nothing`() {
        val ticket = item(epic)
        val comment = add(ticket)

        assertThat(edit(ticket, comment, "Text")).isEqualTo(comment)
        assertThat(historySize()).isEqualTo(1)
        assertThat(failure { edit(ticket, comment, "Text", revision = 2) }).isEqualTo("comment.revisionConflict" to 412)
    }

    @Test
    fun `reading needs view, writing needs edit`() {
        val open = item(epic)
        val hidden = item(epic, rank = 2)

        assertThat(list(open, guest)).isEmpty()
        assertThat(failure { add(open, actor = guest) }).isEqualTo("auth.forbidden" to 403)
        listOf(hidden, hidden.copy(number = 999)).forEach { ticket ->
            assertThat(failure { list(ticket, deputy) }).isEqualTo("workItem.notFound" to 404)
            assertThat(failure { add(ticket, actor = deputy) }).isEqualTo("workItem.notFound" to 404)
            assertThat(failure { activity(ticket, deputy) }).isEqualTo("workItem.notFound" to 404)
        }
        assertThat(failure { add(open, actor = Actor.SYSTEM) }).isEqualTo("project.notFound" to 404)
        assertThat(failure { list(open, Actor.SYSTEM) }).isEqualTo("project.notFound" to 404)
        assertThat(historySize()).isZero()
    }

    @Test
    fun `only the author edits`() {
        val ticket = item(epic)
        val comment = add(ticket)

        listOf(editor, lead, guest).forEach {
            assertThat(failure { edit(ticket, comment, "fremd", it) }).isEqualTo("auth.forbidden" to 403)
            // Ohne Recht verrät die Antwort nicht, ob die Revision passt.
            assertThat(failure { edit(ticket, comment, "fremd", it, revision = 9) }).isEqualTo("auth.forbidden" to 403)
        }
        assertThat(list(ticket)).containsExactly(comment)

        revoke("member", "edit")
        assertThat(failure { edit(ticket, comment, "neu") }).isEqualTo("auth.forbidden" to 403)
        assertThat(failure { delete(ticket, comment) }).isEqualTo("auth.forbidden" to 403)
    }

    @Test
    fun `the author or an administrator of the project deletes`() {
        val ticket = item(epic)
        val a = add(ticket, "a")
        val b = add(ticket, "b")
        val own = add(ticket, "c", deputy)

        listOf(editor, guest).forEach {
            assertThat(failure { delete(ticket, a, it) }).isEqualTo("auth.forbidden" to 403)
        }
        assertThat(failure { delete(ticket, a, revision = 2) }).isEqualTo("comment.revisionConflict" to 412)
        assertThat(list(ticket)).containsExactly(a, b, own)

        delete(ticket, a)
        delete(ticket, b, deputy)
        // „verwalten“ genügt, auch am eigenen Kommentar.
        revoke("deputy", "edit")
        delete(ticket, own, deputy)

        assertThat(list(ticket).map { it.id }).containsExactly(a.id, b.id, own.id)
        assertThat(list(ticket)).allMatch { it.deletedAt != null && it.body == null }
        val deletedBy =
            jdbc
                .sql("SELECT deleted_by_principal_id FROM work_item_comment ORDER BY created_at")
                .query(UUID::class.java)
                .list()
        assertThat(deletedBy).containsExactly(member.id, deputy.id, deputy.id)
    }

    @Test
    fun `an agent is the author together with its person, but only its own token may change the comment`() {
        val ticket = item(epic)
        val agent = member.agent()
        val token = agent.tokenId

        val comment = add(ticket, "vom Agenten", agent)
        assertThat(Triple(comment.actorKind, comment.principalId, comment.tokenId)).isEqualTo(Triple(ActorKind.AGENT, member.id, token))
        val edited = edit(ticket, comment, "vom Menschen", member)
        val again = edit(ticket, edited, "wieder der Agent", agent)
        val human = add(ticket, "vom Menschen")

        // Ein anderer Token desselben Menschen und der Agent am Kommentar seines Menschen: Es liegt am Token.
        for ((by, target) in listOf(member.agent() to again, agent to human)) {
            for (revision in listOf(target.revision, 77)) {
                assertThat(tokenRefusal { edit(ticket, target, "x", by, revision) }).isEqualTo(RefusalCause.TOKEN to EDIT)
                assertThat(tokenRefusal { delete(ticket, target, by, revision) }).isEqualTo(RefusalCause.TOKEN to EDIT)
            }
        }
        // Fremde Kommentare bearbeitet auch der Mensch nicht; „verwalten“ hilft einem Agenten nie.
        assertThat(tokenRefusal { edit(ticket, again, "x", lead.agent()) }).isEqualTo(RefusalCause.USER to EDIT)
        assertThat(tokenRefusal { delete(ticket, again, lead.agent()) }).isEqualTo(RefusalCause.TOKEN to ADMINISTER)

        // Der Kommentar behält seinen Urheber, die Historie nennt den Handelnden jeder Änderung.
        assertThat(again.actorKind to again.tokenId).isEqualTo(ActorKind.AGENT to token)
        assertThat(activity(ticket).filter { it.commentId == comment.id }.map { it.actorKind })
            .containsExactly(ActorKind.AGENT, ActorKind.HUMAN, ActorKind.AGENT)
        assertThat(activity(ticket).last().tokenId).isEqualTo(token)
        delete(ticket, again, agent)
        assertThat(list(ticket).first().deletedAt).isNotNull()
    }

    @Test
    fun `a deleted comment shows no text anywhere`() {
        val ticket = item(epic)
        val comment = edit(ticket, add(ticket, "geheim eins"), "geheim zwei")
        val kept = edit(ticket, add(ticket, "bleibt eins"), "bleibt zwei")

        delete(ticket, comment)

        val deleted = list(ticket).first()
        assertThat(deleted).isEqualTo(comment.copy(body = null, bodyHtml = null, deletedAt = deleted.deletedAt, revision = 3))
        assertThat(deleted.deletedAt).isNotNull()
        assertThat(list(ticket).last()).isEqualTo(kept)
        assertThat("${activity(ticket)}").doesNotContain("geheim").contains("bleibt eins", "bleibt zwei")
        assertThat(activity(ticket).filter { it.commentId == comment.id }.map { it.field })
            .containsExactly("comment_deleted", "comment_edited", "comment_added")
        // Die Zeilen der Historie selbst bleiben unverändert.
        assertThat(history(ticket).first { it.field == "comment_edited" }.old).isEqualTo("geheim eins")

        listOf(member, lead).forEach {
            assertThat(failure { edit(ticket, deleted, "wieder da", it) }).isEqualTo("comment.notFound" to 404)
            assertThat(failure { delete(ticket, deleted, it) }).isEqualTo("comment.notFound" to 404)
        }
        assertThat(historySize()).isEqualTo(5)
    }

    @Test
    fun `a comment is only reached through its own ticket`() {
        val ticket = item(epic)
        val other = item(epic)
        val comment = add(ticket)

        assertThat(failure { edit(other, comment, "neu") }).isEqualTo("comment.notFound" to 404)
        assertThat(failure { delete(other, comment) }).isEqualTo("comment.notFound" to 404)
        assertThat(failure { delete(other, comment, lead) }).isEqualTo("comment.notFound" to 404)
        assertThat(failure { edit(ticket, comment.copy(id = UUID.randomUUID()), "neu") }).isEqualTo("comment.notFound" to 404)
        assertThat(list(other)).isEmpty()
        assertThat(list(ticket)).containsExactly(comment)
    }

    @Test
    fun `invalid text is refused on add and edit`() {
        val ticket = item(epic)
        val comment = add(ticket)

        listOf(
            "" to "comment.empty",
            " \n\t\u0085" to "comment.empty",
            "a\u0000b" to "request.invalid",
            "x".repeat(50_001) to "comment.tooLong",
        ).forEach { (body, key) ->
            assertThat(failure { add(ticket, body) }).isEqualTo(key to 400)
            assertThat(failure { edit(ticket, comment, body) }).isEqualTo(key to 400)
        }
        assertThat(list(ticket)).containsExactly(comment)

        // Ein Zeichen außerhalb der BMP zählt wie in PostgreSQL einfach.
        val longest = "\uD83D\uDE00".repeat(50_000)
        assertThat(add(ticket, longest).body).isEqualTo(longest)
    }

    @Test
    fun `without history there is no comment`() {
        val ticket = item(epic)
        val comment = add(ticket)
        jdbc.sql("ALTER TABLE activity ADD CONSTRAINT test_refuse CHECK (comment_id IS NULL) NOT VALID").update()
        try {
            assertThatThrownBy { add(ticket) }.isInstanceOf(DataIntegrityViolationException::class.java)
            assertThatThrownBy { edit(ticket, comment, "neu") }.isInstanceOf(DataIntegrityViolationException::class.java)
            assertThatThrownBy { delete(ticket, comment) }.isInstanceOf(DataIntegrityViolationException::class.java)
        } finally {
            jdbc.sql("ALTER TABLE activity DROP CONSTRAINT test_refuse").update()
        }
        assertThat(list(ticket)).containsExactly(comment)
    }

    @Test
    fun `a comment waits for a level change and follows the new sight`() {
        val ticket = item(epic)
        val comment = add(ticket)

        val added = whileOpen(transactions, jdbc, { setLevel(ticket, 2) }) { failure { add(ticket) } }
        assertThat(added).isEqualTo("workItem.notFound" to 404)

        setLevel(ticket, 0, revision = 2)
        val edited = whileOpen(transactions, jdbc, { setLevel(ticket, 2, revision = 3) }) { failure { edit(ticket, comment, "neu") } }
        assertThat(edited).isEqualTo("workItem.notFound" to 404)
        assertThat(list(ticket)).containsExactly(comment)
    }

    @Test
    fun `an edit waits for a deletion and finds nothing`() {
        val ticket = item(epic)
        val comment = add(ticket)

        val edited = whileOpen(transactions, jdbc, { delete(ticket, comment, lead) }) { failure { edit(ticket, comment, "neu") } }

        assertThat(edited).isEqualTo("comment.notFound" to 404)
        assertThat(list(ticket).single().body).isNull()
    }

    @Test
    fun `without the right nobody waits for a lock`() {
        val ticket = item(epic)
        val hidden = item(epic, rank = 2)
        val comment = add(ticket)

        val answers =
            Executors.newSingleThreadExecutor().use { pool ->
                TransactionTemplate(transactions).execute {
                    jdbc.sql("SELECT id FROM work_item FOR UPDATE").query(UUID::class.java).list()
                    jdbc.sql("SELECT id FROM work_item_comment FOR UPDATE").query(UUID::class.java).list()
                    jdbc.sql("SELECT project_id FROM work_item_number_seq FOR UPDATE").query(UUID::class.java).list()
                    pool
                        .submit(
                            Callable {
                                listOf(
                                    failure { add(hidden, actor = deputy) },
                                    failure { add(ticket, actor = guest) },
                                    failure { edit(ticket, comment, "neu", lead) },
                                    failure { delete(ticket, comment, editor) },
                                    failure { move(hidden, null, deputy) },
                                    failure { move(ticket, hidden, deputy) },
                                    failure { setLevel(hidden, 0, deputy) },
                                    failure { setLevel(ticket, 1, editor) },
                                )
                            },
                        ).get(10, TimeUnit.SECONDS)
                }!!
            }

        val notFound = "workItem.notFound" to 404
        val forbidden = "auth.forbidden" to 403
        assertThat(answers).containsExactly(notFound, forbidden, forbidden, forbidden, notFound, notFound, notFound, forbidden)
    }

    @Test
    fun `activity is paged from the newest entry`() {
        val ticket = item(epic)
        val other = item(epic)
        repeat(5) { items.update(lead, project.id, ticket.number, it + 1L, WorkItemChange(priority = Change.Set(it + 1))) }
        add(other)

        val all = activity(ticket, guest)
        assertThat(all.map { it.newValue }).containsExactly(5, 4, 3, 2, 1)
        assertThat(all.map { it.oldValue }).containsExactly(4, 3, 2, 1, null)
        val first = activity(ticket, limit = 2)
        assertThat(first).isEqualTo(all.take(2))
        assertThat(activity(ticket, before = first.last().id, limit = 2)).isEqualTo(all.subList(2, 4))
        assertThat(activity(ticket, before = all.last().id)).isEmpty()
        listOf(0, 101).forEach { assertThat(failure { activity(ticket, limit = it) }).isEqualTo("request.invalid" to 400) }
    }

    @Test
    fun `comments are paged by time, then by id, across deleted ones`() {
        val ticket = item(epic)
        val other = item(epic)
        val ids = List(9) { add(ticket, "K$it").id }
        val foreign = add(other).id
        // Je drei tragen denselben Zeitpunkt; die Zeit läuft gegen die IDs.
        // Der fremde liegt vor allen: Zählte seine Stelle, käme nach ihm die ganze Liste.
        (ids + foreign).forEachIndexed { i, id ->
            jdbc
                .sql("UPDATE work_item_comment SET created_at = timestamptz '2026-01-01Z' + make_interval(secs => :s) WHERE id = :id")
                .param("s", 3 - i / 3)
                .param("id", id)
                .update()
        }
        val expected = ids.chunked(3).reversed().flatMap { it.sorted() }
        for (gone in listOf(expected[0], expected[4])) comments.delete(lead, project.id, ticket.number, gone, 1)

        assertThat(list(ticket).map { it.id }).isEqualTo(expected)
        for (limit in 1..10) {
            fun page(after: UUID?) = list(ticket, after = after, limit = limit)
            val pages = generateSequence(page(null)) { p -> page(p.last().id).ifEmpty { null } }.take(20).toList()
            assertThat(pages.dropLast(1)).`as`("Seiten zu $limit").allMatch { it.size == limit }
            assertThat(pages.flatten().map { it.id }).`as`("Seiten zu $limit").isEqualTo(expected)
        }
        for (unknown in listOf(foreign, UUID.randomUUID())) assertThat(list(ticket, after = unknown)).isEmpty()
        listOf(0, 101).forEach { assertThat(failure { list(ticket, limit = it) }).isEqualTo("request.invalid" to 400) }
    }

    /** Zeichen sind Codepunkte: Jedes Bild hier sind zwei in UTF-16 und darf nicht halbiert werden. */
    @Test
    fun `history cuts long texts and says so, the stored text stays whole`() {
        val pair = "\uD83D\uDE00"
        val texts = listOf("x".repeat(1_000), "x".repeat(1_001), "x" + pair.repeat(1_000), pair.repeat(1_000), pair.repeat(50_000))
        val ticket = item(epic)
        texts.forEachIndexed { i, text ->
            items.update(lead, project.id, ticket.number, i + 1L, WorkItemChange(description = Change.Set(text)))
        }

        val entries = activity(ticket, guest).reversed()
        assertThat(entries.map { it.newValue }).isEqualTo(
            listOf("x".repeat(1_000), "x".repeat(1_000), "x" + pair.repeat(999), pair.repeat(1_000), pair.repeat(1_000)),
        )
        assertThat(entries.map { it.oldValue }).isEqualTo(listOf(null) + entries.dropLast(1).map { it.newValue })
        // Der vierte Eintrag kürzt nur den alten Wert.
        assertThat(entries.map { it.truncated }).containsExactly(false, true, true, true, true)
        val stored =
            jdbc
                .sql("SELECT new_value #>> '{}' FROM activity WHERE work_item_id = :id ORDER BY created_at, id")
                .param("id", ticket.id)
                .query(String::class.java)
                .list()
        assertThat(stored).isEqualTo(texts)
        assertThat(reload(ticket).description).isEqualTo(texts.last())
    }

    /** Sonst verriete das Kennzeichen, dass der gelöschte Text lang war. */
    @Test
    fun `a deleted comment does not even show that its text was long`() {
        val ticket = item(epic)
        val comment = add(ticket, "x".repeat(2_000))
        val edited = edit(ticket, comment, "y".repeat(2_000))
        assertThat(activity(ticket).first().let { Triple(it.oldValue, it.newValue, it.truncated) })
            .isEqualTo(Triple("x".repeat(1_000), "y".repeat(1_000), true))

        comments.delete(member, project.id, ticket.number, edited.id, edited.revision)

        assertThat(activity(ticket)).hasSize(3).allMatch { it.oldValue == null && it.newValue == null && !it.truncated }
    }

    /** Der Leser hat das Ticket schon gesehen und wartet vor dem Lesen des Inhalts, während es vertraulich wird. */
    @Test
    fun `text added after the ticket became invisible is not read`() {
        listOf<Pair<String, (WorkItem) -> List<Any>>>(
            "work_item_comment" to { list(it, member) },
            "activity" to { activity(it, member) },
        ).forEach { (table, read) ->
            val ticket = item(epic)
            val comment = add(ticket, "offen", lead)

            val seen =
                whileOpen(transactions, jdbc, {
                    jdbc.sql("LOCK TABLE $table IN ACCESS EXCLUSIVE MODE").update()
                    setLevel(ticket, 2)
                    edit(ticket, comment, "vertraulich", lead)
                }) { read(ticket) }

            assertThat(seen).`as`(table).isEmpty()
        }
    }

    @Test
    fun `activity orders and pages by time, then by id`() {
        val ticket = item(epic)
        val other = item(epic)
        // Die IDs laufen gegen die Zeit; je drei Einträge tragen denselben Zeitpunkt.
        val ids = List(9) { UUID.fromString("00000000-0000-7000-8000-00000000000${9 - it}") }
        ids.forEachIndexed { i, id -> entry(ticket, id, i / 3) }
        val foreign = UuidV7.generate().also { entry(other, it, 1) }

        val all = activity(ticket).map { it.id }

        assertThat(all).containsExactlyElementsOf(ids.chunked(3).reversed().flatten())
        (1..9).forEach { limit ->
            val pages =
                generateSequence(activity(ticket, limit = limit)) { page ->
                    page.lastOrNull()?.let { activity(ticket, before = it.id, limit = limit) }
                }.takeWhile { it.isNotEmpty() }.toList()
            assertThat(pages.flatten().map { it.id }).`as`("Seiten zu $limit").isEqualTo(all)
        }
        listOf(foreign, UUID.randomUUID()).forEach { assertThat(activity(ticket, before = it)).isEmpty() }
    }

    private fun entry(
        ticket: WorkItem,
        id: UUID,
        second: Int,
    ) = jdbc
        .sql(
            """
            INSERT INTO activity (id, work_item_id, created_at, actor_kind, field, cause_kind)
            VALUES (:id, :ticket, timestamptz '2026-01-01 00:00:00.123456Z' + make_interval(secs => :second), 'system', 'title', 'direct')
            """.trimIndent(),
        ).param("id", id)
        .param("ticket", ticket.id)
        .param("second", second)
        .update()

    @Test
    fun `activity never names an invisible ticket`() {
        val hidden = item(phase, rank = 2)
        val open = item(phase)
        val moved = item(epic, hidden)
        val child = item(story, moved)
        move(moved, open)
        // Das umgehängte Ticket wird später selbst unsichtbar, sein früheres Kind bleibt sichtbar.
        move(child, open, revision = 2)
        move(moved, hidden, revision = 2)

        val seenByLead = activity(child).filter { it.causeKind == "move" }
        assertThat(seenByLead).hasSize(2).allMatch { it.causeWorkItemId == moved.id }
        assertThat(activity(child).single { it.field == "parent" }.let { it.oldValue to it.newValue })
            .isEqualTo("${moved.id}" to "${open.id}")

        val seenByGuest = activity(child, guest)
        assertThat(seenByGuest.map { it.id }).isEqualTo(activity(child).map { it.id })
        assertThat(seenByGuest).allMatch { it.causeWorkItemId == null }
        assertThat(seenByGuest.single { it.field == "parent" }.let { it.oldValue to it.newValue }).isEqualTo(null to "${open.id}")
        assertThat("$seenByGuest").doesNotContain("${moved.id}", "${hidden.id}")
    }
}
