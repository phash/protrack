package org.protrack.workitem.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod.PATCH
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import org.springframework.test.web.servlet.MvcResult
import java.util.UUID

private const val FIELDS = "/api/v1/projects/PT/fields"
private const val REV1 = "\"1\""
private val INVALID = 400 to "request.invalid"

/** Werte freier Felder am Ticket über HTTP (Spec S1-2b 6.2, 7.2). */
class WorkItemFieldsApiIT : WorkItemApiTestBase() {
    private val MvcResult.answer: Pair<Int, String?> get() = status to key

    private fun create(
        s: Setup,
        fields: String,
        cookie: Cookie = s.mia,
    ) = call(POST, ITEMS, cookie, """{"typeId":"${s.epic}","title":"T","fields":$fields}""")

    private fun patch(
        body: String,
        cookie: Cookie,
        revision: Long = 1,
        number: Long = 1,
    ) = call(PATCH, "$ITEMS/$number", cookie, body, ifMatch = "\"$revision\"")

    /** Rohtext des Werts, damit keine Umwandlung im Test eine Änderung an Zahlen verdeckt. */
    private fun MvcResult.rawFields() = Regex("\"fields\":(\\{[^}]*})").find(json)!!.groupValues[1]

    private fun bound(
        s: Setup,
        key: String,
        type: String,
        required: Boolean = false,
        default: String? = null,
    ): UUID = data.field(key, type).also { data.binding(s.epic, it, required = required, defaultValue = default) }

    @Test
    fun `from field and options to binding, ticket, change and history`() {
        val s = Setup()
        val field = call(POST, FIELDS, s.lea, """{"key":"color","name":"Farbe","dataType":"multi_select"}""").field("id")
        val list = """{"options":[{"name":"Rot","archived":false},{"name":"Blau","archived":false}]}"""
        val options = call(PUT, "$FIELDS/$field/options", s.lea, list, ifMatch = REV1).tree["options"]
        val (red, blue) = options.values().map { it["id"].stringValue() }
        val binding = """{"required":true,"defaultValue":["$red"],"position":0}"""
        assertThat(call(PUT, "/api/v1/projects/PT/work-item-types/${s.epic}/fields/$field", s.lea, binding).status).isEqualTo(200)

        val filled = call(POST, ITEMS, s.mia, """{"typeId":"${s.epic}","title":"Vorgabe"}""")
        assertThat(filled.status).isEqualTo(201)
        assertThat(filled.rawFields()).isEqualTo("""{"$field":["$red"]}""")
        val created = create(s, """{"$field":["$blue"]}""")
        assertThat(created.status to created.etag).isEqualTo(201 to REV1)
        assertThat(created.rawFields()).isEqualTo("""{"$field":["$blue"]}""")

        val changed = patch("""{"title":"Neu","fields":{"$field":["$blue","$red"]}}""", s.mia, number = 2)
        assertThat(changed.status to changed.etag).isEqualTo(200 to "\"2\"")
        assertThat(changed.rawFields()).isEqualTo("""{"$field":["$red","$blue"]}""")
        assertThat(get("$ITEMS/2", s.mia).json).isEqualTo(changed.json)
        assertThat(get(ITEMS, s.mia).tree.values().map { it["fields"][field].size() }).containsExactly(1, 2)

        val entries = get("$ITEMS/2/activity", s.mia).tree
        assertThat(entries.values().map { it["field"].stringValue() }).containsExactly("custom:$field", "title", "created")
        assertThat(entries[0]["oldValue"]).isEqualTo(mapper.readTree("""["$blue"]"""))
        assertThat(entries[0]["newValue"]).isEqualTo(mapper.readTree("""["$red","$blue"]"""))
    }

    @Test
    fun `patch keeps missing fields and clears a field set to null`() {
        val s = Setup()
        val note = bound(s, "note", "text")
        val done = bound(s, "done", "boolean")
        create(s, """{"$note":"x","$done":false}""")

        for (body in listOf("{}", """{"fields":{}}""", """{"fields":{"$note":"x"}}""")) {
            val same = patch(body, s.mia)
            assertThat(same.status to same.etag).`as`(body).isEqualTo(200 to REV1)
            assertThat(same.tree["fields"]).isEqualTo(mapper.readTree("""{"$note":"x","$done":false}"""))
        }
        assertThat(patch("""{"title":"Neu"}""", s.mia).tree["fields"].size()).isEqualTo(2)
        val cleared = patch("""{"fields":{"$note":null}}""", s.mia, revision = 2)
        assertThat(cleared.etag).isEqualTo("\"3\"")
        assertThat(cleared.rawFields()).isEqualTo("""{"$done":false}""")
        assertThat(patch("""{"fields":{"$done":null}}""", s.mia, revision = 3).rawFields()).isEqualTo("{}")
    }

    @Test
    fun `a required field needs a value, a missing one gets the default`() {
        val s = Setup()
        val note = bound(s, "note", "text", required = true)
        assertThat(call(POST, ITEMS, s.mia, """{"typeId":"${s.epic}","title":"T"}""").answer).isEqualTo(400 to "field.required")
        assertThat(create(s, """{"$note":null}""").answer).isEqualTo(400 to "field.required")
        assertThat(create(s, """{"$note":"x"}""").status).isEqualTo(201)
        assertThat(patch("""{"fields":{"$note":null}}""", s.mia).answer).isEqualTo(400 to "field.required")
        assertThat(patch("""{"title":"Neu"}""", s.mia).status).isEqualTo(200)

        val count = bound(s, "count", "number", default = "5")
        assertThat(create(s, """{"$note":"x"}""").tree["fields"]["$count"].intValue()).isEqualTo(5)
        assertThat(create(s, """{"$note":"x","$count":null}""").rawFields()).isEqualTo("""{"$note":"x"}""")
    }

    @Test
    fun `numbers come back digit by digit in answer and history`() {
        val s = Setup()
        val amount = bound(s, "amount", "number")
        create(s, "{}")
        val numbers =
            listOf(
                "0.000001" to "0.000001",
                "0.1" to "0.1",
                "123456789012345" to "123456789012345",
                "12345678901234.5" to "12345678901234.5",
                "1e2" to "100",
                "-1.50" to "-1.5",
            )
        numbers.forEachIndexed { index, (input, expected) ->
            val changed = patch("""{"fields":{"$amount":$input}}""", s.mia, revision = index + 1L)
            assertThat(changed.rawFields()).`as`(input).isEqualTo("""{"$amount":$expected}""")
            assertThat(get("$ITEMS/1", s.mia).json).isEqualTo(changed.json)
            assertThat(get("$ITEMS/1/activity?limit=1", s.mia).json).contains(""""newValue":$expected,""")
        }
        assertThat(get("$ITEMS/1/activity?limit=5", s.mia).json).contains(""""oldValue":0.000001,"newValue":0.1,""")

        val before = get("$ITEMS/1", s.mia).json
        for (value in listOf("1e99999999999", "1e2147483648", "-1e-99999999999")) {
            assertThat(create(s, """{"$amount":$value}""").answer).`as`(value).isEqualTo(INVALID)
            assertThat(patch("""{"fields":{"$amount":$value}}""", s.mia, revision = 7).answer).`as`(value).isEqualTo(INVALID)
        }
        for (value in listOf("1e999999999", "0.0000001", "1234567890123456")) {
            assertThat(create(s, """{"$amount":$value}""").answer).`as`(value).isEqualTo(400 to "field.valueInvalid")
        }
        assertThat(get("$ITEMS/1", s.mia).json).isEqualTo(before)
    }

    @Test
    fun `unknown, unbound and foreign fields answer alike`() {
        val s = Setup()
        val other = data.projectWithLevels("QQ")
        val foreign =
            data
                .field(
                    "foreign",
                    "text",
                    other.id,
                ).also { data.binding(s.epic, it, other.id, required = true, defaultValue = "\"x\"") }
        val own = data.field("own", "text", s.project.id).also { data.binding(s.story, it, s.project.id) }
        val global = data.field("global", "text")
        val created = create(s, "{}")
        assertThat(created.rawFields()).isEqualTo("{}")

        for (value in listOf("\"x\"", "null", "1", "[]")) {
            val answers =
                listOf(foreign, own, global, UUID.randomUUID()).map { id ->
                    listOf(create(s, """{"$id":$value}"""), patch("""{"fields":{"$id":$value}}""", s.mia)).map { it.status to it.json }
                }
            assertThat(answers.distinct()).`as`(value).hasSize(1)
            assertThat(create(s, """{"$foreign":$value}""").answer).isEqualTo(400 to "field.unknown")
        }
        assertThat(get("$ITEMS/1", s.mia).json).isEqualTo(created.json)
    }

    @Test
    fun `wrong shapes are 400, never 500`() {
        val s = Setup()
        val types = listOf("text", "number", "date", "boolean", "select", "multi-select", "user")
        val ids = types.associateWith { bound(s, it, it.replace('-', '_')) }
        val note = ids.getValue("text")
        create(s, "{}")
        val shapes =
            listOf(
                "null",
                "[]",
                "\"x\"",
                "1",
                """{"x":1}""",
                """{"":"x"}""",
                """{"text":"x"}""",
                """{"1-1-1-1-1":"x"}""",
                """{"a\u0000":"x"}""",
                """{"$note":"x","$note":"y"}""",
                """{"$note":"x","${"$note".uppercase()}":"y"}""",
            )
        for (fields in shapes) {
            assertThat(create(s, fields).answer).`as`(fields).isEqualTo(INVALID)
            assertThat(patch("""{"fields":$fields}""", s.mia).answer).`as`(fields).isEqualTo(INVALID)
        }
        val invalid =
            mapOf(
                "text" to listOf("1", "true", "[]", "{}", "\"a\\u0000\"", "\"a\\ud800\"", "\"${"x".repeat(2001)}\""),
                "number" to listOf("\"1\"", "true", "[1]", "{}"),
                "date" to listOf("20261225", "\"25.12.2026\"", "\"2026-02-30\"", "\"\""),
                "boolean" to listOf("\"true\"", "0", "[]"),
                "select" to listOf("1", "\"Rot\"", "\"${UUID.randomUUID()}\"", "[]"),
                "multi-select" to listOf("\"x\"", "[1]", "[null]", "[\"${UUID.randomUUID()}\"]", "{}"),
                "user" to listOf("1", "\"mia\"", "\"${UUID.randomUUID()}\"", "\"${s.miaId}\\u0000\""),
            )
        for ((type, values) in invalid) {
            for (value in values) {
                val fields = """{"${ids[type]}":$value}"""
                assertThat(create(s, fields).answer).`as`("$type $value").isEqualTo(400 to "field.valueInvalid")
                assertThat(patch("""{"fields":$fields}""", s.mia).answer).`as`("$type $value").isEqualTo(400 to "field.valueInvalid")
            }
        }
        assertThat(get("$ITEMS/1", s.mia).etag).isEqualTo(REV1)
        val upper = """{"${"$note".uppercase()}":"x"}"""
        assertThat(create(s, upper).rawFields()).isEqualTo("""{"$note":"x"}""")
    }

    /** Spec 6.3: „anlegen“ und „bearbeiten“ am Ticket; das Admin-Kennzeichen öffnet keine Tickets. */
    @Test
    fun `rights to write values per role`() {
        val s = Setup()
        val note = bound(s, "note", "text")
        val expected =
            mapOf(
                "lea" to (201 to null),
                "mia" to (201 to null),
                "vic" to (403 to "auth.forbidden"),
                "otto" to (404 to "project.notFound"),
                "root" to (404 to "project.notFound"),
            )
        val answers = expected.keys.associateWith { create(s, """{"$note":"x"}""", loggedIn(it)).answer }
        assertThat(answers).isEqualTo(expected)
        for ((role, answer) in expected) {
            val number = create(s, "{}").tree["number"].longValue()
            val changed = patch("""{"fields":{"$note":"y"}}""", loggedIn(role), number = number).answer
            assertThat(changed).`as`(role).isEqualTo(if (answer.first == 201) 200 to null else answer)
        }
    }

    @Test
    fun `an account that does not see the ticket answers like an unknown one`() {
        val s = Setup()
        val reviewer = bound(s, "reviewer", "user")
        val hidden = s.hiddenTicket()

        val answers =
            listOf(s.miaId, UUID.randomUUID()).map {
                patch("""{"fields":{"$reviewer":"$it"}}""", s.lea, revision = 2, number = hidden).let { r -> r.status to r.json }
            }
        assertThat(answers.distinct()).hasSize(1)
        assertThat(answers[0].first).isEqualTo(400)
        val seen = patch("""{"fields":{"$reviewer":"${s.leaId}"}}""", s.lea, revision = 2, number = hidden)
        assertThat(seen.rawFields()).isEqualTo("""{"$reviewer":"${s.leaId}"}""")
        assertThat(patch("""{"fields":{"$reviewer":"${s.miaId}"}}""", s.mia, revision = 3, number = hidden).answer)
            .isEqualTo(404 to "workItem.notFound")
    }
}
