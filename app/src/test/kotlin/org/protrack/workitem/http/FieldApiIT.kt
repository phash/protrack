package org.protrack.workitem.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.identity.http.xsrf
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.DELETE
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.PATCH
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import tools.jackson.databind.JsonNode
import java.util.UUID

private const val ADMIN = "/api/v1/admin"
private const val PROJECT = "/api/v1/projects/PT"
private const val REV1 = "\"1\""
private val FORBIDDEN = 403 to "auth.forbidden"
private val INVALID = 400 to "request.invalid"

/** Felder, Auswahl und Bindungen über HTTP (Spec S1-2b 6.1, 6.3, 7.2); Werte am Ticket prüft [WorkItemFieldsApiIT]. */
class FieldApiIT : WorkItemApiTestBase() {
    /** Anfrage unter `/api/v1/admin` oder `/api/v1/projects/{key}`; [pattern] nennt `{id}`, `{typeId}` und `{fieldId}`. */
    private data class Probe(
        val method: HttpMethod,
        val pattern: String,
        val body: String? = null,
        val ifMatch: String? = null,
        val success: Int = 200,
    )

    private val fieldPaths =
        listOf(
            Probe(GET, "/fields"),
            Probe(POST, "/fields", """{"key":"new","name":"Neu","dataType":"text"}""", success = 201),
            Probe(GET, "/fields/{id}"),
            Probe(PATCH, "/fields/{id}", """{"name":"Neu","validation":null}""", REV1),
            Probe(DELETE, "/fields/{id}", success = 204),
            Probe(PUT, "/fields/{id}/options", """{"options":[{"name":"Rot","archived":false}]}""", REV1),
            Probe(GET, "/work-item-types/{typeId}/fields"),
            Probe(PUT, "/work-item-types/{typeId}/fields/{fieldId}", """{"required":true,"defaultValue":null,"position":3}"""),
            Probe(DELETE, "/work-item-types/{typeId}/fields/{fieldId}", success = 204),
        )

    /** Eigene Rechte („Migration starten“, Spec 6.3); was sie tun, prüft [FieldMigrationApiIT]. */
    private val migrationPaths =
        listOf(
            Probe(POST, "/fields/{fieldId}/migration/dry-run", """{"target":"number","createMissingOptions":false}"""),
            Probe(
                POST,
                "/fields/{fieldId}/migration",
                """{"target":"number","createMissingOptions":false,"onImpossible":"abort","expectedImpossible":0,"expectedClearedDefaults":0}""",
                REV1,
            ),
        )

    private fun send(
        base: String,
        probe: Probe,
        cookie: Cookie,
        id: UUID,
        typeId: UUID,
        fieldId: UUID,
    ): MvcResult {
        val path =
            probe.pattern
                .replace("{id}", "$id")
                .replace("{typeId}", "$typeId")
                .replace("{fieldId}", "$fieldId")
        return call(probe.method, base + path, cookie, probe.body, ifMatch = probe.ifMatch)
    }

    /** Status und Fehlerschlüssel; bei Erfolg null, denn auch ein Feld hat ein `key`. */
    private val MvcResult.answer: Pair<Int, String?> get() = status to key.takeIf { status >= 400 }

    private fun MvcResult.ok(status: Int = 200): MvcResult = also { assertThat(it.status).`as`(it.json).isEqualTo(status) }

    private fun JsonNode.at(key: String): JsonNode = values().single { it["key"].stringValue() == key }

    private fun createField(
        base: String,
        cookie: Cookie,
        key: String,
        type: String = "text",
        validation: String = "null",
    ): String =
        call(POST, "$base/fields", cookie, """{"key":"$key","name":"$key","dataType":"$type","validation":$validation}""")
            .ok(201)
            .field("id")

    private fun setOptions(
        base: String,
        cookie: Cookie,
        id: String,
        vararg names: String,
    ): List<String> {
        val options = names.joinToString(",", """{"options":[""", "]}") { """{"id":null,"name":"$it","archived":false}""" }
        return call(PUT, "$base/fields/$id/options", cookie, options, ifMatch = REV1).ok().tree["options"].values().map {
            it["id"].stringValue()
        }
    }

    @Test
    fun `an administrator maintains global fields, options and bindings`() {
        val s = Setup()
        val root = loggedIn("root")
        data.field("own", "text", s.project.id)

        val draft = """{"key":"amount","name":" Betrag ","dataType":"number","validation":{"min":0.10,"max":1e2}}"""
        val created = call(POST, "$ADMIN/fields", root, draft).ok(201)
        val amount = created.field("id")
        assertThat(created.json).isEqualTo(
            """{"id":"$amount","key":"amount","name":"Betrag","dataType":"number","projectId":null,"validation":{"min":0.1,"max":100},""" +
                """"options":[],"inUse":false,"revision":1}""",
        )
        assertThat(created.etag).isEqualTo(REV1)
        val color = createField(ADMIN, root, "color", "select")
        val (red, blue) = setOptions(ADMIN, root, color, "Rot", " Blau ")

        val body = """{"options":[{"id":"$blue","name":"Blau","archived":true},{"id":"$red","name":"Rot","archived":false}]}"""
        val changed = call(PUT, "$ADMIN/fields/$color/options", root, body, ifMatch = "\"2\"").ok()
        assertThat(changed.etag).isEqualTo("\"3\"")
        assertThat(changed.json).isEqualTo(
            """{"id":"$color","key":"color","name":"color","dataType":"select","projectId":null,"validation":{},"options":[""" +
                """{"id":"$blue","name":"Blau","position":0,"archived":true,"inUse":false},""" +
                """{"id":"$red","name":"Rot","position":1,"archived":false,"inUse":false}],"inUse":false,"revision":3}""",
        )
        val single = get("$ADMIN/fields/$color", root).ok()
        assertThat(single.json to single.etag).isEqualTo(changed.json to "\"3\"")
        // `inUse` ändert sich ohne neue Revision: Kein Zwischenspeicher darf mit dem `ETag` nachfragen.
        assertThat(single.response.getHeader("Cache-Control")).contains("no-store")

        val renamed = call(PATCH, "$ADMIN/fields/$amount", root, """{"name":"Summe","validation":null}""", ifMatch = REV1).ok()
        assertThat(renamed.etag).isEqualTo("\"2\"")
        assertThat(renamed.tree["name"].stringValue() to renamed.tree["validation"].size()).isEqualTo("Summe" to 0)
        assertThat(get("$ADMIN/fields", root).tree.values().map { it["key"].stringValue() }).containsExactly("amount", "color")

        val bindings = "$ADMIN/work-item-types/${s.epic}/fields"
        val bound = call(PUT, "$bindings/$color", root, """{"required":true,"defaultValue":"$red","position":2}""").ok()
        assertThat(bound.json).isEqualTo(
            """{"typeId":"${s.epic}","fieldId":"$color","projectId":null,"required":true,"defaultValue":"$red","position":2}""",
        )
        call(PUT, "$bindings/$amount", root, """{"required":false,"defaultValue":null,"position":1}""").ok()
        assertThat(get(bindings, root).tree.values().map { it["fieldId"].stringValue() }).containsExactly(amount, color)
        assertThat(
            get("$ADMIN/fields/$color", root).tree["options"].values().map { it["inUse"].booleanValue() },
        ).containsExactly(false, true)
        assertThat(call(DELETE, "$ADMIN/fields/$color", root).answer).isEqualTo(409 to "field.inUse")
        val without = """{"options":[]}"""
        assertThat(call(PUT, "$ADMIN/fields/$color/options", root, without, ifMatch = "\"3\"").answer)
            .isEqualTo(409 to "field.optionInUse")

        call(DELETE, "$bindings/$color", root).ok(204)
        assertThat(call(DELETE, "$bindings/$color", root).answer).isEqualTo(404 to "field.notFound")
        call(DELETE, "$ADMIN/fields/$color", root).ok(204)
        assertThat(get("$ADMIN/fields/$color", root).answer).isEqualTo(404 to "field.notFound")
    }

    /** Spec 6.3. Jede Zeile läuft mit frischen Feldern, damit ein Vorgang den nächsten nicht beeinflusst. */
    @Test
    fun `rights per path and role`() {
        val s = Setup()
        val base = "/api/v1/projects/{key}"
        assertThat(
            (fieldPaths + migrationPaths)
                .map {
                    it.method to
                        it.pattern.replace("/fields/{fieldId}/migration", "/fields/{id}/migration")
                }.toSet(),
        ).isEqualTo((mappedPaths("$base/fields").map { (m, p) -> m to "/fields$p" } + typePaths(base)).toSet())
            .isEqualTo((mappedPaths("$ADMIN/fields").map { (m, p) -> m to "/fields$p" } + typePaths(ADMIN)).toSet())
        val cookies = mapOf("lea" to s.lea, "mia" to s.mia) + listOf("vic", "otto", "root").associateWith(::loggedIn)
        var count = 0

        fun answer(
            base: String,
            probe: Probe,
            role: String,
        ): Pair<Int, String?> {
            val project = s.project.id.takeIf { base == PROJECT }
            jdbc.sql("DELETE FROM field_definition WHERE key = 'new'").update()
            val free = data.field("free-${count++}", "select", project)
            val bound = data.field("bound-${count++}", "text", project)
            data.binding(s.epic, bound, project)
            return send(base, probe, cookies.getValue(role), free, s.epic, bound).answer
        }
        for (probe in fieldPaths) {
            val done = probe.success to null
            val missing = 404 to "project.notFound"
            val reader = if (probe.method == GET) done else FORBIDDEN
            val inProject = mapOf("lea" to done, "mia" to reader, "vic" to reader, "otto" to missing, "root" to done)
            val global = cookies.keys.associateWith { if (it == "root") done else FORBIDDEN }
            assertThat(cookies.keys.associateWith { answer(PROJECT, probe, it) }).`as`("Projekt $probe").isEqualTo(inProject)
            assertThat(cookies.keys.associateWith { answer(ADMIN, probe, it) }).`as`("global $probe").isEqualTo(global)
        }
        // `mia` darf Migrationen starten, aber nicht verwalten; `lea` und `root` umgekehrt.
        jdbc
            .sql(
                "INSERT INTO permission_scheme_grant (scheme_id, role_id, action) " +
                    "SELECT s.id, r.id, 'start_migration' FROM permission_scheme s, role r WHERE s.key = 'std' AND r.key = 'member'",
            ).update()
        for (probe in migrationPaths) {
            val missing = 404 to "project.notFound"
            val inProject = mapOf("lea" to FORBIDDEN, "mia" to (200 to null), "vic" to FORBIDDEN, "otto" to missing, "root" to FORBIDDEN)
            val global = cookies.keys.associateWith { if (it == "root") 200 to null else FORBIDDEN }
            assertThat(cookies.keys.associateWith { answer(PROJECT, probe, it) }).`as`("Projekt $probe").isEqualTo(inProject)
            assertThat(cookies.keys.associateWith { answer(ADMIN, probe, it) }).`as`("global $probe").isEqualTo(global)
        }
    }

    private fun typePaths(base: String) =
        mappedPaths("$base/work-item-types").filter { "/fields" in it.second }.map { (method, path) -> method to "/work-item-types$path" }

    @Test
    fun `a viewer cannot tell whether an invisible ticket uses a field or an option`() {
        val s = Setup()
        val own = createField(PROJECT, s.lea, "own", "select")
        val (red, _) = setOptions(PROJECT, s.lea, own, "Rot", "Blau")
        val global = data.field("global", "select")
        val globalOption = data.option(global, "Gelb", 0)
        data.binding(s.epic, global)
        call(PUT, "$PROJECT/work-item-types/${s.epic}/fields/$own", s.lea, """{"required":false,"defaultValue":null,"position":1}""").ok()
        val hidden = s.hiddenTicket()
        val open = s.ticket()
        val vic = loggedIn("vic")

        /** Alles, was ein Aufrufer mit „ansehen“, aber ohne „verwalten“ über Felder erfährt, samt Kopfzeilen. */
        fun seen() =
            listOf(s.mia, vic)
                .flatMap { cookie ->
                    listOf(own, "$global").flatMap { id ->
                        fieldPaths.map { send(PROJECT, it, cookie, UUID.fromString(id), s.epic, UUID.fromString(id)) }
                    } + get(ITEMS, cookie) + get("$ITEMS/$open", cookie) + get("$ITEMS/$hidden", cookie) +
                        call(PATCH, "$ITEMS/$hidden", cookie, """{"fields":{"$own":"$red"}}""", ifMatch = REV1)
                }.map { Triple(it.status, it.json, it.response.headerNames.associateWith(it.response::getHeaders)) }
        val before = seen()

        val body = """{"fields":{"$own":"$red","$global":"$globalOption"}}"""
        call(PATCH, "$ITEMS/$hidden", s.lea, body, ifMatch = "\"2\"").ok()

        assertThat(seen()).isEqualTo(before)

        fun usage(
            path: String,
            cookie: Cookie,
        ) = get("$path/fields", cookie).ok().tree.values().associate { field ->
            field["key"].stringValue() to
                listOf(field["inUse"], *field["options"].values().map { it["inUse"] }.toTypedArray()).map {
                    if (it.isNull) null else it.booleanValue()
                }
        }
        val unknown = mapOf("global" to listOf(null, null), "own" to listOf(null, null, null))
        listOf(s.mia, vic).forEach { assertThat(usage(PROJECT, it)).isEqualTo(unknown) }
        // Bei globalen Feldern verriete die Nutzung auch einem Verwalter Tickets anderer Projekte.
        listOf(s.lea, loggedIn("root")).forEach { cookie ->
            assertThat(usage(PROJECT, cookie)).isEqualTo(unknown + ("own" to listOf(true, true, false)))
            assertThat(get("$PROJECT/fields/$own", cookie).tree["inUse"].booleanValue()).isTrue()
            assertThat(get("$PROJECT/fields/$global", cookie).tree["inUse"].isNull).isTrue()
        }
        assertThat(usage(ADMIN, loggedIn("root"))).isEqualTo(mapOf("global" to listOf(true, true)))
        val patched = call(PATCH, "$PROJECT/fields/$own", s.lea, """{"name":"own","validation":null}""", ifMatch = "\"2\"").ok()
        assertThat(patched.tree["inUse"].booleanValue()).isTrue()
    }

    @Test
    fun `a field of another project answers like a missing one`() {
        val s = Setup()
        val other = data.projectWithLevels("QQ")
        val foreign = data.field("foreign", "select", other.id)
        data.option(foreign, "Geheim", 0)
        data.binding(s.epic, foreign, other.id)
        val bindings = "$PROJECT/work-item-types/${s.epic}/fields"

        for (cookie in listOf(s.lea, s.mia, loggedIn("root"))) {
            assertThat(get("$PROJECT/fields", cookie).json).isEqualTo("[]")
            assertThat(get(bindings, cookie).json).isEqualTo("[]")
        }
        val missing = UUID.randomUUID()
        for (base in listOf(PROJECT to s.lea, ADMIN to loggedIn("root"))) {
            for (probe in fieldPaths.filter { "{id}" in it.pattern || "{fieldId}" in it.pattern }) {
                val hidden = send(base.first, probe, base.second, foreign, s.epic, foreign)
                val unknown = send(base.first, probe, base.second, missing, s.epic, missing)
                assertThat(hidden.answer).`as`("$base $probe").isEqualTo(404 to "field.notFound")
                assertThat(hidden.json.replace("$foreign", "{id}")).isEqualTo(unknown.json.replace("$missing", "{id}"))
            }
        }
        val foreignType = data.type("foreign", projectId = other.id)
        assertThat(get("$PROJECT/work-item-types/$foreignType/fields", s.lea).answer).isEqualTo(404 to "type.notFound")
        assertThat(get("$ADMIN/work-item-types/$foreignType/fields", loggedIn("root")).answer).isEqualTo(404 to "type.notFound")
    }

    @Test
    fun `an invisible project answers like an unknown key, whatever the request`() {
        val s = Setup()
        val field = data.field("own", "select", s.project.id)
        val otto = loggedIn("otto")
        val unknown = "/api/v1/projects/XX"

        for (probe in fieldPaths + migrationPaths) {
            for (variant in listOf(probe, probe.copy(ifMatch = null), probe.copy(ifMatch = "x"), probe.copy(body = "{}")).distinct()) {
                val invisible = send(PROJECT, variant, otto, field, s.epic, field)
                val missing = send(unknown, variant, otto, field, s.epic, field)
                assertThat(invisible.answer).`as`("$variant").isEqualTo(404 to "project.notFound")
                assertThat(invisible.json.replace("/PT/", "/XX/")).`as`("$variant").isEqualTo(missing.json)
            }
        }
    }

    /** Beidseitig global gälte überall und bleibt dem Administrator auf seinem Pfad vorbehalten. */
    @Test
    fun `a project binds its fields everywhere and global fields only at its own types`() {
        val s = Setup()
        val own = data.field("own", "text", s.project.id)
        val global = data.field("global", "text")
        val type = data.type("free", projectId = s.project.id)
        val body = """{"required":false,"defaultValue":null,"position":0}"""

        for ((typeId, fieldId) in listOf(s.epic to own, type to own, type to global)) {
            val bound = call(PUT, "$PROJECT/work-item-types/$typeId/fields/$fieldId", s.lea, body).ok()
            assertThat(bound.field("projectId")).isEqualTo("${s.project.id}")
        }
        for (cookie in listOf(s.lea, loggedIn("root"))) {
            assertThat(call(PUT, "$PROJECT/work-item-types/${s.epic}/fields/$global", cookie, body).answer).isEqualTo(FORBIDDEN)
        }
        for (probe in fieldPaths.filter { it.pattern.startsWith("/fields/{id}") && it.method != GET }) {
            assertThat(send(PROJECT, probe, s.lea, global, s.epic, global).answer).`as`("$probe").isEqualTo(404 to "field.notFound")
        }
        assertThat(call(POST, "$PROJECT/fields", s.lea, """{"key":"global","name":"x","dataType":"text"}""").answer)
            .isEqualTo(409 to "field.keyTaken")
    }

    @Test
    fun `changes need the current revision in If-Match`() {
        val s = Setup()
        val own = data.field("own", "select", s.project.id)

        for (probe in fieldPaths.filter { it.ifMatch != null }) {
            fun answer(ifMatch: String?) = send(PROJECT, probe.copy(ifMatch = ifMatch), s.lea, own, s.epic, own).answer
            assertThat(answer(null)).`as`("$probe").isEqualTo(428 to "request.ifMatchMissing")
            listOf("", "1", "*", "W/\"1\"", "\"x\"", "\"01\"").forEach { assertThat(answer(it)).`as`("$probe $it").isEqualTo(INVALID) }
            assertThat(answer("\"2\"")).`as`("$probe").isEqualTo(412 to "field.revisionConflict")
        }
        assertThat(get("$PROJECT/fields/$own", s.lea).etag).isEqualTo(REV1)
    }

    @Test
    fun `malformed input is 400, never 500`() {
        val s = Setup()
        val own = data.field("own", "select", s.project.id)
        val number = data.field("number", "number", s.project.id)
        val nul = "a\\u0000b"
        val fields =
            listOf(
                "",
                "{",
                "[]",
                "null",
                "{}",
                """{"key":"new","name":"x"}""",
                """{"key":"new","name":"x","dataType":null}""",
                """{"key":"new","name":"x","dataType":"json"}""",
                """{"key":"new","name":"x","dataType":"TEXT"}""",
                """{"key":"new","name":"x","dataType":1}""",
                """{"key":"new","name":"$nul","dataType":"text"}""",
                """{"key":"$nul","name":"x","dataType":"text"}""",
                """{"key":"new","name":"x","dataType":"$nul"}""",
                """{"key":"new","name":"x","dataType":"text","projectId":"${s.project.id}"}""",
                """{"key":"new","name":"x","name":"y","dataType":"text"}""",
                """{"key":"new","name":"x","dataType":"number","validation":{"max":1e99999999999}}""",
                """{"key":"new","name":"x","dataType":"number","validation":{"max":1,"max":2}}""",
            )
        val changes =
            listOf("{}", """{"name":"x"}""", """{"validation":null}""", """{"name":null,"validation":null}""") +
                listOf("""{"name":"$nul","validation":null}""", """{"name":"x","validation":null,"key":"x"}""")
        val options =
            listOf(
                "{}",
                "[]",
                """{"options":null}""",
                """{"options":{}}""",
                """{"options":["Rot"]}""",
                """{"options":[null]}""",
                """{"options":[{"name":"Rot"}]}""",
                """{"options":[{"archived":false}]}""",
                """{"options":[{"name":"Rot","archived":"false"}]}""",
                """{"options":[{"id":"x","name":"Rot","archived":false}]}""",
                """{"options":[{"name":"$nul","archived":false}]}""",
                """{"options":[{"name":"Rot","archived":false,"position":1}]}""",
            )
        val bindings =
            listOf(
                "{}",
                """{"required":true,"position":0}""",
                """{"required":true,"defaultValue":null}""",
                """{"defaultValue":null,"position":0}""",
                """{"required":null,"defaultValue":null,"position":0}""",
                """{"required":true,"defaultValue":null,"position":-1}""",
                """{"required":true,"defaultValue":null,"position":"0"}""",
                """{"required":true,"defaultValue":null,"position":2147483648}""",
                """{"required":true,"defaultValue":null,"position":0,"x":1}""",
                """{"required":true,"defaultValue":1e99999999999,"position":0}""",
            )
        val type = "$PROJECT/work-item-types/${s.epic}/fields"
        val requests =
            fields.map { call(POST, "$PROJECT/fields", s.lea, it) } +
                changes.map { call(PATCH, "$PROJECT/fields/$own", s.lea, it, ifMatch = REV1) } +
                options.map { call(PUT, "$PROJECT/fields/$own/options", s.lea, it, ifMatch = REV1) } +
                bindings.map { call(PUT, "$type/$number", s.lea, it) } +
                listOf("x", "1-1-1-1-1").flatMap {
                    listOf(
                        get("$PROJECT/fields/$it", s.lea),
                        call(DELETE, "$PROJECT/fields/$it", s.lea),
                        call(DELETE, "$type/$it", s.lea),
                        get("$PROJECT/work-item-types/$it/fields", s.lea),
                    )
                }
        requests.forEach {
            assertThat(it.answer).`as`("${it.request.method} ${it.request.requestURI} ${it.request.contentAsString}").isEqualTo(INVALID)
        }

        fun create(rest: String) = call(POST, "$PROJECT/fields", s.lea, "{$rest}").answer
        assertThat(create(""""key":"No","name":"x","dataType":"text"""")).isEqualTo(400 to "field.keyInvalid")
        assertThat(create(""""key":"new","name":" ","dataType":"text"""")).isEqualTo(400 to "field.nameInvalid")
        for (validation in listOf("[]", "1", """{"min":1}""", """{"maxLength":0}""", """{"$nul":1}""")) {
            assertThat(create(""""key":"new","name":"x","dataType":"text","validation":$validation"""))
                .`as`(validation)
                .isEqualTo(400 to "field.validationInvalid")
        }
        val twice = """{"options":[{"name":"Rot","archived":false},{"name":"Rot","archived":false}]}"""
        assertThat(call(PUT, "$PROJECT/fields/$own/options", s.lea, twice, ifMatch = REV1).answer).isEqualTo(400 to "field.optionInvalid")
        val many = List(201) { """{"name":"W$it","archived":false}""" }.joinToString(",", """{"options":[""", "]}")
        assertThat(call(PUT, "$PROJECT/fields/$own/options", s.lea, many, ifMatch = REV1).answer).isEqualTo(409 to "field.limitReached")
        for (value in listOf("\"1\"", "true", "[1]", "1e999999999", "0.0000001")) {
            val result = call(PUT, "$type/$number", s.lea, """{"required":false,"defaultValue":$value,"position":0}""")
            assertThat(result.answer).`as`(value).isEqualTo(400 to "field.valueInvalid")
        }
        assertThat(get("$PROJECT/fields", s.lea).tree.values().map { it["key"].stringValue() }).containsExactly("number", "own")
    }

    @Test
    fun `without a CSRF token or with an unacceptable Accept nothing is written`() {
        val s = Setup()
        val root = loggedIn("root")
        for ((base, cookie, project) in listOf(Triple(PROJECT, s.lea, s.project.id), Triple(ADMIN, root, null))) {
            val key = if (project == null) "global" else "own"
            val free = data.field("$key-free", "select", project)
            val bound = data.field("$key-bound", "text", project)
            data.binding(s.epic, bound, project)

            fun stored() =
                listOf("field_definition", "field_option", "field_binding").map { jdbc.sql("SELECT * FROM $it").query().listOfRows() }
            val before = stored()
            for (probe in fieldPaths.filter { it.method != GET }) {
                val path =
                    base +
                        probe.pattern
                            .replace("{id}", "$free")
                            .replace("{typeId}", "${s.epic}")
                            .replace("{fieldId}", "$bound")
                assertThat(call(probe.method, path, cookie, probe.body, csrf = false, ifMatch = probe.ifMatch).status).isEqualTo(403)
                val builder = request(probe.method, path).cookie(cookie).with(mvc.xsrf()).accept(MediaType.TEXT_HTML)
                probe.ifMatch?.let { builder.header("If-Match", it) }
                probe.body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
                assertThat(mvc.perform(builder).andReturn().answer).`as`("$probe").isEqualTo(406 to "request.invalid")
            }
            assertThat(stored()).isEqualTo(before)
        }
    }
}
