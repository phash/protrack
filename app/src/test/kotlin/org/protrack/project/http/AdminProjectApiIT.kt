package org.protrack.project.http

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.project.AgentLimitMode
import org.protrack.project.NewProject
import org.protrack.project.PermissionSchemes
import org.protrack.project.Projects
import org.protrack.project.Roles
import org.protrack.project.SecuritySchemes
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod.DELETE
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.PATCH
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import java.util.UUID

class AdminProjectApiIT : ApiTestBase() {
    @Autowired lateinit var roles: Roles

    @Autowired lateinit var permissionSchemes: PermissionSchemes

    @Autowired lateinit var securitySchemes: SecuritySchemes

    @Autowired lateinit var projects: Projects

    @Test
    fun `non admin gets 403 on admin paths`() {
        active("ada")
        val ada = loggedIn("ada")
        listOf(
            "/api/v1/admin/projects",
            "/api/v1/admin/roles",
            "/api/v1/admin/permission-schemes",
            "/api/v1/admin/security-schemes",
        ).forEach { path ->
            val result = call(GET, path, ada)
            assertThat(result.status).`as`(path).isEqualTo(403)
            assertThat(result.key).`as`(path).isEqualTo("auth.forbidden")
        }
        assertThat(call(POST, "/api/v1/admin/roles", ada, """{"key":"dev","name":"Dev"}""").status).isEqualTo(403)
        assertThat(roles.list()).isEmpty()
    }

    @Test
    fun `missing csrf token on create role is 403`() {
        active("root", isAdmin = true)
        val admin = loggedIn("root")

        val result = call(POST, "/api/v1/admin/roles", admin, """{"key":"dev","name":"Dev"}""", csrf = false)

        assertThat(result.status).isEqualTo(403)
        assertThat(roles.list()).isEmpty()
    }

    @Test
    fun `admin walks through roles, schemes and project with lead who then administers it`() {
        active("root", isAdmin = true)
        val admin = loggedIn("root")
        val lea = active("lea")
        val team = data.group("team")
        data.groupMember(team, lea.id)

        val role = call(POST, "/api/v1/admin/roles", admin, """{"key":"lead","name":"Leitung"}""")
        assertThat(role.status).isEqualTo(201)
        val roleId = role.field("id")
        assertThat(role.json).contains("\"key\":\"lead\"").contains("\"name\":\"Leitung\"")

        val scheme = call(POST, "/api/v1/admin/permission-schemes", admin, """{"key":"std","name":"Standard"}""")
        assertThat(scheme.status).isEqualTo(201)
        val schemeId = scheme.field("id")
        assertThat(scheme.field("agentLimitDefault")).isEqualTo("off")
        val grants = call(PUT, "/api/v1/admin/permission-schemes/$schemeId/grants/$roleId", admin, """{"actions":["view","administer"]}""")
        assertThat(grants.status).isEqualTo(200)
        assertThat(grants.json).contains("\"grants\":{\"$roleId\":[\"view\",\"administer\"]}")
        val updated = call(PATCH, "/api/v1/admin/permission-schemes/$schemeId", admin, """{"agentLimitDefault":"read"}""")
        assertThat(updated.status).isEqualTo(200)
        assertThat(updated.field("agentLimitDefault")).isEqualTo("read")
        assertThat(updated.field("name")).isEqualTo("Standard")

        val security =
            call(
                POST,
                "/api/v1/admin/security-schemes",
                admin,
                """{"key":"std","name":"Standard","firstLevelKey":"public","firstLevelName":"Öffentlich"}""",
            )
        assertThat(security.status).isEqualTo(201)
        val securityId = security.field("id")
        val publicLevel =
            securitySchemes
                .find(UUID.fromString(securityId))!!
                .levels
                .single()
                .id
        val withLevel =
            call(
                POST,
                "/api/v1/admin/security-schemes/$securityId/levels",
                admin,
                """{"key":"secret","name":"Geheim","afterLevelId":"$publicLevel"}""",
            )
        assertThat(withLevel.status).isEqualTo(201)
        val secretLevel = securitySchemes.find(UUID.fromString(securityId))!!.levels.single { it.key == "secret" }
        assertThat(secretLevel.rank).isEqualTo(1)
        val clearance =
            call(PUT, "/api/v1/admin/security-schemes/$securityId/clearances/$roleId", admin, """{"levelId":"${secretLevel.id}"}""")
        assertThat(clearance.status).isEqualTo(200)
        assertThat(clearance.json).contains("\"clearances\":{\"$roleId\":\"${secretLevel.id}\"}")

        val project =
            call(
                POST,
                "/api/v1/admin/projects",
                admin,
                """
                {"key":"PT","name":"ProTrack","timeZone":"Europe/Berlin","permissionSchemeId":"$schemeId",
                 "securitySchemeId":"$securityId","lead":{"roleId":"$roleId","groupId":"$team"}}
                """.trimIndent(),
            )
        assertThat(project.status).isEqualTo(201)
        assertThat(project.field("key")).isEqualTo("PT")
        assertThat(project.field("defaultLevelId")).isEqualTo(publicLevel.toString())
        assertThat(call(GET, "/api/v1/admin/projects", admin).json).contains("\"key\":\"PT\"")

        val leaSession = loggedIn("lea")
        val visible = call(GET, "/api/v1/projects", leaSession)
        assertThat(visible.status).isEqualTo(200)
        assertThat(visible.json).contains("\"key\":\"PT\"").contains("\"canAdminister\":true")
        assertThat(call(GET, "/api/v1/projects/PT/agent-limit", leaSession).field("mode")).isEqualTo("read")
    }

    @Test
    fun `admin edits project and assigns schemes`() {
        active("root", isAdmin = true)
        val admin = loggedIn("root")
        val ps = data.permissionScheme("std", emptyMap())
        val ss = data.securityScheme("std", listOf("public"))
        data.project("PT", ps, ss.id)
        val otherPs = data.permissionScheme("other", emptyMap())
        val otherSs = data.securityScheme("other", listOf("open", "closed"))

        val renamed = call(PATCH, "/api/v1/admin/projects/PT", admin, """{"name":"Neu","timeZone":"UTC"}""")
        assertThat(renamed.status).isEqualTo(200)
        assertThat(projects.findByKey("PT")!!.name).isEqualTo("Neu")
        assertThat(projects.findByKey("PT")!!.timeZone).isEqualTo("UTC")
        assertThat(call(PATCH, "/api/v1/admin/projects/PT", admin, """{"timeZone":"Mars/Base"}""").key)
            .isEqualTo("project.timeZoneInvalid")

        assertThat(call(PUT, "/api/v1/admin/projects/PT/permission-scheme", admin, """{"schemeId":"$otherPs"}""").status).isEqualTo(200)
        assertThat(projects.findByKey("PT")!!.permissionSchemeId).isEqualTo(otherPs)
        val assigned =
            call(
                PUT,
                "/api/v1/admin/projects/PT/security-scheme",
                admin,
                """{"schemeId":"${otherSs.id}","defaultLevelId":"${otherSs.levelIds[1]}"}""",
            )
        assertThat(assigned.status).isEqualTo(200)
        assertThat(projects.findByKey("PT")!!.defaultLevelId).isEqualTo(otherSs.levelIds[1])

        val missing = call(PATCH, "/api/v1/admin/projects/XX", admin, """{"name":"x"}""")
        assertThat(missing.status).isEqualTo(404)
        assertThat(missing.key).isEqualTo("project.notFound")
    }

    @Test
    fun `domain errors arrive as problem json with key and status`() {
        active("root", isAdmin = true)
        val admin = loggedIn("root")
        call(POST, "/api/v1/admin/roles", admin, """{"key":"dev","name":"Dev"}""")

        val taken = call(POST, "/api/v1/admin/roles", admin, """{"key":"dev","name":"Dev"}""")
        assertThat(taken.status).isEqualTo(409)
        assertThat(taken.key).isEqualTo("role.keyTaken")
        assertThat(taken.response.contentType).startsWith("application/problem+json")
        val unknown = call(DELETE, "/api/v1/admin/roles/${UUID.randomUUID()}", admin)
        assertThat(unknown.status).isEqualTo(404)
        assertThat(unknown.key).isEqualTo("role.notFound")
        val badKey = call(POST, "/api/v1/admin/projects", admin, projectJson("pt", UUID.randomUUID(), UUID.randomUUID()))
        assertThat(badKey.status).isEqualTo(400)
        assertThat(badKey.key).isEqualTo("project.keyInvalid")
    }

    @Test
    fun `blank names are rejected as invalid request`() {
        active("root", isAdmin = true)
        val admin = loggedIn("root")
        val role = roles.create("dev", "Dev")
        val ps = permissionSchemes.create("std", "Standard")
        val ss = securitySchemes.create("std", "Standard", "public", "Öffentlich")
        projects.create(NewProject("PT", "ProTrack", "UTC", ps.id, ss.id, null))
        val level = ss.levels.single().id

        val requests =
            listOf(
                Triple(POST, "/api/v1/admin/roles", """{"key":"qa","name":"  "}"""),
                Triple(PATCH, "/api/v1/admin/roles/${role.id}", """{"name":""}"""),
                Triple(POST, "/api/v1/admin/permission-schemes", """{"key":"x","name":" "}"""),
                Triple(PATCH, "/api/v1/admin/permission-schemes/${ps.id}", """{"name":" "}"""),
                Triple(
                    POST,
                    "/api/v1/admin/security-schemes",
                    """{"key":"x","name":" ","firstLevelKey":"a","firstLevelName":"A"}""",
                ),
                Triple(
                    POST,
                    "/api/v1/admin/security-schemes",
                    """{"key":"x","name":"X","firstLevelKey":"a","firstLevelName":" "}""",
                ),
                Triple(PATCH, "/api/v1/admin/security-schemes/${ss.id}", """{"name":" "}"""),
                Triple(POST, "/api/v1/admin/security-schemes/${ss.id}/levels", """{"key":"b","name":" ","afterLevelId":"$level"}"""),
                Triple(PATCH, "/api/v1/admin/security-schemes/${ss.id}/levels/$level", """{"name":" "}"""),
                Triple(POST, "/api/v1/admin/projects", projectJson("QQ", ps.id, ss.id, name = " ")),
                Triple(PATCH, "/api/v1/admin/projects/PT", """{"name":" "}"""),
            )
        requests.forEach { (method, path, body) ->
            val result = call(method, path, admin, body)
            assertThat(result.status).`as`("$method $path $body").isEqualTo(400)
            assertThat(result.key).`as`("$method $path $body").isEqualTo("request.invalid")
        }
        assertThat(roles.list().map { it.name }).containsExactly("Dev")
        assertThat(projects.findByKey("PT")!!.name).isEqualTo("ProTrack")
    }

    /** Sonst antwortete der Server 200, und die weitere Vorgabe gälte fort. */
    @Test
    fun `a misspelt field does not leave the agent limit of a scheme or grants wider than asked`() {
        active("root", isAdmin = true)
        val admin = loggedIn("root")
        val role = roles.create("dev", "Dev")
        val ps = permissionSchemes.create("std", "Standard")
        val before = permissionSchemes.update(ps.id, "Standard", AgentLimitMode.READ_WRITE)
        val path = "/api/v1/admin/permission-schemes/${ps.id}"

        for ((target, body) in listOf(
            path to """{"agentlimitDefault":"off"}""",
            path to """{"name":"Neu","agentLimit":"off"}""",
            path to """{"agentLimitDefault":"off","agentLimitDefault":"read"}""",
            "$path/grants/${role.id}" to """{"action":["view"]}""",
        )) {
            val answer = call(if (target == path) PATCH else PUT, target, admin, body)
            assertThat(answer.status to answer.key).describedAs(body).isEqualTo(400 to "request.invalid")
            assertThat(permissionSchemes.find(ps.id)).describedAs(body).isEqualTo(before)
        }
    }

    /** Sonst löschte ein Schreibfehler die Freigabe, oder der Server antwortete 200 und änderte nichts. */
    @Test
    fun `a misspelt or repeated field changes neither clearances nor projects`() {
        active("root", isAdmin = true)
        val admin = loggedIn("root")
        val role = roles.create("dev", "Dev")
        val ps = permissionSchemes.create("std", "Standard")
        val ss = securitySchemes.create("std", "Standard", "public", "Öffentlich")
        val level = ss.levels.single().id
        val scheme = securitySchemes.setClearance(ss.id, role.id, level)
        val project = projects.create(NewProject("PT", "ProTrack", "UTC", ps.id, ss.id, null))
        val clearance = "/api/v1/admin/security-schemes/${ss.id}/clearances/${role.id}"
        val create = projectJson("QQ", ps.id, ss.id).removeSuffix("}")
        val lead = """{"roleId":"${role.id}","groupId":"${data.group("team")}"}"""

        for ((method, path, body) in listOf(
            Triple(PUT, clearance, "{}"),
            Triple(PUT, clearance, """{"levelid":"$level"}"""),
            Triple(PUT, clearance, """{"levelId":null,"reason":"x"}"""),
            Triple(PUT, clearance, """{"levelId":"$level","levelId":null}"""),
            Triple(PATCH, "/api/v1/admin/projects/PT", """{"timezone":"Europe/Berlin"}"""),
            Triple(PATCH, "/api/v1/admin/projects/PT", """{"name":"Neu","key":"NEU"}"""),
            Triple(PATCH, "/api/v1/admin/projects/PT", """{"name":"Neu","name":"Neuer"}"""),
            Triple(POST, "/api/v1/admin/projects", """$create,"Lead":$lead}"""),
            Triple(POST, "/api/v1/admin/projects", """$create,"name":"Zwei"}"""),
            Triple(POST, "/api/v1/admin/projects", """$create,"lead":{"roleId":"${role.id}"}}"""),
            Triple(POST, "/api/v1/admin/projects", """$create,"lead":${lead.removeSuffix("}")},"isLead":true}}"""),
        )) {
            val answer = call(method, path, admin, body)
            assertThat(answer.status to answer.key).describedAs(body).isEqualTo(400 to "request.invalid")
            assertThat(securitySchemes.find(ss.id)).describedAs(body).isEqualTo(scheme)
            assertThat(projects.list()).describedAs(body).containsExactly(project)
        }

        for (body in listOf("{}", """{"name":null,"timeZone":null}""")) {
            assertThat(call(PATCH, "/api/v1/admin/projects/PT", admin, body).status).describedAs(body).isEqualTo(200)
            assertThat(projects.list()).describedAs(body).containsExactly(project)
        }
        assertThat(call(POST, "/api/v1/admin/projects", admin, """$create,"lead":null}""").status).isEqualTo(201)
    }

    @Test
    fun `unknown action or mode is an invalid request`() {
        active("root", isAdmin = true)
        val admin = loggedIn("root")
        val role = roles.create("dev", "Dev")
        val ps = permissionSchemes.create("std", "Standard")

        val action = call(PUT, "/api/v1/admin/permission-schemes/${ps.id}/grants/${role.id}", admin, """{"actions":["VIEW"]}""")
        assertThat(action.status).isEqualTo(400)
        assertThat(action.key).isEqualTo("request.invalid")
        val mode = call(PATCH, "/api/v1/admin/permission-schemes/${ps.id}", admin, """{"agentLimitDefault":"always"}""")
        assertThat(mode.status).isEqualTo(400)
        assertThat(mode.key).isEqualTo("request.invalid")
        assertThat(permissionSchemes.find(ps.id)!!.grants).isEmpty()
        val missingField = call(POST, "/api/v1/admin/roles", admin, """{"key":"qa"}""")
        assertThat(missingField.status).isEqualTo(400)
        assertThat(missingField.key).isEqualTo("request.invalid")
    }

    @Test
    fun `admin deletes role, schemes and level and clears clearance`() {
        active("root", isAdmin = true)
        val admin = loggedIn("root")
        val role = roles.create("dev", "Dev")
        val ps = permissionSchemes.create("std", "Standard")
        val ss = securitySchemes.create("std", "Standard", "public", "Öffentlich")
        val withLevel = securitySchemes.addLevel(ss.id, "secret", "Geheim", ss.levels.single().id)
        val secret = withLevel.levels.single { it.key == "secret" }.id
        securitySchemes.setClearance(ss.id, role.id, secret)

        assertThat(call(PATCH, "/api/v1/admin/roles/${role.id}", admin, """{"name":"Entwicklung"}""").field("name"))
            .isEqualTo("Entwicklung")
        assertThat(call(PUT, "/api/v1/admin/security-schemes/${ss.id}/clearances/${role.id}", admin, """{"levelId":null}""").status)
            .isEqualTo(200)
        assertThat(securitySchemes.find(ss.id)!!.clearances).isEmpty()
        assertThat(call(PATCH, "/api/v1/admin/security-schemes/${ss.id}/levels/$secret", admin, """{"name":"Streng"}""").json)
            .contains("\"name\":\"Streng\"")
        assertThat(call(DELETE, "/api/v1/admin/security-schemes/${ss.id}/levels/$secret", admin).status).isEqualTo(200)
        assertThat(securitySchemes.find(ss.id)!!.levels).hasSize(1)
        assertThat(call(DELETE, "/api/v1/admin/security-schemes/${ss.id}", admin).status).isEqualTo(204)
        assertThat(call(DELETE, "/api/v1/admin/permission-schemes/${ps.id}", admin).status).isEqualTo(204)
        assertThat(call(DELETE, "/api/v1/admin/roles/${role.id}", admin).status).isEqualTo(204)
        assertThat(securitySchemes.list()).isEmpty()
        assertThat(permissionSchemes.list()).isEmpty()
        assertThat(roles.list()).isEmpty()
    }

    private fun projectJson(
        key: String,
        permissionSchemeId: UUID,
        securitySchemeId: UUID,
        name: String = "Projekt",
    ) = """{"key":"$key","name":"$name","timeZone":"UTC",""" +
        """"permissionSchemeId":"$permissionSchemeId","securitySchemeId":"$securitySchemeId"}"""
}
