package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.query.KeysetPage
import org.protrack.query.WorkItemFilter
import org.protrack.query.WorkItemQueries
import org.protrack.query.WorkItemSort
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SecuritySchemesIT : PostgresTestBase() {
    @Autowired lateinit var schemes: SecuritySchemes

    @Autowired lateinit var queries: WorkItemQueries

    private fun failure(block: () -> Unit) = catchThrowableOfType(ProjectException::class.java) { block() }

    private fun ranks(scheme: SecurityScheme) = scheme.levels.map { it.key to it.rank }

    /** Schlüssel der Projektstufen von [projectId] nach Rang, gelesen über die View, die Trigger und Rechteprüfung nutzen. */
    private fun projectLevels(projectId: UUID) =
        jdbc
            .sql("SELECT key, rank FROM v_project_security_level_v1 WHERE project_id = :p ORDER BY rank")
            .param("p", projectId)
            .query { rs, _ -> rs.getString("key") to rs.getInt("rank") }
            .list()

    private fun visibleTitles(userId: UUID) =
        queries
            .list(Actor.human(userId), WorkItemFilter(), WorkItemSort.NUMBER_ASC, KeysetPage(200))
            .rows
            .map { it.title }

    /** Benutzer in einer eigenen Gruppe, die im Projekt die Rolle [roleId] hat. */
    private fun memberWith(
        login: String,
        projectId: UUID,
        roleId: UUID,
    ): UUID {
        val user = data.user(login)
        val group = data.group("$login-g")
        data.groupMember(group, user)
        data.member(projectId, roleId, group)
        return user
    }

    @Test
    fun `create has exactly the first level at rank 0`() {
        val s = schemes.create("std", "Standard", "public", "Öffentlich")
        assertThat(s.key).isEqualTo("std")
        assertThat(s.name).isEqualTo("Standard")
        assertThat(s.levels).singleElement().satisfies({
            assertThat(it.key).isEqualTo("public")
            assertThat(it.name).isEqualTo("Öffentlich")
            assertThat(it.rank).isZero()
        })
        assertThat(s.clearances).isEmpty()
        assertThat(schemes.list()).containsExactly(s)
        assertThat(schemes.find(s.id)).isEqualTo(s)
        assertThat(schemes.find(UUID.randomUUID())).isNull()
    }

    @Test
    fun `key rules and rename`() {
        val s = schemes.create("std", "Standard", "public", "Öffentlich")
        assertThat(failure { schemes.create("std", "x", "aa", "a") }.let { it.key to it.status }).isEqualTo("scheme.keyTaken" to 409)
        assertThat(failure { schemes.create("S", "x", "aa", "a") }.let { it.key to it.status }).isEqualTo("scheme.keyInvalid" to 400)
        assertThat(failure { schemes.create("other", "x", "A", "a") }.let { it.key to it.status }).isEqualTo("level.keyInvalid" to 400)
        assertThat(failure { schemes.create("other", "x", "a", "a") }.let { it.key to it.status }).isEqualTo("level.keyInvalid" to 400)
        assertThat(schemes.list().map { it.key }).containsExactly("std")
        assertThat(schemes.rename(s.id, "Neu").name).isEqualTo("Neu")
        assertThat(failure { schemes.rename(UUID.randomUUID(), "x") }.let { it.key to it.status }).isEqualTo("scheme.notFound" to 404)
    }

    @Test
    fun `addLevel after middle renumbers and keeps order`() {
        val ids = data.securityScheme("std", listOf("a", "b", "c"))
        val s = schemes.addLevel(ids.id, "neu", "Neu", afterLevelId = ids.levelIds[0])
        assertThat(ranks(s)).containsExactly("a" to 0, "neu" to 1, "b" to 2, "c" to 3)
        assertThat(s.levels.filter { it.key != "neu" }.map { it.id }).isEqualTo(ids.levelIds)
        assertThat(schemes.find(ids.id)).isEqualTo(s)
    }

    @Test
    fun `addLevel after the last level appends`() {
        val ids = data.securityScheme("std", listOf("a", "b"))
        val s = schemes.addLevel(ids.id, "top", "Top", afterLevelId = ids.levelIds[1])
        assertThat(ranks(s)).containsExactly("a" to 0, "b" to 1, "top" to 2)
    }

    @Test
    fun `addLevel errors`() {
        val ids = data.securityScheme("std", listOf("aa", "bb"))
        val other = data.securityScheme("other", listOf("x"))
        assertThat(failure { schemes.addLevel(ids.id, "bb", "B", ids.levelIds[0]) }.let { it.key to it.status })
            .isEqualTo("level.keyTaken" to 409)
        assertThat(failure { schemes.addLevel(ids.id, "nn", "N", other.levelIds[0]) }.let { it.key to it.status })
            .isEqualTo("level.notFound" to 404)
        assertThat(failure { schemes.addLevel(UUID.randomUUID(), "nn", "N", ids.levelIds[0]) }.key).isEqualTo("scheme.notFound")
        listOf("N", "1a", "n", "a_b", "a".repeat(33)).forEach { key ->
            assertThat(failure { schemes.addLevel(ids.id, key, "N", ids.levelIds[0]) }.let { it.key to it.status })
                .`as`(key)
                .isEqualTo("level.keyInvalid" to 400)
        }
        assertThat(ranks(schemes.find(ids.id)!!)).containsExactly("aa" to 0, "bb" to 1)
    }

    @Test
    fun `insert between levels keeps visibility and inheritance`() {
        val r = data.role("r")
        val r0 = data.role("r0")
        val view = setOf(PermissionAction.VIEW)
        val scheme = data.securityScheme("std", listOf("a", "b"), mapOf(r to 1))
        val project = data.project("PT", data.permissionScheme("std", mapOf(r to view, r0 to view)), scheme.id)
        val (levelA, levelB) = project.securityLevelIds
        val type = data.type("task")
        val (open, version) = data.workflowStatus()
        val parent = data.workItem(project.id, type, levelB, title = "parent")
        val child = data.workItem(project.id, type, levelA, parentId = parent, title = "child")
        listOf(parent, child).forEach { data.workflowRow(it, open, version) }
        val cleared = memberWith("cleared", project.id, r)
        val open0 = memberWith("open0", project.id, r0)
        assertThat(visibleTitles(cleared)).containsExactly("parent", "child")
        assertThat(visibleTitles(open0)).containsExactly("child")

        schemes.addLevel(scheme.id, "mid", "Mitte", afterLevelId = scheme.levelIds[0])

        assertThat(projectLevels(project.id)).containsExactly("a" to 0, "mid" to 1, "b" to 2)
        assertThat(visibleTitles(cleared)).containsExactly("parent", "child")
        assertThat(visibleTitles(open0)).containsExactly("child")
        // Der Trigger work_item_security_inheritance prüft beim Update gegen Eltern- und Kindstufe; beides bleibt gültig.
        listOf(child to levelA, parent to levelB).forEach { (item, level) ->
            jdbc
                .sql("UPDATE work_item SET security_level_id = :level WHERE id = :id")
                .param("level", level)
                .param("id", item)
                .update()
        }
    }

    @Test
    fun `concurrent addLevel keeps ranks contiguous`() {
        val ids = data.securityScheme("std", listOf("a", "b"))
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val futures =
                listOf("xx", "yy").map { key ->
                    pool.submit<SecurityScheme> {
                        start.await()
                        schemes.addLevel(ids.id, key, key, afterLevelId = ids.levelIds[0])
                    }
                }
            start.countDown()
            futures.forEach { it.get(30, TimeUnit.SECONDS) }
        } finally {
            pool.shutdown()
        }
        val levels = schemes.find(ids.id)!!.levels
        assertThat(levels.map { it.rank }).containsExactly(0, 1, 2, 3)
        assertThat(levels.first().key).isEqualTo("a")
        assertThat(levels.last().key).isEqualTo("b")
        assertThat(levels.subList(1, 3).map { it.key }).containsExactlyInAnyOrder("xx", "yy")
    }

    @Test
    fun `addLevel creates security_level rows for every project using the scheme`() {
        val ids = data.securityScheme("std", listOf("a", "b"))
        val permissions = data.permissionScheme("std", emptyMap())
        val p1 = data.project("P1", permissions, ids.id)
        val p2 = data.project("P2", permissions, ids.id)
        val other = data.projectWithLevels("P3", listOf("a", "b"))

        val s = schemes.addLevel(ids.id, "mid", "Mitte", afterLevelId = ids.levelIds[0])

        val mid = s.levels.single { it.key == "mid" }.id
        listOf(p1, p2).forEach { p ->
            assertThat(projectLevels(p.id)).containsExactly("a" to 0, "mid" to 1, "b" to 2)
            val schemeOfRow =
                jdbc
                    .sql("SELECT scheme_id FROM security_level WHERE project_id = :p AND scheme_level_id = :l")
                    .param("p", p.id)
                    .param("l", mid)
                    .query(UUID::class.java)
                    .single()
            assertThat(schemeOfRow).isEqualTo(ids.id)
        }
        assertThat(projectLevels(other.id)).containsExactly("a" to 0, "b" to 1)
    }

    @Test
    fun `renameLevel changes only the name`() {
        val ids = data.securityScheme("std", listOf("a", "b"))
        val s = schemes.renameLevel(ids.id, ids.levelIds[1], "Geheim")
        assertThat(s.levels[1]).isEqualTo(SchemeLevel(ids.levelIds[1], "b", "Geheim", 1))
        val other = data.securityScheme("other", listOf("x"))
        assertThat(failure { schemes.renameLevel(ids.id, other.levelIds[0], "x") }.key).isEqualTo("level.notFound")
    }

    @Test
    fun `deleteLevel rank 0 is refused`() {
        val ids = data.securityScheme("std", listOf("a", "b"))
        val e = failure { schemes.deleteLevel(ids.id, ids.levelIds[0]) }
        assertThat(e.key to e.status).isEqualTo("level.firstFixed" to 409)
        assertThat(ranks(schemes.find(ids.id)!!)).containsExactly("a" to 0, "b" to 1)
    }

    @Test
    fun `deleteLevel used by work item`() {
        val ids = data.securityScheme("std", listOf("a", "b"))
        val project = data.project("PT", data.permissionScheme("std", emptyMap()), ids.id)
        data.workItem(project.id, data.type("task"), project.securityLevelIds[1])
        val e = failure { schemes.deleteLevel(ids.id, ids.levelIds[1]) }
        assertThat(e.key to e.status).isEqualTo("level.inUse" to 409)
        assertThat(projectLevels(project.id)).containsExactly("a" to 0, "b" to 1)
    }

    @Test
    fun `deleteLevel used by clearance or default level`() {
        val r = data.role("r")
        val ids = data.securityScheme("std", listOf("a", "b", "c"), mapOf(r to 1))
        val project = data.project("PT", data.permissionScheme("std", emptyMap()), ids.id)
        jdbc
            .sql("UPDATE project SET default_level_id = :l WHERE id = :p")
            .param("l", ids.levelIds[2])
            .param("p", project.id)
            .update()
        assertThat(failure { schemes.deleteLevel(ids.id, ids.levelIds[1]) }.key).isEqualTo("level.inUse")
        assertThat(failure { schemes.deleteLevel(ids.id, ids.levelIds[2]) }.key).isEqualTo("level.inUse")
        assertThat(projectLevels(project.id)).containsExactly("a" to 0, "b" to 1, "c" to 2)
    }

    @Test
    fun `deleteLevel unused closes the gap`() {
        val ids = data.securityScheme("std", listOf("a", "b", "c"))
        val project = data.project("PT", data.permissionScheme("std", emptyMap()), ids.id)
        val s = schemes.deleteLevel(ids.id, ids.levelIds[1])
        assertThat(ranks(s)).containsExactly("a" to 0, "c" to 1)
        assertThat(projectLevels(project.id)).containsExactly("a" to 0, "c" to 1)
        val other = data.securityScheme("other", listOf("x", "y"))
        assertThat(failure { schemes.deleteLevel(ids.id, other.levelIds[1]) }.key).isEqualTo("level.notFound")
    }

    @Test
    fun `setClearance null means rank 0`() {
        val r = data.role("r")
        val ids = data.securityScheme("std", listOf("a", "b"))
        val project = data.project("PT", data.permissionScheme("std", mapOf(r to setOf(PermissionAction.VIEW))), ids.id)
        val type = data.type("task")
        val (open, version) = data.workflowStatus()
        data.workflowRow(data.workItem(project.id, type, project.securityLevelIds[0], title = "low"), open, version)
        data.workflowRow(data.workItem(project.id, type, project.securityLevelIds[1], title = "high"), open, version)
        val user = memberWith("user", project.id, r)
        assertThat(visibleTitles(user)).containsExactly("low")

        val set = schemes.setClearance(ids.id, r, ids.levelIds[1])
        assertThat(set.clearances).isEqualTo(mapOf(r to ids.levelIds[1]))
        assertThat(visibleTitles(user)).containsExactly("low", "high")

        val cleared = schemes.setClearance(ids.id, r, null)
        assertThat(cleared.clearances).isEmpty()
        assertThat(visibleTitles(user)).containsExactly("low")
    }

    @Test
    fun `setClearance errors`() {
        val r = data.role("r")
        val ids = data.securityScheme("std", listOf("a"))
        val other = data.securityScheme("other", listOf("x"))
        assertThat(failure { schemes.setClearance(ids.id, r, other.levelIds[0]) }.key).isEqualTo("level.notFound")
        assertThat(failure { schemes.setClearance(ids.id, UUID.randomUUID(), ids.levelIds[0]) }.key).isEqualTo("role.notFound")
        assertThat(failure { schemes.setClearance(UUID.randomUUID(), r, null) }.key).isEqualTo("scheme.notFound")
    }

    @Test
    fun `delete of a scheme used by a project is 409 and an unused one is removed`() {
        val used = data.securityScheme("used", listOf("a"))
        data.project("PT", data.permissionScheme("std", emptyMap()), used.id)
        val e = failure { schemes.delete(used.id) }
        assertThat(e.key to e.status).isEqualTo("scheme.inUse" to 409)
        val unused = schemes.create("free", "Frei", "aa", "A")
        schemes.setClearance(unused.id, data.role("r"), unused.levels[0].id)
        schemes.delete(unused.id)
        assertThat(schemes.find(unused.id)).isNull()
        assertThat(failure { schemes.delete(unused.id) }.key).isEqualTo("scheme.notFound")
    }
}
