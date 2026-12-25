package org.protrack.workitem.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.workitem.WorkItemTypes
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.DELETE
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.PATCH
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import java.util.UUID

private const val GLOBAL = "/api/v1/admin/work-item-types"
private const val TYPES = "/api/v1/projects/PT/work-item-types"

class WorkItemTypeApiIT : WorkItemApiTestBase() {
    @Autowired lateinit var types: WorkItemTypes

    /** Körper mit allen Pflichtfeldern; [key] null lässt den Schlüssel weg (Ändern). */
    private fun body(
        key: String? = "risk",
        name: String = "Risiko",
        icon: String = "shield",
        capabilities: String = "[]",
        parents: String = "[]",
        mayBeRoot: String = "true",
    ) = (key?.let { "{\"key\":\"$it\"," } ?: "{") +
        """"name":"$name","icon":"$icon","capabilities":$capabilities,"parentTypeIds":$parents,"mayBeRoot":$mayBeRoot}"""

    @Test
    fun `an administrator maintains global types`() {
        val s = Setup()
        val root = loggedIn("root")

        val draft = body(name = " Risiko ", capabilities = """["sprintable","container"]""", parents = """["${s.epic}"]""")
        val created = call(POST, GLOBAL, root, draft)
        assertThat(created.status).isEqualTo(201)
        val id = created.field("id")
        assertThat(created.json).isEqualTo(
            """{"id":"$id","key":"risk","name":"Risiko","icon":"shield","projectId":null,"isFixed":false,"mayBeRoot":true,""" +
                """"capabilities":["container","sprintable"],"parentTypeIds":["${s.epic}"],"inUse":false}""",
        )
        val own = data.type("own", projectId = s.project.id)

        val list = get(GLOBAL, root)
        assertThat(list.status).isEqualTo(200)
        assertThat(list.tree.values().map { it["key"].stringValue() }).containsExactly("epic", "risk", "story", "subtask")

        val changed = call(PATCH, "$GLOBAL/$id", root, body(key = null, name = "Gefahr", mayBeRoot = "false"))
        assertThat(changed.status).isEqualTo(200)
        assertThat(changed.json).isEqualTo(
            """{"id":"$id","key":"risk","name":"Gefahr","icon":"shield","projectId":null,"isFixed":false,"mayBeRoot":false,""" +
                """"capabilities":[],"parentTypeIds":[],"inUse":false}""",
        )
        val foreign = call(DELETE, "$GLOBAL/$own", root)
        assertThat(foreign.status to foreign.key).isEqualTo(404 to "type.notFound")
        assertThat(call(DELETE, "$GLOBAL/$id", root).status).isEqualTo(204)
        assertThat(types.global().map { it.key }).doesNotContain("risk")

        listOf(s.lea, s.mia).forEach { cookie ->
            assertThat(get(GLOBAL, cookie).status).isEqualTo(403)
            assertThat(call(POST, GLOBAL, cookie, body()).status).isEqualTo(403)
            assertThat(call(PATCH, "$GLOBAL/${s.epic}", cookie, body(key = null)).status).isEqualTo(403)
            assertThat(call(DELETE, "$GLOBAL/${s.epic}", cookie).status).isEqualTo(403)
        }
    }

    @Test
    fun `project types need administer or the admin flag, reading needs view`() {
        val s = Setup()
        val created = call(POST, TYPES, s.lea, body(key = "lea", parents = """["${s.epic}"]"""))
        assertThat(created.status).isEqualTo(201)
        val id = created.field("id")
        assertThat(created.field("projectId")).isEqualTo("${s.project.id}")
        assertThat(call(POST, TYPES, loggedIn("root"), body(key = "root")).status).isEqualTo(201)
        assertThat(get(TYPES, loggedIn("root")).status).isEqualTo(200)

        listOf(s.mia, loggedIn("vic")).forEach { cookie ->
            val keys = get(TYPES, cookie).tree.values().map { it["key"].stringValue() }
            assertThat(keys).containsExactly("epic", "lea", "root", "story", "subtask")
            listOf(
                call(POST, TYPES, cookie, body()),
                call(PATCH, "$TYPES/$id", cookie, body(key = null)),
                call(DELETE, "$TYPES/$id", cookie),
            ).forEach { assertThat(it.status to it.key).isEqualTo(403 to "auth.forbidden") }
        }
        // Globale Typen sind über den Projektpfad nur lesbar.
        val global = call(DELETE, "$TYPES/${s.epic}", s.lea)
        assertThat(global.status to global.key).isEqualTo(404 to "type.notFound")
        assertThat(call(DELETE, "$TYPES/$id", s.lea).status).isEqualTo(204)
        assertThat(call(POST, TYPES, s.lea, body(), csrf = false).status).isEqualTo(403)
    }

    @Test
    fun `an invisible ticket does not show in the types, only who manages them learns whether they are used`() {
        val s = Setup()
        val own = call(POST, TYPES, s.lea, body(key = "own"))
        assertThat(own.tree["inUse"].booleanValue()).isFalse()
        val id = own.field("id")
        val vic = loggedIn("vic")
        val root = loggedIn("root")

        fun inUse(
            path: String,
            cookie: Cookie,
        ) = get(path, cookie).tree.values().associate { type ->
            type["key"].stringValue() to type["inUse"].let { if (it.isNull) null else it.booleanValue() }
        }

        /** Alles, was ein Aufrufer mit „ansehen“, aber ohne „verwalten“ über Typen erfährt. */
        fun seen() =
            listOf(s.mia, vic).flatMap { cookie ->
                listOf(
                    get(TYPES, cookie),
                    call(PATCH, "$TYPES/$id", cookie, body(key = null)),
                    call(DELETE, "$TYPES/$id", cookie),
                    call(DELETE, "$TYPES/${s.epic}", cookie),
                    call(POST, TYPES, cookie, body(key = "own")),
                ).map { it.status to it.json }
            }
        val before = seen()
        val internal = s.project.securityLevelIds[1]
        data.workItem(s.project.id, UUID.fromString(id), internal)
        data.workItem(s.project.id, s.epic, internal)

        assertThat(seen()).isEqualTo(before)
        val unknown = mapOf("epic" to null, "own" to null, "story" to null, "subtask" to null)
        assertThat(inUse(TYPES, s.mia)).isEqualTo(unknown)
        // Bei globalen Typen verriete das Feld auch einem Verwalter Tickets anderer Projekte.
        listOf(s.lea, root).forEach { assertThat(inUse(TYPES, it)).isEqualTo(unknown + ("own" to true)) }
        assertThat(inUse(GLOBAL, root)).isEqualTo(mapOf("epic" to true, "story" to false, "subtask" to false))
        assertThat(call(PATCH, "$TYPES/$id", s.lea, body(key = null)).tree["inUse"].booleanValue()).isTrue()
    }

    @Test
    fun `a type of another project and an invisible project answer like missing ones`() {
        val s = Setup()
        val other = data.projectWithLevels("QQ")
        val foreign = data.type("foreign", projectId = other.id)
        assertThat(get(TYPES, s.lea).json).doesNotContain("foreign")
        listOf<Pair<HttpMethod, String?>>(PATCH to body(key = null), DELETE to null).forEach { (method, body) ->
            val missing = UUID.randomUUID()
            val invisible = call(method, "$TYPES/$foreign", s.lea, body)
            assertThat(invisible.status to invisible.key).isEqualTo(404 to "type.notFound")
            assertThat(invisible.json.replace("$foreign", "{id}"))
                .isEqualTo(call(method, "$TYPES/$missing", s.lea, body).json.replace("$missing", "{id}"))
        }
        val parent = call(POST, TYPES, s.lea, body(parents = """["$foreign"]"""))
        assertThat(parent.status to parent.key).isEqualTo(400 to "type.parentInvalid")
        val ticket = call(POST, ITEMS, s.lea, """{"typeId":"$foreign","title":"x"}""")
        assertThat(ticket.status to ticket.key).isEqualTo(404 to "type.notFound")

        val probes: Map<Pair<HttpMethod, String>, String?> =
            mapOf(
                (GET to "") to null,
                (POST to "") to body(),
                (PATCH to "/{id}") to body(key = null),
                (DELETE to "/{id}") to null,
                (GET to "/{typeId}/fields") to null,
                (PUT to "/{typeId}/fields/{fieldId}") to """{"required":false,"defaultValue":null,"position":0}""",
                (DELETE to "/{typeId}/fields/{fieldId}") to null,
            )
        assertThat(probes.keys).isEqualTo(mappedPaths("/api/v1/projects/{key}/work-item-types"))
        val otto = loggedIn("otto")
        probes.forEach { (probe, body) ->
            listOf(body, "{}").distinct().forEach { content ->
                val path = probe.second.replace(Regex("\\{\\w+}"), "${s.epic}")
                val invisible = call(probe.first, "$TYPES$path", otto, content)
                val missing = call(probe.first, "/api/v1/projects/XX/work-item-types$path", otto, content)
                assertThat(invisible.status to invisible.key).`as`("$probe").isEqualTo(404 to "project.notFound")
                assertThat(invisible.json.replace("/PT/", "/XX/")).`as`("$probe").isEqualTo(missing.json)
            }
        }
    }

    @Test
    fun `invalid types are 400, never 500`() {
        val s = Setup()
        val root = loggedIn("root")
        val ids = List(101) { "\"${UUID.randomUUID()}\"" }.joinToString(",", "[", "]")
        val requestInvalid =
            listOf(
                body(name = "a\\u0000"),
                body(icon = "a\\u0000"),
                body(capabilities = """["fly"]"""),
                body(capabilities = """[null]"""),
                body(capabilities = "null"),
                body(capabilities = "\"container\""),
                body(parents = ids),
                body(parents = "[1]"),
                body(parents = "[\"x\"]"),
                body(parents = "null"),
                body(mayBeRoot = "null"),
                body(mayBeRoot = "\"true\""),
                body().replace("}", ",\"x\":1}"),
                body().replace("}", ",\"name\":\"b\"}"),
                body(parents = "[\"000000001-000-7000-8000-000000000301\"]"),
            ) + listOf("name", "icon", "capabilities", "parentTypeIds", "mayBeRoot").map { body().replace("\"$it\"", "\"x\"") }
        val nameInvalid = listOf("", " \\t", "a".repeat(101)).map { body(name = it) }

        listOf(GLOBAL to root, TYPES to s.lea).forEach { (path, cookie) ->
            val id = call(POST, path, cookie, body(key = "base")).field("id")
            // `[]`, `{` und ein fehlender Schlüssel nur beim Anlegen, ein mitgesandter Schlüssel nur beim Ändern.
            (requestInvalid + "[]" + "{" + body(key = null) + body(key = "a\\u0000")).forEach {
                val result = call(POST, path, cookie, it)
                assertThat(result.status to result.key).`as`("$path $it").isEqualTo(400 to "request.invalid")
            }
            (requestInvalid.map { it.replace("\"key\":\"risk\",", "") } + body(key = "risk")).forEach {
                val result = call(PATCH, "$path/$id", cookie, it)
                assertThat(result.status to result.key).`as`("$path $it").isEqualTo(400 to "request.invalid")
            }
            nameInvalid.forEach {
                val created = call(POST, path, cookie, it)
                assertThat(created.status to created.key).`as`(it).isEqualTo(400 to "type.nameInvalid")
                val changed = call(PATCH, "$path/$id", cookie, it.replace("\"key\":\"risk\",", ""))
                assertThat(changed.status to changed.key).`as`(it).isEqualTo(400 to "type.nameInvalid")
            }
            assertThat(call(POST, path, cookie, body(key = "No")).key).isEqualTo("type.keyInvalid")
            assertThat(call(POST, path, cookie, body(icon = "rocket")).key).isEqualTo("type.iconUnknown")
            assertThat(call(PATCH, "$path/x", cookie, body(key = null)).status).isEqualTo(400)
            listOf("x", "1-1-1-1-1").forEach { assertThat(call(DELETE, "$path/$it", cookie).status).`as`(it).isEqualTo(400) }
            assertThat(call(PATCH, "$path/$id", cookie, body(key = null, name = "ä".repeat(100))).status).isEqualTo(200)
            assertThat(call(DELETE, "$path/$id", cookie).status).isEqualTo(204)
        }
    }
}
