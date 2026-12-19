package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.identity.Groups
import org.protrack.project.PermissionAction.ADMINISTER
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.query.KeysetPage
import org.protrack.query.WorkItemFilter
import org.protrack.query.WorkItemQueries
import org.protrack.query.WorkItemSort
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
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
            .list(userId, WorkItemFilter(), WorkItemSort.NUMBER_ASC, KeysetPage(200))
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

    @Test
    fun `visible projects need view`() {
        val s = Scenario()
        val (reader, readerGroup) = userInGroup("reader")
        val (editor, editorGroup) = userInGroup("editor")
        val (outsider, _) = userInGroup("outsider")
        projects.addMember(s.pt.id, Membership(s.reader, readerGroup))
        projects.addMember(s.pt.id, Membership(s.editor, editorGroup))
        val qq = data.projectWithLevels("QQ")
        assertThat(access.visibleProjects(reader)).containsExactly(s.pt)
        assertThat(access.visibleProjects(editor)).isEmpty()
        assertThat(access.visibleProjects(outsider)).isEmpty()
        assertThat(access.visibleProjects(UUID.randomUUID())).isEmpty()
        // Zwei Rollen über zwei Gruppen: das Projekt erscheint einmal.
        val second = data.group("reader-2")
        data.groupMember(second, reader)
        projects.addMember(s.pt.id, Membership(s.admin, second))
        assertThat(access.visibleProjects(reader)).containsExactly(s.pt)
        assertThat(access.visibleProjects(reader).map { it.id }).doesNotContain(qq.id)
    }

    @Test
    fun `removing membership or deleting group ends visibility`() {
        val s = Scenario()
        val (user, group) = userInGroup("reader")
        projects.addMember(s.pt.id, Membership(s.reader, group))
        assertThat(visibleTitles(user)).containsExactly("public", "internal")
        projects.removeMember(s.pt.id, Membership(s.reader, group))
        assertThat(visibleTitles(user)).isEmpty()
        assertThat(access.visibleProjects(user)).isEmpty()

        projects.addMember(s.pt.id, Membership(s.reader, group))
        assertThat(visibleTitles(user)).containsExactly("public", "internal")
        groups.delete(group)
        assertThat(visibleTitles(user)).isEmpty()
        assertThat(access.visibleProjects(user)).isEmpty()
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
        assertThat(access.visibleProjects(user)).isEmpty()
        assertThat(access.can(user, s.pt.id, VIEW)).isFalse()
    }

    @Test
    fun `switching to a scheme without rights for the role ends visibility`() {
        val s = Scenario()
        val (user, group) = userInGroup("reader")
        projects.addMember(s.pt.id, Membership(s.reader, group))
        assertThat(visibleTitles(user)).containsExactly("public", "internal")
        assertThat(access.visibleProjects(user)).containsExactly(s.pt)
        assertThat(access.can(user, s.pt.id, VIEW)).isTrue()
        // Im neuen Schema hat `reader` keine Aktion; die Mitgliedschaft bleibt bestehen.
        val withoutReader = data.permissionScheme("other", mapOf(s.admin to PermissionAction.entries.toSet()))
        projects.assignPermissionScheme(s.pt.id, withoutReader)
        assertThat(projects.members(s.pt.id)).contains(Membership(s.reader, group))
        assertThat(visibleTitles(user)).isEmpty()
        assertThat(access.visibleProjects(user)).isEmpty()
        assertThat(access.can(user, s.pt.id, VIEW)).isFalse()
    }

    @Test
    fun `can administer`() {
        val s = Scenario()
        val (admin, adminGroup) = userInGroup("admin")
        val (reader, readerGroup) = userInGroup("reader")
        val (outsider, _) = userInGroup("outsider")
        projects.addMember(s.pt.id, Membership(s.admin, adminGroup))
        projects.addMember(s.pt.id, Membership(s.reader, readerGroup))
        assertThat(access.can(admin, s.pt.id, ADMINISTER)).isTrue()
        assertThat(access.can(reader, s.pt.id, ADMINISTER)).isFalse()
        assertThat(access.can(reader, s.pt.id, VIEW)).isTrue()
        assertThat(access.can(outsider, s.pt.id, ADMINISTER)).isFalse()
        assertThat(access.can(admin, UUID.randomUUID(), ADMINISTER)).isFalse()
        val qq = data.projectWithLevels("QQ")
        assertThat(access.can(admin, qq.id, ADMINISTER)).isFalse()
    }
}
