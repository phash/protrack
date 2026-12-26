package org.protrack.web

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.identity.http.PASSWORD
import org.protrack.identity.http.loginJson
import org.protrack.testsupport.ApiContract
import org.protrack.testsupport.OpenApiFile
import org.protrack.workflow.http.ADMIN
import org.protrack.workflow.http.PROJECT
import org.protrack.workflow.http.WorkflowApiTestBase
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.DELETE
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.PATCH
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

/**
 * Ruft jeden Endpunkt einmal mit Erfolg auf; [ApiContract] vergleicht dabei Anfrage und Antwort mit der Beschreibung. Wer einen Endpunkt
 * hinzufügt, ergänzt hier einen Aufruf.
 */
class OpenApiResponsesIT : WorkflowApiTestBase() {
    private lateinit var root: Cookie
    private lateinit var lea: Cookie

    private fun MvcResult.success(): MvcResult {
        assertThat(status).`as`("${request.requestURI} $json").isBetween(200, 299)
        return this
    }

    private fun admin(
        method: HttpMethod,
        path: String,
        body: String? = null,
        rev: Int? = null,
    ) = call(method, "$ADMIN$path", root, body, ifMatch = rev?.let { "\"$it\"" }).success()

    private fun member(
        method: HttpMethod,
        path: String,
        body: String? = null,
        rev: Int? = null,
    ) = call(method, "$PROJECT$path", lea, body, ifMatch = rev?.let { "\"$it\"" }).success()

    private val MvcResult.id: String get() = tree["id"].stringValue()

    @Test
    fun `every operation answers as described`() {
        val s = Setup()
        root = loggedIn("root")
        lea = s.lea
        data.agentLimit(s.project.id)
        val lead = "SELECT scheme_id, role_id, 'start_migration' FROM permission_scheme_grant WHERE action = 'administer'"
        jdbc.sql("INSERT INTO permission_scheme_grant (scheme_id, role_id, action) $lead").update()
        ApiContract.answered.clear()

        accounts(s)
        schemes()
        projects(s)
        for ((scope, send) in mapOf("global" to ::admin, "own" to ::member)) {
            typesAndFields(scope, send)
            workflows(scope, send)
        }
        tickets(s)
        tokens(s)
        session()

        assertThat(OpenApiFile.operations.map { it.id }).containsExactlyInAnyOrderElementsOf(ApiContract.answered)
    }

    private fun accounts(s: Setup) {
        val group = admin(POST, "/groups", """{"key":"new","name":"Neu"}""").id
        admin(PATCH, "/groups/$group", """{"name":"Neuer"}""")
        admin(PUT, "/groups/$group/members/${s.miaId}")
        admin(GET, "/groups")
        admin(DELETE, "/groups/$group/members/${s.miaId}")
        admin(DELETE, "/groups/$group")

        val user = admin(POST, "/users", """{"login":"new","displayName":"Neu","isAdmin":false}""").id
        val link = admin(POST, "/users/$user/password-links").field("url").substringAfterLast('/')
        val path = "/api/v1/password-links/$link"
        call(GET, path, lea).success()
        call(POST, path, lea, """{"password":"$PASSWORD"}""").success()
        admin(PATCH, "/users/$user", """{"displayName":"Neuer"}""")
        admin(GET, "/users")
        admin(GET, "/users/$user/tokens")
    }

    private fun schemes() {
        val role = admin(POST, "/roles", """{"key":"new","name":"Neu"}""").id
        admin(PATCH, "/roles/$role", """{"name":"Neuer"}""")
        admin(GET, "/roles")

        val permissions = admin(POST, "/permission-schemes", """{"key":"new","name":"Neu"}""").id
        admin(PATCH, "/permission-schemes/$permissions", """{"name":"Neuer"}""")
        admin(PUT, "/permission-schemes/$permissions/grants/$role", """{"actions":["view"]}""")
        admin(GET, "/permission-schemes")
        admin(DELETE, "/permission-schemes/$permissions")

        val body = """{"key":"new","name":"Neu","firstLevelKey":"first","firstLevelName":"A"}"""
        val security = admin(POST, "/security-schemes", body)
        val path = "/security-schemes/${security.id}"
        val first = security.tree["levels"][0]["id"].stringValue()
        admin(PATCH, path, """{"name":"Neuer"}""")
        admin(POST, "$path/levels", """{"key":"second","name":"B","afterLevelId":"$first"}""")
        val stored = admin(GET, "/security-schemes").tree.toList().single { it["key"].stringValue() == "new" }
        val level = stored["levels"][1]["id"].stringValue()
        admin(PATCH, "$path/levels/$level", """{"name":"C"}""")
        admin(PUT, "$path/clearances/$role", """{"levelId":"$level"}""")
        admin(PUT, "$path/clearances/$role", """{"levelId":null}""")
        admin(DELETE, "$path/levels/$level")
        admin(DELETE, path)
        admin(DELETE, "/roles/$role")
    }

    private fun projects(s: Setup) {
        val project = call(GET, PROJECT, root).success().tree
        val permissions = project["permissionSchemeId"].stringValue()
        val security = project["securitySchemeId"].stringValue()
        val schemes = """"permissionSchemeId":"$permissions","securitySchemeId":"$security""""
        admin(POST, "/projects", """{"key":"NEW","name":"Neu","timeZone":"Europe/Berlin",$schemes}""")
        admin(PATCH, "/projects/NEW", """{"name":"Neuer"}""")
        admin(PUT, "/projects/NEW/permission-scheme", """{"schemeId":"$permissions"}""")
        admin(PUT, "/projects/NEW/security-scheme", """{"schemeId":"$security","defaultLevelId":"${s.security.levelIds[0]}"}""")
        admin(GET, "/projects")

        call(GET, "/api/v1/projects", lea).success()
        val role = member(GET, "/roles").tree[0]["id"].stringValue()
        member(GET, "/groups")
        member(GET, "/security-levels")
        member(GET, "/members")
        val extra = data.group("extra")
        member(POST, "/members", """{"roleId":"$role","groupId":"$extra"}""")
        member(DELETE, "/members?roleId=$role&groupId=$extra")
        member(PUT, "/agent-limit", """{"mode":"read_write","actions":null}""")
        member(GET, "/agent-limit")
        member(PUT, "/default-level", """{"levelId":"${s.security.levelIds[0]}"}""")
    }

    /** Dieselben Aufrufe gibt es für globale Typen und Felder und für die eines Projekts. */
    private fun typesAndFields(
        scope: String,
        send: (HttpMethod, String, String?, Int?) -> MvcResult,
    ) {
        val fields = """"name":"Neu","icon":"story","capabilities":[],"parentTypeIds":[],"mayBeRoot":true"""
        val type = send(POST, "/work-item-types", """{"key":"$scope-type",$fields}""", null).id
        send(PATCH, "/work-item-types/$type", "{$fields}", null)
        send(GET, "/work-item-types", null, null)

        val newField = """{"key":"$scope-field","name":"Feld","dataType":"text","validation":{"maxLength":20}}"""
        val field = send(POST, "/fields", newField, null).id
        send(PATCH, "/fields/$field", """{"name":"Feld","validation":null}""", 1)
        send(GET, "/fields/$field", null, null)
        send(GET, "/fields", null, null)
        send(PUT, "/work-item-types/$type/fields/$field", """{"required":false,"defaultValue":"A","position":0}""", null)
        send(GET, "/work-item-types/$type/fields", null, null)
        val wish = """"target":"select","createMissingOptions":true"""
        send(POST, "/fields/$field/migration/dry-run", "{$wish}", null)
        val run = """{$wish,"onImpossible":"abort","expectedImpossible":0,"expectedClearedDefaults":0}"""
        send(POST, "/fields/$field/migration", run, 2)
        val option = send(GET, "/fields/$field", null, null).tree["options"][0]["id"].stringValue()
        val options = """{"options":[{"id":"$option","name":"A","archived":false},{"name":"B","archived":true}]}"""
        send(PUT, "/fields/$field/options", options, 3)
        send(DELETE, "/work-item-types/$type/fields/$field", null, null)
        send(DELETE, "/fields/$field", null, null)
        send(DELETE, "/work-item-types/$type", null, null)
    }

    private fun workflows(
        scope: String,
        send: (HttpMethod, String, String?, Int?) -> MvcResult,
    ) {
        val type = data.type("$scope-flow")
        val workflow = send(POST, "/workflows", draft("$scope-flow"), null).id
        send(PUT, "/workflows/$workflow", draft("$scope-flow", name = "Neuer"), 1)
        send(GET, "/workflows/$workflow", null, null)
        send(GET, "/workflows", null, null)
        send(PUT, "/workflow-bindings/$type", """{"definitionId":"$workflow"}""", null)
        send(GET, "/workflow-bindings", null, null)
        send(DELETE, "/workflow-bindings/$type", null, null)
        send(GET, "/workflow-statuses", null, null)
        send(GET, "/workflow-templates", null, null)
        if (scope == "own") send(GET, "/workflow-roles", null, null)
        send(DELETE, "/workflows/$workflow", null, null)
    }

    private fun tickets(s: Setup) {
        val epic = s.ticket()
        val other = s.ticket()
        val story = s.ticket(s.story, epic)
        val path = "/work-items/$story"
        member(PATCH, path, """{"title":"Neu","description":"*x*","priority":2}""", 1)
        member(PUT, "$path/parent", """{"parentNumber":$other}""", 2)
        member(PUT, "/work-items/$epic/security-level", """{"levelId":"${s.security.levelIds[1]}"}""", 1)
        member(GET, path)
        member(GET, "/work-items")
        member(GET, "/work-items/$other/children")
        val comment = member(POST, "$path/comments", """{"body":"a"}""").id
        member(PATCH, "$path/comments/$comment", """{"body":"b"}""", 1)
        member(GET, "$path/comments")
        member(DELETE, "$path/comments/$comment", rev = 2)
        member(GET, "$path/comments")
        member(GET, "$path/activity")

        var state = member(GET, "$path/workflow").tree
        repeat(2) {
            val steps = state["transitions"].toList()
            val step = steps.find { it["to"]["isEnd"].booleanValue() } ?: steps.first()
            if (!state["status"]["isEnd"].booleanValue()) {
                val body = """{"transition":"${step["key"].stringValue()}"}"""
                state = member(POST, "$path/workflow/transitions", body, state["revision"].intValue()).tree
            }
        }
        member(POST, "$path/workflow/reopen", "{}", state["revision"].intValue())

        val search =
            """{"where":{"and":[{"field":"number","op":"in","value":[$epic,$story]},{"not":{"field":"owner","op":"notEmpty"}},
            {"or":[{"field":"changed","op":"matches","value":{"by":"human","from":"2020-01-01T00:00:00Z"}}]}]},
            "sort":[{"field":"number","direction":"desc"}],"limit":1,"count":true}"""
        for (base in listOf(PROJECT, "/api/v1")) {
            call(POST, "$base/work-items/query", lea, search).success()
            call(GET, "$base/work-items/query-fields", lea).success()
            call(GET, "$base/work-items/query-people?text=l", lea).success()
        }
    }

    private fun tokens(s: Setup) {
        val body = """{"name":"T","projectIds":["${s.project.id}"],"actions":["view"],"validDays":7}"""
        val created = call(POST, "/api/v1/tokens", lea, body).success().tree
        val id = created["token"]["id"].stringValue()
        val bearer = "Bearer " + created["secret"].stringValue()
        for (path in listOf("/me", "/openapi.json", "/projects/PT")) {
            mvc.perform(get("/api/v1$path").header("Authorization", bearer)).andReturn().success()
        }
        member(GET, "/tokens")
        member(PUT, "/tokens/$id/block")
        member(DELETE, "/tokens/$id/block")
        call(GET, "/api/v1/tokens", lea).success()
        call(DELETE, "/api/v1/tokens/$id", lea).success()
        admin(DELETE, "/tokens/${data.token(s.miaId)}")
    }

    private fun session() {
        call(POST, "/api/v1/session", lea, loginJson("mia", PASSWORD)).success()
        val mia = loggedIn("mia")
        call(GET, "/api/v1/session", mia).success()
        val body = """{"oldPassword":"$PASSWORD","newPassword":"$PASSWORD+","revokeTokens":true}"""
        call(PUT, "/api/v1/session/password", mia, body).success()
        call(DELETE, "/api/v1/session", loggedIn("vic")).success()
    }
}
