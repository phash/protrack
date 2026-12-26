package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.identity.Groups
import org.protrack.project.PermissionAction.ADMINISTER
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.query.AccessPredicate
import org.protrack.query.KeysetPage
import org.protrack.query.WorkItemFilter
import org.protrack.query.WorkItemQueries
import org.protrack.query.WorkItemSort
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import java.util.SplittableRandom
import java.util.UUID

class ProjectAccessIT : PostgresTestBase() {
    @Autowired lateinit var access: ProjectAccess

    @Autowired lateinit var projects: Projects

    @Autowired lateinit var permissionSchemes: PermissionSchemes

    @Autowired lateinit var securitySchemes: SecuritySchemes

    @Autowired lateinit var groups: Groups

    @Autowired lateinit var queries: WorkItemQueries

    private fun visibleTitles(userId: UUID) =
        queries
            .list(Actor.human(userId), WorkItemFilter(), WorkItemSort.NUMBER_ASC, KeysetPage(200))
            .rows
            .map { it.title }

    /** Benutzer in einer eigenen Gruppe; liefert (Benutzer, Gruppe). */
    private fun userInGroup(login: String): Pair<UUID, UUID> {
        val user = data.user(login)
        val group = data.group("$login-g")
        data.groupMember(group, user)
        return user to group
    }

    /**
     * Projekt PT: Rolle `reader` (ansehen, Freigabe Rang 1), `editor` (nur bearbeiten), `admin` (alle Aktionen); Stufen
     * public, internal, secret mit je einem Arbeitspaket.
     */
    private inner class Scenario {
        val reader = data.role("reader")
        val editor = data.role("editor")
        val admin = data.role("admin")
        val permissionScheme =
            data.permissionScheme("std", mapOf(reader to setOf(VIEW), editor to setOf(EDIT), admin to PermissionAction.entries.toSet()))
        val securityScheme = data.securityScheme("std", listOf("public", "internal", "secret"), mapOf(reader to 1, admin to 2))
        val project = data.project("PT", permissionScheme, securityScheme.id)
        val pt: Project = projects.findByKey("PT")!!

        init {
            val type = data.type("task")
            val (open, version) = data.workflowStatus()
            listOf("public", "internal", "secret").forEachIndexed { rank, title ->
                data.workflowRow(data.workItem(project.id, type, project.securityLevelIds[rank], title = title), open, version)
            }
        }
    }

    /** Zählt wie `hasRole` in Bedingungen: jede Mitgliedschaft über eine Gruppe, auch in einer Rolle ohne Rechte. */
    @Test
    fun `role keys are the roles of the memberships in the project`() {
        val s = Scenario()
        val far = data.project("QQ", s.permissionScheme, s.securityScheme.id)
        val without = data.role("without")
        val (user, group) = userInGroup("user")
        val (other, otherGroup) = userInGroup("other")
        val second = data.group("second")
        data.groupMember(second, user)
        data.member(s.project.id, s.reader, group)
        data.member(s.project.id, s.reader, second)
        data.member(s.project.id, without, second)
        data.member(s.project.id, s.admin, otherGroup)
        data.member(far.id, s.editor, group)

        assertThat(access.roleKeys(user, s.project.id)).containsExactlyInAnyOrder("reader", "without")
        assertThat(access.roleKeys(user, far.id)).containsExactly("editor")
        assertThat(access.roleKeys(other, far.id)).isEmpty()
        assertThat(access.roleKeys(UUID.randomUUID(), s.project.id)).isEmpty()
    }

    @Test
    fun `visible projects need view`() {
        val s = Scenario()
        val (reader, readerGroup) = userInGroup("reader")
        val (editor, editorGroup) = userInGroup("editor")
        val (outsider, _) = userInGroup("outsider")
        projects.addMember(s.pt.id, Membership(s.reader, readerGroup))
        projects.addMember(s.pt.id, Membership(s.editor, editorGroup))
        val qq = data.projectWithLevels("QQ")
        assertThat(access.visibleProjects(Actor.human(reader))).containsExactly(s.pt)
        assertThat(access.visibleProjects(Actor.human(editor))).isEmpty()
        assertThat(access.visibleProjects(Actor.human(outsider))).isEmpty()
        assertThat(access.visibleProjects(Actor.human(UUID.randomUUID()))).isEmpty()
        // Zwei Rollen über zwei Gruppen: das Projekt erscheint einmal.
        val second = data.group("reader-2")
        data.groupMember(second, reader)
        projects.addMember(s.pt.id, Membership(s.admin, second))
        assertThat(access.visibleProjects(Actor.human(reader))).containsExactly(s.pt)
        assertThat(access.visibleProjects(Actor.human(reader)).map { it.id }).doesNotContain(qq.id)
    }

    @Test
    fun `removing membership or deleting group ends visibility`() {
        val s = Scenario()
        val (user, group) = userInGroup("reader")
        projects.addMember(s.pt.id, Membership(s.reader, group))
        assertThat(visibleTitles(user)).containsExactly("public", "internal")
        projects.removeMember(s.pt.id, Membership(s.reader, group))
        assertThat(visibleTitles(user)).isEmpty()
        assertThat(access.visibleProjects(Actor.human(user))).isEmpty()

        projects.addMember(s.pt.id, Membership(s.reader, group))
        assertThat(visibleTitles(user)).containsExactly("public", "internal")
        groups.delete(group)
        assertThat(visibleTitles(user)).isEmpty()
        assertThat(access.visibleProjects(Actor.human(user))).isEmpty()
        assertThat(projects.members(s.pt.id)).isEmpty()
        assertThat(groups.list().map { it.id }).doesNotContain(group)
    }

    @Test
    fun `revoking grant and lowering clearance end visibility`() {
        val s = Scenario()
        val (user, group) = userInGroup("admin")
        projects.addMember(s.pt.id, Membership(s.admin, group))
        assertThat(visibleTitles(user)).containsExactly("public", "internal", "secret")
        securitySchemes.setClearance(s.securityScheme.id, s.admin, s.securityScheme.levelIds[1])
        assertThat(visibleTitles(user)).containsExactly("public", "internal")
        securitySchemes.setClearance(s.securityScheme.id, s.admin, null)
        assertThat(visibleTitles(user)).containsExactly("public")
        permissionSchemes.setGrants(s.permissionScheme, s.admin, emptySet())
        assertThat(visibleTitles(user)).isEmpty()
        assertThat(access.visibleProjects(Actor.human(user))).isEmpty()
        assertThat(access.can(Actor.human(user), s.pt.id, VIEW)).isFalse()
    }

    @Test
    fun `switching to a scheme without rights for the role ends visibility`() {
        val s = Scenario()
        val (user, group) = userInGroup("reader")
        projects.addMember(s.pt.id, Membership(s.reader, group))
        assertThat(visibleTitles(user)).containsExactly("public", "internal")
        assertThat(access.visibleProjects(Actor.human(user))).containsExactly(s.pt)
        assertThat(access.can(Actor.human(user), s.pt.id, VIEW)).isTrue()
        // Im neuen Schema hat `reader` keine Aktion; die Mitgliedschaft bleibt bestehen.
        val withoutReader = data.permissionScheme("other", mapOf(s.admin to PermissionAction.entries.toSet()))
        projects.assignPermissionScheme(s.pt.id, withoutReader)
        assertThat(projects.members(s.pt.id)).contains(Membership(s.reader, group))
        assertThat(visibleTitles(user)).isEmpty()
        assertThat(access.visibleProjects(Actor.human(user))).isEmpty()
        assertThat(access.can(Actor.human(user), s.pt.id, VIEW)).isFalse()
    }

    @Test
    fun `can administer`() {
        val s = Scenario()
        val (admin, adminGroup) = userInGroup("admin")
        val (reader, readerGroup) = userInGroup("reader")
        val (outsider, _) = userInGroup("outsider")
        projects.addMember(s.pt.id, Membership(s.admin, adminGroup))
        projects.addMember(s.pt.id, Membership(s.reader, readerGroup))
        assertThat(access.can(Actor.human(admin), s.pt.id, ADMINISTER)).isTrue()
        assertThat(access.can(Actor.human(reader), s.pt.id, ADMINISTER)).isFalse()
        assertThat(access.can(Actor.human(reader), s.pt.id, VIEW)).isTrue()
        assertThat(access.can(Actor.human(outsider), s.pt.id, ADMINISTER)).isFalse()
        assertThat(access.can(Actor.human(admin), UUID.randomUUID(), ADMINISTER)).isFalse()
        val qq = data.projectWithLevels("QQ")
        assertThat(access.can(Actor.human(admin), qq.id, ADMINISTER)).isFalse()
    }

    @Test
    fun `cleared levels end at the clearance of the role that has the action`() {
        val s = Scenario()
        val (reader, readerGroup) = userInGroup("reader")
        projects.addMember(s.pt.id, Membership(s.reader, readerGroup))
        val levels = s.project.securityLevelIds
        assertThat(access.clearedLevels(Actor.human(reader), s.pt.id, VIEW)).containsExactlyInAnyOrder(levels[0], levels[1])
        assertThat(access.clearedLevels(Actor.human(reader), s.pt.id, EDIT)).isEmpty()

        // Eine zweite Rolle gibt „bearbeiten“ nur bis Rang 0; die Freigabe von `reader` zählt dafür nicht.
        projects.addMember(s.pt.id, Membership(s.editor, readerGroup))
        assertThat(access.clearedLevels(Actor.human(reader), s.pt.id, EDIT)).containsExactly(levels[0])
        assertThat(access.clearedLevels(Actor.human(reader), s.pt.id, VIEW)).containsExactlyInAnyOrder(levels[0], levels[1])
        assertThat(access.clearedLevels(Actor.human(reader), UUID.randomUUID(), VIEW)).isEmpty()
    }

    @Test
    fun `an unknown token and the system have no rights, whatever the principal may do`() {
        val s = Scenario()
        val (admin, group) = userInGroup("admin")
        projects.addMember(s.pt.id, Membership(s.admin, group))
        assertThat(access.can(Actor.human(admin), s.pt.id, ADMINISTER)).isTrue()
        data.agentLimit(s.pt.id)

        for (actor in listOf(Actor.agent(admin, UUID.randomUUID()), Actor.SYSTEM)) {
            assertThat(access.visibleProjects(actor)).isEmpty()
            for (action in PermissionAction.entries) {
                assertThat(access.can(actor, s.pt.id, action)).describedAs("${actor.kind} ${action.key}").isFalse()
                assertThat(access.clearedLevels(actor, s.pt.id, action)).describedAs("${actor.kind} ${action.key}").isEmpty()
            }
            assertThat(queries.list(actor, WorkItemFilter(), WorkItemSort.NUMBER_ASC, KeysetPage(200)).rows).isEmpty()
            assertThat(queries.count(actor, WorkItemFilter())).isZero()
        }
    }

    @Test
    fun `the levels a third account sees are those of its own view`() {
        val s = Scenario()
        val (reader, readerGroup) = userInGroup("reader")
        val (editor, editorGroup) = userInGroup("editor")
        projects.addMember(s.pt.id, Membership(s.reader, readerGroup))
        projects.addMember(s.pt.id, Membership(s.editor, editorGroup))
        val levels = s.project.securityLevelIds

        assertThat(access.levelsVisibleTo(reader, s.pt.id)).containsExactlyInAnyOrder(levels[0], levels[1])
        assertThat(access.levelsVisibleTo(editor, s.pt.id)).isEmpty()
        assertThat(access.levelsVisibleTo(UUID.randomUUID(), s.pt.id)).isEmpty()
    }

    @Test
    fun `default project level follows the default level of the project`() {
        val s = Scenario()
        assertThat(projects.defaultProjectLevel(s.pt.id)).isEqualTo(s.project.securityLevelIds[0])
        projects.setDefaultLevel(s.pt.id, s.securityScheme.levelIds[2])
        assertThat(projects.defaultProjectLevel(s.pt.id)).isEqualTo(s.project.securityLevelIds[2])
        val missing = catchThrowableOfType(ProjectException::class.java) { projects.defaultProjectLevel(UUID.randomUUID()) }
        assertThat(missing.key to missing.status).isEqualTo("project.notFound" to 404)
    }

    @Test
    fun `project level maps the levels of the own scheme only`() {
        val s = Scenario()
        s.securityScheme.levelIds.forEachIndexed { rank, id ->
            assertThat(projects.projectLevel(s.pt.id, id)).isEqualTo(s.project.securityLevelIds[rank])
        }
        val other = data.securityScheme("other", listOf("x")).levelIds.single()
        listOf(other, s.project.securityLevelIds[0], UUID.randomUUID()).forEach { id ->
            assertThat(projects.projectLevel(s.pt.id, id)).isNull()
        }
        assertThat(projects.projectLevel(UUID.randomUUID(), s.securityScheme.levelIds[0])).isNull()
        val schemeLevelIds =
            s.project.securityLevelIds
                .zip(s.securityScheme.levelIds)
                .toMap()
        assertThat(projects.schemeLevelIds(s.pt.id)).isEqualTo(schemeLevelIds)
        assertThat(projects.schemeLevelIds(UUID.randomUUID())).isEmpty()
    }

    /** Zufällige Rollen, Freigaben, Gruppen und Projekte; je Projekt und Stufe ein Arbeitspaket. Liefert Benutzer und Projekte. */
    private fun randomWorld(seed: Long): Pair<List<UUID>, List<UUID>> {
        cleanDatabase()
        val r = SplittableRandom(seed)
        val type = data.type("task")
        val groups = List(1 + r.nextInt(4)) { data.group("g$it") }
        val users = List(1 + r.nextInt(4)) { data.user("u$it") }
        users.forEach { u -> groups.filter { r.nextInt(2) == 0 }.forEach { g -> data.groupMember(g, u) } }
        val roles = List(1 + r.nextInt(4)) { data.role("r$it") }
        val projectIds =
            List(1 + r.nextInt(3)) { i ->
                val grants = roles.associateWith { PermissionAction.entries.filter { r.nextInt(3) == 0 }.toSet() }
                val levels = List(1 + r.nextInt(4)) { "l$it" }
                val clearances = roles.filter { r.nextInt(3) > 0 }.associateWith { r.nextInt(levels.size) }
                val project = data.project("P$i", data.permissionScheme("p$i", grants), data.securityScheme("s$i", levels, clearances).id)
                roles.forEach { role -> groups.filter { r.nextInt(3) == 0 }.forEach { g -> data.member(project.id, role, g) } }
                project.securityLevelIds.forEach { data.workItem(project.id, type, it) }
                project.id
            }
        return users + UUID.randomUUID() to projectIds
    }

    @Test
    fun `cleared levels equal the access predicate for random worlds`() {
        var partial = 0
        repeat(150) { seed ->
            val (users, projectIds) = randomWorld(seed.toLong())
            for (user in users) {
                for (action in PermissionAction.entries) {
                    val predicate = AccessPredicate.workItem("w", Actor.human(user), action)
                    val expected =
                        jdbc
                            .sql("SELECT w.project_id, w.security_level_id FROM v_workitem_item_v1 w WHERE ${predicate.sql}")
                            .params(predicate.params)
                            .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, UUID::class.java) }
                            .list()
                            .groupBy({ it.first }, { it.second })
                    for (projectId in projectIds) {
                        val levels = expected[projectId].orEmpty().toSet()
                        assertThat(access.clearedLevels(Actor.human(user), projectId, action))
                            .describedAs("seed $seed, user $user, project $projectId, action ${action.key}")
                            .isEqualTo(levels)
                        if (levels.size > 1) partial++
                    }
                }
            }
        }
        // Ohne Benutzer mit mehreren Stufen bewiese der Vergleich nichts über die Freigabe.
        assertThat(partial).isGreaterThan(500)
    }
}
