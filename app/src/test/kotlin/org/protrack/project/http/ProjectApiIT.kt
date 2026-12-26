package org.protrack.project.http

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.project.AgentLimit
import org.protrack.project.AgentLimitMode
import org.protrack.project.Membership
import org.protrack.project.NewProject
import org.protrack.project.PermissionAction.ADMINISTER
import org.protrack.project.PermissionAction.DEPLOY_WORKFLOW
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.project.Projects
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod.DELETE
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import org.springframework.jdbc.core.JdbcTemplate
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
        val s = Setup()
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
        // Ändernde Pfade: für Außenstehende wie ein fehlendes Projekt, bevor Rumpf oder Rechte geprüft werden.
        val member = """{"roleId":"${s.viewer}","groupId":"${s.viewers}"}"""
        val changes =
            listOf(
                Triple(PUT, "agent-limit", """{"mode":"read"}"""),
                Triple(POST, "members", member),
                Triple(DELETE, "members?roleId=${s.viewer}&groupId=${s.viewers}", null),
                Triple(PUT, "default-level", """{"levelId":"${s.security.levelIds[1]}"}"""),
            )
        changes.forEach { (method, path, body) ->
            val foreignChange = call(method, "/api/v1/projects/PT/$path", otto, body)
            val missingChange = call(method, "/api/v1/projects/XX/$path", otto, body)
            assertThat(foreignChange.status).`as`("$method $path").isEqualTo(404)
            assertThat(foreignChange.key).`as`("$method $path").isEqualTo("project.notFound")
            assertThat(foreignChange.json.replace("/api/v1/projects/PT", "{path}"))
                .`as`("$method $path")
                .isEqualTo(missingChange.json.replace("/api/v1/projects/XX", "{path}"))
        }
        val unchanged = listOf(Membership(s.manager, s.managers), Membership(s.viewer, s.viewers))
        assertThat(projects.members(s.project.id)).containsExactlyInAnyOrderElementsOf(unchanged)
        assertThat(projects.findByKey("PT")!!.defaultLevelId).isEqualTo(s.project.defaultLevelId)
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

    /** Ein Schreibfehler in `actions` ließe sonst still jede Aktion zu. */
    @Test
    fun `a misspelt or repeated field in the agent limit changes nothing`() {
        val s = Setup()
        val mia = loggedIn("mia")
        val before = AgentLimit(AgentLimitMode.READ_WRITE, setOf(VIEW))
        projects.setAgentLimit(s.project.id, before)

        for (body in listOf(
            """{"mode":"read_write","action":["view"]}""",
            """{"mode":"read_write","actions":["view"],"Actions":null}""",
            """{"mode":"off","mode":"read_write"}""",
            """{"mode":"read_write","actions":["view"],"actions":null}""",
            """{"actions":["view"]}""",
            """{"mode":"read_write","actions":"view"}""",
        )) {
            val answer = call(PUT, "/api/v1/projects/PT/agent-limit", mia, body)
            assertThat(answer.status to answer.key).describedAs(body).isEqualTo(400 to "request.invalid")
            assertThat(projects.agentLimit(s.project.id)).describedAs(body).isEqualTo(before)
        }
        val without = call(PUT, "/api/v1/projects/PT/agent-limit", mia, """{"mode":"read_write"}""")
        assertThat(without.json).isEqualTo("""{"mode":"read_write","actions":null}""")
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

    /** Nur über eine Rolle, nie über das Admin-Kennzeichen, und nie ohne „ansehen“ (Spec S1-3 6.6). */
    @Test
    fun `project list and detail carry canDeployWorkflows`() {
        val s = Setup()
        val deployer = data.role("deployer")
        val blind = data.role("blind")
        for ((role, action) in listOf(deployer to "view", deployer to "deploy_workflow", blind to "deploy_workflow")) {
            jdbc
                .sql("INSERT INTO permission_scheme_grant (scheme_id, role_id, action) VALUES (?, ?, ?)")
                .params(s.scheme, role, action)
                .update()
        }

        fun member(
            login: String,
            role: UUID,
            isAdmin: Boolean,
        ) {
            val group = data.group("$login-g")
            data.groupMember(group, active(login, isAdmin).id)
            data.member(s.project.id, role, group)
        }
        member("dora", deployer, isAdmin = false)
        member("bob", deployer, isAdmin = true)
        member("carl", blind, isAdmin = true)
        val expected = mapOf("dora" to true, "bob" to true, "mia" to false, "vic" to false, "root" to false, "carl" to false)

        for ((login, can) in expected) {
            val cookie = loggedIn(login)
            val field = "\"canDeployWorkflows\":$can"
            assertThat(call(GET, "/api/v1/projects/PT", cookie).json).`as`(login).contains(field)
            val list = call(GET, "/api/v1/projects", cookie).json
            // Ohne „ansehen“ steht das Projekt nicht in der Liste, auch nicht für Administratoren.
            if (login in setOf("root", "carl")) assertThat(list).isEqualTo("[]") else assertThat(list).`as`(login).contains(field)
        }
        val body = """{"levelId":"${s.security.levelIds[1]}"}"""
        assertThat(call(PUT, "/api/v1/projects/PT/default-level", loggedIn("bob"), body).json).contains("\"canDeployWorkflows\":true")
        assertThat(call(PUT, "/api/v1/projects/PT/default-level", loggedIn("mia"), body).json).contains("\"canDeployWorkflows\":false")
    }

    /** SQL-Anweisungen, die [action] in diesem Thread über `JdbcTemplate` ausführt. */
    private fun statements(action: () -> Unit): Int {
        val logger = LoggerFactory.getLogger(JdbcTemplate::class.java) as Logger
        val level = logger.level
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.level = Level.DEBUG
        logger.isAdditive = false
        logger.addAppender(appender)
        try {
            action()
        } finally {
            logger.detachAppender(appender)
            logger.isAdditive = true
            logger.level = level
        }
        val thread = Thread.currentThread().name
        return appender.list.count { it.threadName == thread && it.formattedMessage.startsWith("Executing prepared SQL statement") }
    }

    @Test
    fun `each further project in the list costs one query per right`() {
        val s = Setup()
        val all = data.role("all")
        val scheme = data.permissionScheme("all", mapOf(all to setOf(VIEW, ADMINISTER, DEPLOY_WORKFLOW)))
        val group = data.group("all-g")
        for ((login, isAdmin) in listOf("dora" to false, "bob" to true)) data.groupMember(group, active(login, isAdmin).id)

        fun add(key: String) {
            val project = projects.create(NewProject(key, key, "Europe/Berlin", scheme, s.security.id, null))
            data.member(project.id, all, group)
        }
        val cookies = listOf("dora", "bob").map(::loggedIn)

        fun counts() =
            cookies.map { cookie ->
                statements { assertThat(call(GET, "/api/v1/projects", cookie).json).contains("\"canDeployWorkflows\":true") }
            }
        add("AA")
        val one = counts()
        listOf("BB", "CC", "DD").forEach(::add)
        val four = counts()

        assertThat(one).allMatch { it > 0 }
        // „Verwalten“ und „deployen“; für Administratoren steht „verwalten“ schon fest.
        assertThat(four.zip(one) { a, b -> a - b }).containsExactly(3 * 2, 3 * 1)
    }

    @Test
    fun `manager maintains and reads members and default level, viewer may not`() {
        val s = Setup()
        val newcomers = data.group("newcomers")
        val mia = loggedIn("mia")
        val vic = loggedIn("vic")
        val member = """{"roleId":"${s.viewer}","groupId":"$newcomers"}"""

        assertThat(call(POST, "/api/v1/projects/PT/members", vic, member).status).isEqualTo(403)
        assertThat(call(POST, "/api/v1/projects/PT/members", mia, member).status).isEqualTo(204)
        assertThat(projects.members(s.project.id)).contains(Membership(s.viewer, newcomers))
        // Mitglieder gehören zu den Einstellungen des Projektverwalters (Spec 7.7).
        val viewerList = call(GET, "/api/v1/projects/PT/members", vic)
        assertThat(viewerList.status).isEqualTo(403)
        assertThat(viewerList.key).isEqualTo("auth.forbidden")
        val list = call(GET, "/api/v1/projects/PT/members", mia)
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
