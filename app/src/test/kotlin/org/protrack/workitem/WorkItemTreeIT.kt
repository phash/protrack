package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.project.PermissionAction.ADMINISTER
import org.protrack.project.RefusalCause
import org.protrack.query.KeysetPage
import org.protrack.query.WorkItemFilter
import org.protrack.query.WorkItemQueries
import org.protrack.query.WorkItemSort
import org.protrack.testsupport.tokenRefusal
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataIntegrityViolationException
import java.util.UUID

class WorkItemTreeIT : WorkItemTreeTestBase() {
    @Autowired lateinit var queries: WorkItemQueries

    /** Nach jedem Test, auch nach abgelehnten Aufrufen. */
    @AfterEach
    fun treeIsValid() = assertTreeValid()

    /** Nummern, die die Rechteprüfung in SQL dem Benutzer zeigt. */
    private fun visibleNumbers(actor: Actor): List<Long> {
        val (open, version) = status
        jdbc
            .sql("SELECT w.id FROM work_item w WHERE NOT EXISTS (SELECT 1 FROM work_item_workflow f WHERE f.work_item_id = w.id)")
            .query(UUID::class.java)
            .list()
            .forEach { data.workflowRow(it!!, open, version) }
        return queries.list(actor, WorkItemFilter(), WorkItemSort.NUMBER_ASC, KeysetPage(200)).rows.map { it.title.drop(1).toLong() }
    }

    private val status by lazy { data.workflowStatus() }

    private fun snapshot() =
        jdbc
            .sql("SELECT id, number FROM work_item ORDER BY number")
            .query { rs, _ -> items.find(lead, project.id, rs.getLong("number")) }
            .list()

    /** [block] scheitert mit [error] und lässt Tickets und Historie, wie sie sind. */
    private fun assertRefused(
        error: Pair<String, Int>,
        block: () -> Unit,
    ) {
        val before = snapshot() to historySize()
        assertThat(failure(block)).isEqualTo(error)
        assertThat(snapshot() to historySize()).isEqualTo(before)
    }

    // --- Stufe setzen

    @Test
    fun `a level reaches the whole nested tree, stricter and more open`() {
        val root = item(phase)
        val inner = item(phase, root)
        val nested = item(epic, inner)
        val leaf = item(story, nested)
        val deepest = item(subtask, leaf)
        val side = item(story, root)
        val other = item(epic)
        val tree = listOf(root, inner, nested, leaf, deepest, side)
        assertThat(visibleNumbers(guest)).containsExactlyInAnyOrderElementsOf((tree + other).map { it.number })

        val strict = setLevel(root, 2)

        assertThat(strict).isEqualTo(root.copy(securityLevelId = level(2), revision = 2))
        tree.forEach { assertThat(reload(it)).isEqualTo(it.copy(securityLevelId = level(2), revision = 2)) }
        assertThat(reload(other)).isEqualTo(other)
        assertTreeValid()
        assertThat(visibleNumbers(guest)).containsExactly(other.number)
        assertThat(visibleNumbers(member)).containsExactly(other.number)
        assertThat(visibleNumbers(editor)).hasSize(7)

        setLevel(strict, 1)

        tree.forEach { assertThat(reload(it)).isEqualTo(it.copy(securityLevelId = level(1), revision = 3)) }
        assertThat(visibleNumbers(guest)).containsExactly(other.number)
        assertThat(visibleNumbers(member)).hasSize(7)
        val steps = listOf(level(0) to level(2), level(2) to level(1))
        assertThat(history(root)).containsExactlyElementsOf(
            steps.map { (old, new) -> Entry("security_level", "$old", "$new", "direct", null) },
        )
        (tree - root).forEach {
            assertThat(history(it)).containsExactlyElementsOf(
                steps.map { (old, new) -> Entry("security_level", "$old", "$new", "container_level", root.id) },
            )
        }
        assertThat(history(other)).isEmpty()
    }

    @Test
    fun `equal numbers in another project stay untouched`() {
        val other = data.projectWithLevels("QQ", listOf("public", "internal", "secret"))
        val foreign = data.workItem(other.id, epic, other.securityLevelIds[0])
        data.workItem(other.id, story, other.securityLevelIds[0], foreign)
        val root = item(epic)
        item(story, root)

        setLevel(root, 1)

        val untouched =
            jdbc
                .sql("SELECT count(*) FROM work_item WHERE project_id = :id AND revision = 1 AND security_level_id = :level")
                .param("id", other.id)
                .param("level", other.securityLevelIds[0])
                .query(Int::class.java)
                .single()
        assertThat(untouched).isEqualTo(2)
    }

    @Test
    fun `owners who lose sight are cleared with history`() {
        val root = item(phase, owner = guest)
        val a = item(epic, root, owner = member)
        val b = item(story, root, owner = guest)
        val c = item(story, root, owner = editor)
        val d = item(story, root)

        val strict = setLevel(root, 1)

        assertThat(strict).isEqualTo(root.copy(securityLevelId = level(1), ownerId = null, revision = 2))
        assertThat(listOf(a, b, c, d).map { reload(it).ownerId }).containsExactly(member.id, null, editor.id, null)
        assertThat(listOf(a, b, c, d).map { reload(it).revision }).containsOnly(2)
        val levelEntry = Entry("security_level", "${level(0)}", "${level(1)}", "container_level", root.id)
        assertThat(history(root)).containsExactly(
            Entry("security_level", "${level(0)}", "${level(1)}", "direct", null),
            Entry("owner", "${guest.id}", null, "direct", null),
        )
        assertThat(history(a)).containsExactly(levelEntry)
        assertThat(history(b)).containsExactly(levelEntry, Entry("owner", "${guest.id}", null, "container_level", root.id))

        setLevel(strict, 2)

        assertThat(listOf(a, b, c, d).map { reload(it).ownerId }).containsExactly(null, null, editor.id, null)
        assertThat(history(d)).hasSize(2)
    }

    @Test
    fun `only top containers take a level`() {
        val root = item(phase)
        val inner = item(epic, root)
        val single = item(story)

        assertRefused("workItem.levelNotRootContainer" to 409) { setLevel(inner, 1) }
        assertRefused("workItem.levelNotRootContainer" to 409) { setLevel(single, 1) }
    }

    @Test
    fun `setting a level needs administer and a visible target`() {
        val root = item(phase)
        val hidden = item(phase, rank = 2)

        assertRefused("auth.forbidden" to 403) { setLevel(root, 1, editor) }
        // Ohne Recht verrät die Antwort nicht, ob die Revision passt.
        assertRefused("auth.forbidden" to 403) { setLevel(root, 1, editor, revision = 9) }
        assertRefused("workItem.revisionConflict" to 412) { setLevel(root, 1, revision = 2) }
        assertRefused("workItem.levelNotVisible" to 409) { setLevel(root, 2, deputy) }
        assertRefused("workItem.notFound" to 404) { setLevel(hidden, 1, deputy) }
        assertRefused("workItem.notFound" to 404) { setLevel(root.copy(number = 999), 1, deputy) }
        assertRefused("project.notFound" to 404) { setLevel(root, 1, Actor.SYSTEM) }
        assertThat(setLevel(root, 1, deputy).securityLevelId).isEqualTo(level(1))
    }

    @Test
    fun `a level outside the scheme of the project is unknown`() {
        val root = item(phase)
        val foreign = data.securityScheme("other", listOf("x", "y")).levelIds[1]

        // Eine Projektstufe ist keine Schemastufe.
        listOf(foreign, UUID.randomUUID(), level(1)).forEach { id ->
            assertRefused("workItem.levelUnknown" to 400) { items.setSecurityLevel(lead, project.id, root.number, 1, id) }
        }
    }

    @Test
    fun `setting the current level changes nothing`() {
        val root = item(phase, rank = 1)
        val child = item(epic, root)

        assertThat(setLevel(root, 1)).isEqualTo(root)
        assertThat(reload(child)).isEqualTo(child)
        assertThat(historySize()).isZero()
        assertRefused("workItem.revisionConflict" to 412) { setLevel(root, 1, revision = 7) }
    }

    @Test
    fun `an agent never sets a level, also not by moving, but moves within one`() {
        val root = item(phase)
        val child = item(epic, root, owner = guest)
        val internal = item(phase, rank = 1)
        val target = item(phase)
        val agent = lead.agent()

        val before = snapshot()
        assertThat(tokenRefusal { setLevel(root, 2, actor = agent) }).isEqualTo(RefusalCause.TOKEN to ADMINISTER)
        assertThat(tokenRefusal { move(child, internal, actor = agent) }).isEqualTo(RefusalCause.TOKEN to ADMINISTER)
        assertThat(snapshot()).isEqualTo(before)
        assertThat(historySize()).isZero()

        move(child, target, actor = agent)
        val recorded =
            jdbc
                .sql("SELECT count(*) FROM activity WHERE actor_kind = 'agent' AND principal_id = :principal AND token_id = :token")
                .param("principal", lead.id)
                .param("token", agent.tokenId)
                .query(Long::class.java)
                .single()
        assertThat(recorded).isPositive().isEqualTo(historySize())
        // Dem Menschen selbst gelingt beides.
        setLevel(root, 2)
        move(reload(child), internal)
    }

    @Test
    fun `without history neither level nor move happen`() {
        val root = item(phase)
        val child = item(epic, root)
        val target = item(phase, rank = 1)
        val before = snapshot()
        jdbc.sql("ALTER TABLE activity ADD CONSTRAINT test_refuse CHECK (cause_kind = 'direct') NOT VALID").update()
        try {
            assertThatThrownBy { setLevel(root, 1) }.isInstanceOf(DataIntegrityViolationException::class.java)
            assertThatThrownBy { move(root, target) }.isInstanceOf(DataIntegrityViolationException::class.java)
        } finally {
            jdbc.sql("ALTER TABLE activity DROP CONSTRAINT test_refuse").update()
        }
        assertThat(snapshot()).isEqualTo(before).contains(child)
        assertThat(historySize()).isZero()
    }

    // --- Umhängen

    @Test
    fun `move within a level rewrites the paths of the subtree`() {
        val from = item(phase)
        val moved = item(epic, from, owner = guest)
        val child = item(story, moved)
        val grandchild = item(subtask, child)
        val sibling = item(epic, from)
        val top = item(phase)
        val to = item(phase, top)

        val result = move(moved, to, member)

        val path = "${top.number}.${to.number}.${moved.number}"
        assertThat(result).isEqualTo(moved.copy(parentId = to.id, parentNumber = to.number, path = path, revision = 2))
        assertThat(reload(child)).isEqualTo(child.copy(path = "$path.${child.number}", revision = 2))
        assertThat(reload(grandchild)).isEqualTo(grandchild.copy(path = "$path.${child.number}.${grandchild.number}", revision = 2))
        listOf(from, sibling, top, to).forEach { assertThat(reload(it)).isEqualTo(it) }
        assertThat(history(moved)).containsExactly(Entry("parent", "${from.id}", "${to.id}", "direct", null))
        listOf(child, grandchild).forEach {
            assertThat(history(it)).containsExactly(Entry("path", null, null, "move", moved.id))
        }
        assertThat(historySize()).isEqualTo(3)
    }

    @Test
    fun `move takes the level of the new parent, stricter and more open`() {
        val secret = item(phase, rank = 2)
        val internal = item(phase, rank = 1)
        val moved = item(epic, item(phase), owner = member)
        val child = item(story, moved, owner = guest)
        val grandchild = item(subtask, child, owner = editor)

        val inSecret = move(moved, secret)

        assertThat(inSecret).isEqualTo(
            moved.copy(
                parentId = secret.id,
                parentNumber = secret.number,
                path = "${secret.number}.${moved.number}",
                ownerId = null,
                securityLevelId = level(2),
                revision = 2,
            ),
        )
        assertThat(listOf(child, grandchild).map { reload(it) }.map { Triple(it.securityLevelId, it.ownerId, it.revision) })
            .containsExactly(Triple(level(2), null, 2), Triple(level(2), editor.id, 2))
        assertThat(visibleNumbers(member)).doesNotContain(moved.number, child.number, grandchild.number)
        assertThat(history(moved)).containsExactly(
            Entry("parent", "${moved.parentId}", "${secret.id}", "direct", null),
            Entry("security_level", "${level(0)}", "${level(2)}", "direct", null),
            Entry("owner", "${member.id}", null, "direct", null),
        )
        assertThat(history(child)).containsExactly(
            Entry("path", null, null, "move", moved.id),
            Entry("security_level", "${level(0)}", "${level(2)}", "move", moved.id),
            Entry("owner", "${guest.id}", null, "move", moved.id),
        )
        assertTreeValid()

        val inInternal = move(inSecret, internal)

        assertThat(inInternal.securityLevelId).isEqualTo(level(1))
        assertThat(listOf(child, grandchild).map { reload(it) }.map { it.securityLevelId to it.revision }).containsOnly(level(1) to 3L)
        assertThat(visibleNumbers(member)).contains(moved.number, child.number, grandchild.number)
    }

    @Test
    fun `move to the top keeps the level and needs only edit`() {
        val secret = item(phase, rank = 2)
        val moved = item(epic, secret, owner = editor)
        val child = item(story, moved)
        val leaf = item(subtask, child)

        assertThat(move(moved, null, editor))
            .isEqualTo(moved.copy(parentId = null, parentNumber = null, path = "${moved.number}", revision = 2))
        assertThat(reload(child).path).isEqualTo("${moved.number}.${child.number}")
        assertThat(reload(child).securityLevelId).isEqualTo(level(2))
        assertThat(history(moved)).containsExactly(Entry("parent", "${secret.id}", null, "direct", null))
        assertRefused("workItem.typeNotRoot" to 409) { move(leaf, null, revision = 2) }

        // Vom Ast ohne „container“ nach oben: Die Stufe bleibt ebenfalls.
        assertThat(move(child, null, editor, revision = 2).securityLevelId).isEqualTo(level(2))
    }

    @Test
    fun `move with a change of level needs administer`() {
        val internal = item(phase, rank = 1)
        val moved = item(epic)
        val open = item(phase)
        item(story, moved, owner = guest)

        assertRefused("auth.forbidden" to 403) { move(moved, internal, member) }
        assertRefused("auth.forbidden" to 403) { move(internal, open, member) }
        assertThat(move(moved, internal, deputy).securityLevelId).isEqualTo(level(1))
    }

    @Test
    fun `move needs edit on the ticket and on the new parent`() {
        // „bearbeiten“ nur bis „public“, „ansehen“ bis „secret“.
        val user = data.user("mixed")
        val group = data.group("mixed-g")
        data.groupMember(group, user)
        val writer = data.role("writer")
        val watcher = data.role("watcher")
        grant(writer, "view", "edit", "administer")
        grant(watcher, "view")
        clear(watcher, 2)
        data.member(project.id, writer, group)
        data.member(project.id, watcher, group)
        val mixed = Actor.human(user)
        val open = item(epic)
        val internal = item(phase, rank = 1)
        val child = item(epic, internal)
        val target = item(phase)

        assertRefused("auth.forbidden" to 403) { move(open, internal, mixed) }
        assertRefused("auth.forbidden" to 403) { move(child, null, mixed) }
        assertRefused("auth.forbidden" to 403) { move(open, target, guest) }
        assertThat(move(open, target, mixed).revision).isEqualTo(2)
    }

    private fun grant(
        role: UUID,
        vararg actions: String,
    ) = actions.forEach {
        jdbc
            .sql(
                "INSERT INTO permission_scheme_grant (scheme_id, role_id, action) " +
                    "SELECT permission_scheme_id, :role, :action FROM project WHERE id = :id",
            ).param("role", role)
            .param("action", it)
            .param("id", project.id)
            .update()
    }

    private fun clear(
        role: UUID,
        rank: Int,
    ) = jdbc
        .sql("INSERT INTO security_scheme_clearance (scheme_id, role_id, level_id) VALUES (:scheme, :role, :level)")
        .param("scheme", schemeId)
        .param("role", role)
        .param("level", schemeLevels[rank])
        .update()

    @Test
    fun `an invisible new parent answers like a missing one`() {
        val moved = item(epic)
        val hidden = item(phase, rank = 2)
        val hiddenStory = item(story, rank = 2)

        listOf(hidden, hiddenStory, hidden.copy(number = 999)).forEach { parent ->
            assertRefused("workItem.notFound" to 404) { move(moved, parent, deputy) }
            assertRefused("workItem.notFound" to 404) { move(moved, parent, deputy, revision = 9) }
        }
        assertRefused("workItem.notFound" to 404) { move(hidden, moved, deputy) }
        assertRefused("project.notFound" to 404) { move(moved, hidden, Actor.SYSTEM) }
    }

    @Test
    fun `move into the own subtree is refused`() {
        val root = item(phase)
        val inner = item(phase, root)
        val deep = item(phase, inner)

        listOf(root, inner, deep).forEach { assertRefused("workItem.moveIntoSubtree" to 409) { move(root, it) } }
        // Gleicher Anfang der Nummer ist kein Teilbaum.
        repeat(10) { item(story) }
        val ten = item(phase)
        assertThat(ten.path).startsWith(root.path)
        assertThat(move(root, ten).path).isEqualTo("${ten.number}.${root.number}")
    }

    // --- Tiefe. Nie mehr als 60 Ebenen anlegen: Zu lange Pfade bringen den GiST-Index und damit den Server zum Absturz.

    /** Kette aus [levels] Phasen, die oberste zuerst. */
    private fun chain(
        levels: Int,
        below: WorkItem? = null,
    ): List<WorkItem> = generateSequence(item(phase, below)) { item(phase, it) }.take(levels).toList()

    @Test
    fun `create reaches level 50 and stops there`() {
        val chain = chain(49)
        val last = items.create(member, project.id, NewWorkItem(epic, "Ebene 50", parentNumber = chain.last().number))
        assertThat(last.path.split(".")).hasSize(50)

        assertRefused("workItem.tooDeep" to 409) {
            items.create(member, project.id, NewWorkItem(story, "Ebene 51", parentNumber = last.number))
        }
        // Ohne das Recht verrät die Antwort die Tiefe nicht.
        assertRefused("auth.forbidden" to 403) {
            items.create(guest, project.id, NewWorkItem(story, "Ebene 51", parentNumber = last.number))
        }
    }

    @Test
    fun `move counts the deepest branch of the subtree`() {
        val chain = chain(48)
        val moved = item(phase)
        item(story, moved)
        val branch = item(epic, moved)
        val leaf = item(story, branch)

        // Der Teilbaum hat drei Ebenen: unter Ebene 48 reicht er bis 51, unter Ebene 47 bis 50.
        assertRefused("workItem.tooDeep" to 409) { move(moved, chain[47]) }
        assertRefused("auth.forbidden" to 403) { move(moved, chain[47], guest) }
        assertThat(move(moved, chain[46]).path.split(".")).hasSize(48)
        assertThat(reload(leaf).path.split(".")).hasSize(50)
        assertThat(move(moved, null, revision = 2).path).isEqualTo("${moved.number}")
    }

    @Test
    fun `move of a single ticket reaches level 50 and stops there`() {
        val chain = chain(50)
        val moved = item(epic)

        assertRefused("workItem.tooDeep" to 409) { move(moved, chain[49]) }
        assertThat(move(moved, chain[48]).path.split(".")).hasSize(50)
    }

    @Test
    fun `move follows the type rules`() {
        val root = item(epic)
        val child = item(story, root)
        val leaf = item(subtask, child)
        val top = item(phase)
        val target = item(story)

        assertRefused("workItem.typeNotAllowedHere" to 409) { move(leaf, root) }
        assertRefused("workItem.typeNotAllowedHere" to 409) { move(top, root) }
        assertRefused("workItem.revisionConflict" to 412) { move(leaf, target, revision = 2) }
        assertThat(move(leaf, target).revision).isEqualTo(2)
    }

    @Test
    fun `move to the current parent changes nothing`() {
        val root = item(phase)
        val child = item(epic, root)
        // Auch dann, wenn der Typ dort inzwischen nicht mehr erlaubt wäre.
        jdbc.sql("DELETE FROM work_item_type_parent").update()

        assertThat(move(child, root)).isEqualTo(child)
        assertThat(move(root, null)).isEqualTo(root)
        assertThat(historySize()).isZero()
        assertRefused("workItem.revisionConflict" to 412) { move(child, root, revision = 3) }
    }
}
