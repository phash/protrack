package org.protrack.project.http

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.project.AgentLimit
import org.protrack.project.AgentLimitMode
import org.protrack.project.Membership
import org.protrack.project.NewProject
import org.protrack.project.PermissionAction.ADMINISTER
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.project.Projects
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod.DELETE
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import java.util.UUID

class ProjectApiIT : ApiTestBase() {
    @Autowired lateinit var projects: Projects

    /**
     * Projekt `PT` mit Rollen `manager` (ansehen, verwalten) und `viewer` (ansehen, bearbeiten); `mia` ist über die Gruppe
     * `managers` Projektverwalterin, `vic` über `viewers` nur Betrachter, `otto` hat keine Rolle, `root` ist Administrator
     * ohne Mitgliedschaft. Sichtbarkeitsschema mit zwei Stufen.
     */
    private inner class Setup {
        val manager = data.role("manager")
        val viewer = data.role("viewer")
        val scheme = data.permissionScheme("std", mapOf(manager to setOf(VIEW, ADMINISTER), viewer to setOf(VIEW, EDIT)))
        val security = data.securityScheme("std", listOf("public", "internal"))
        val project = projects.create(NewProject("PT", "ProTrack", "Europe/Berlin", scheme, security.id, null))
        val managers = data.group("managers")
        val viewers = data.group("viewers")

        init {
            active("root", isAdmin = true)
            data.groupMember(managers, active("mia").id)
            data.groupMember(viewers, active("vic").id)
            active("otto")
            data.member(project.id, manager, managers)
            data.member(project.id, viewer, viewers)
        }
    }

    @Test
    fun `foreign project looks like missing project`() {
        Setup()
        val otto = loggedIn("otto")

        val foreign = call(GET, "/api/v1/projects/PT", otto)
        val missing = call(GET, "/api/v1/projects/XX", otto)

        assertThat(foreign.status).isEqualTo(404)
        assertThat(foreign.key).isEqualTo("project.notFound")
        assertThat(missing.status).isEqualTo(404)
        assertThat(foreign.response.contentType).isEqualTo(missing.response.contentType)
        // Spring trägt den angefragten Pfad als `instance` ein; sonst sind die Antworten Zeichen für Zeichen gleich.
        assertThat(foreign.json.replace("/api/v1/projects/PT", "{path}")).isEqualTo(missing.json.replace("/api/v1/projects/XX", "{path}"))
        listOf("/api/v1/projects/PT/members", "/api/v1/projects/PT/agent-limit").forEach { path ->
            assertThat(call(GET, path, otto).key).`as`(path).isEqualTo("project.notFound")
        }
        val change = call(PUT, "/api/v1/projects/PT/agent-limit", otto, """{"mode":"read"}""")
        assertThat(change.status).isEqualTo(404)
        assertThat(change.key).isEqualTo("project.notFound")
        assertThat(call(GET, "/api/v1/projects", otto).json).isEqualTo("[]")
    }

    @Test
    fun `agent limit needs administer in the project or the admin flag`() {
        val s = Setup()
        val body = """{"mode":"read_write","actions":["view","edit"]}"""

        val viewer = call(PUT, "/api/v1/projects/PT/agent-limit", loggedIn("vic"), body)
        assertThat(viewer.status).isEqualTo(403)
        assertThat(viewer.key).isEqualTo("auth.forbidden")
        assertThat(projects.agentLimit(s.project.id)).isEqualTo(AgentLimit(AgentLimitMode.OFF, null))

        val manager = call(PUT, "/api/v1/projects/PT/agent-limit", loggedIn("mia"), body)
        assertThat(manager.status).isEqualTo(200)
        assertThat(manager.json).isEqualTo("""{"mode":"read_write","actions":["view","edit"]}""")

        val admin = call(PUT, "/api/v1/projects/PT/agent-limit", loggedIn("root"), """{"mode":"read"}""")
        assertThat(admin.status).isEqualTo(200)
        assertThat(admin.json).isEqualTo("""{"mode":"read","actions":null}""")
        assertThat(projects.agentLimit(s.project.id)).isEqualTo(AgentLimit(AgentLimitMode.READ, null))
        assertThat(call(GET, "/api/v1/projects/PT/agent-limit", loggedIn("vic")).json).isEqualTo("""{"mode":"read","actions":null}""")
    }

    @Test
    fun `blocked action in the agent limit is 400`() {
        Setup()
        val mia = loggedIn("mia")

        val blocked = call(PUT, "/api/v1/projects/PT/agent-limit", mia, """{"mode":"read_write","actions":["approve"]}""")
        assertThat(blocked.status).isEqualTo(400)
        assertThat(blocked.key).isEqualTo("agentLimit.actionBlocked")

        val unknownMode = call(PUT, "/api/v1/projects/PT/agent-limit", mia, """{"mode":"always"}""")
        assertThat(unknownMode.status).isEqualTo(400)
        assertThat(unknownMode.key).isEqualTo("request.invalid")
        val unknownAction = call(PUT, "/api/v1/projects/PT/agent-limit", mia, """{"mode":"read_write","actions":["fly"]}""")
        assertThat(unknownAction.status).isEqualTo(400)
        assertThat(unknownAction.key).isEqualTo("request.invalid")
    }

    @Test
    fun `project list and detail carry canAdminister`() {
        Setup()
        val vic = call(GET, "/api/v1/projects", loggedIn("vic"))
        assertThat(vic.status).isEqualTo(200)
        assertThat(vic.json).contains("\"key\":\"PT\"").contains("\"canAdminister\":false")
        assertThat(call(GET, "/api/v1/projects/PT", loggedIn("mia")).json).contains("\"canAdminister\":true")
        val admin = call(GET, "/api/v1/projects/PT", loggedIn("root"))
        assertThat(admin.status).isEqualTo(200)
        assertThat(admin.json).contains("\"canAdminister\":true")
    }

    @Test
    fun `manager maintains members and default level, viewer may only read`() {
        val s = Setup()
        val newcomers = data.group("newcomers")
        val mia = loggedIn("mia")
        val vic = loggedIn("vic")
        val member = """{"roleId":"${s.viewer}","groupId":"$newcomers"}"""

        assertThat(call(POST, "/api/v1/projects/PT/members", vic, member).status).isEqualTo(403)
        assertThat(call(POST, "/api/v1/projects/PT/members", mia, member).status).isEqualTo(204)
        assertThat(projects.members(s.project.id)).contains(Membership(s.viewer, newcomers))
        val list = call(GET, "/api/v1/projects/PT/members", vic)
        assertThat(list.status).isEqualTo(200)
        assertThat(list.json).contains("{\"roleId\":\"${s.viewer}\",\"groupId\":\"$newcomers\"}")
        val unknownGroup = call(POST, "/api/v1/projects/PT/members", mia, """{"roleId":"${s.viewer}","groupId":"${UUID.randomUUID()}"}""")
        assertThat(unknownGroup.status).isEqualTo(404)
        assertThat(unknownGroup.key).isEqualTo("group.notFound")
        val removePath = "/api/v1/projects/PT/members?roleId=${s.viewer}&groupId=$newcomers"
        assertThat(call(DELETE, removePath, vic).status).isEqualTo(403)
        assertThat(call(DELETE, removePath, mia).status).isEqualTo(204)
        assertThat(projects.members(s.project.id)).doesNotContain(Membership(s.viewer, newcomers))
        assertThat(call(DELETE, "/api/v1/projects/PT/members?roleId=${s.viewer}", mia).key).isEqualTo("request.invalid")

        val internal = s.security.levelIds[1]
        assertThat(call(PUT, "/api/v1/projects/PT/default-level", vic, """{"levelId":"$internal"}""").status).isEqualTo(403)
        val level = call(PUT, "/api/v1/projects/PT/default-level", mia, """{"levelId":"$internal"}""")
        assertThat(level.status).isEqualTo(200)
        assertThat(level.field("defaultLevelId")).isEqualTo(internal.toString())
        val foreignLevel = call(PUT, "/api/v1/projects/PT/default-level", mia, """{"levelId":"${UUID.randomUUID()}"}""")
        assertThat(foreignLevel.key).isEqualTo("project.levelNotInScheme")
    }

    @Test
    fun `admin without membership uses all project paths`() {
        val s = Setup()
        val root = loggedIn("root")
        assertThat(call(GET, "/api/v1/projects/PT/members", root).status).isEqualTo(200)
        assertThat(call(POST, "/api/v1/projects/PT/members", root, """{"roleId":"${s.viewer}","groupId":"${s.managers}"}""").status)
            .isEqualTo(204)
        assertThat(call(PUT, "/api/v1/projects/PT/default-level", root, """{"levelId":"${s.security.levelIds[1]}"}""").status)
            .isEqualTo(200)
        val missing = call(GET, "/api/v1/projects/XX", root)
        assertThat(missing.status).isEqualTo(404)
        assertThat(missing.key).isEqualTo("project.notFound")
    }

    @Test
    fun `settings read paths for viewer, project administrator, outsider and admin`() {
        val s = Setup()
        data.role("unused")
        val vic = loggedIn("vic")
        val levels =
            """[{"id":"${s.security.levelIds[0]}","key":"public","name":"public","rank":0},""" +
                """{"id":"${s.security.levelIds[1]}","key":"internal","name":"internal","rank":1}]"""
        val roles = """[{"id":"${s.manager}","key":"manager","name":"manager"},{"id":"${s.viewer}","key":"viewer","name":"viewer"}]"""
        val groups =
            """[{"id":"${s.managers}","key":"managers","name":"managers"},""" +
                """{"id":"${s.viewers}","key":"viewers","name":"viewers"}]"""

        assertThat(call(GET, "/api/v1/projects/PT/security-levels", vic).json).isEqualTo(levels)
        assertThat(call(GET, "/api/v1/projects/PT/roles", vic).json).isEqualTo(roles)
        val viewerGroups = call(GET, "/api/v1/projects/PT/groups", vic)
        assertThat(viewerGroups.status).isEqualTo(403)
        assertThat(viewerGroups.key).isEqualTo("auth.forbidden")

        val managerGroups = call(GET, "/api/v1/projects/PT/groups", loggedIn("mia"))
        assertThat(managerGroups.status).isEqualTo(200)
        assertThat(managerGroups.json).isEqualTo(groups).doesNotContain("memberIds")

        val otto = loggedIn("otto")
        listOf("security-levels", "roles", "groups").forEach { sub ->
            val foreign = call(GET, "/api/v1/projects/PT/$sub", otto)
            val missing = call(GET, "/api/v1/projects/XX/$sub", otto)
            assertThat(foreign.status).`as`(sub).isEqualTo(404)
            assertThat(foreign.key).`as`(sub).isEqualTo("project.notFound")
            assertThat(foreign.json.replace("/api/v1/projects/PT/", "{path}"))
                .`as`(sub)
                .isEqualTo(missing.json.replace("/api/v1/projects/XX/", "{path}"))
        }

        val root = loggedIn("root")
        assertThat(call(GET, "/api/v1/projects/PT/security-levels", root).json).isEqualTo(levels)
        assertThat(call(GET, "/api/v1/projects/PT/roles", root).json).isEqualTo(roles)
        assertThat(call(GET, "/api/v1/projects/PT/groups", root).json).isEqualTo(groups)
    }
}
