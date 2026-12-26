package org.protrack.query.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.identity.http.xsrf
import org.protrack.query.QueryOp
import org.protrack.query.QueryProblem
import org.protrack.query.internal.SearchSlots
import org.protrack.testsupport.TestData.Companion.DEFAULT_WORKFLOW
import org.protrack.workitem.http.WorkItemApiTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.POST
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.net.URI
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Abfragen über HTTP (Spec S1-5 5.6, 6.4); was sie treffen, prüfen die Tests von `WorkItemSearch`. */
class WorkItemSearchApiIT : WorkItemApiTestBase() {
    @Autowired lateinit var slots: SearchSlots

    private data class Probe(
        val method: HttpMethod,
        val pattern: String,
        val body: String? = null,
        val parameters: String = "",
    )

    private val paths = listOf(Probe(POST, "/query", "{}"), Probe(GET, "/query-fields"), Probe(GET, "/query-people"))

    private fun send(
        base: String,
        probe: Probe,
        cookie: Cookie,
    ) = if (probe.method ==
        GET
    ) {
        read(base + probe.pattern + probe.parameters, cookie)
    } else {
        call(probe.method, base + probe.pattern, cookie, probe.body)
    }

    /** [path] steht so in der Anfrage; aus einer Zeichenkette kodierte MockMvc `%00` ein zweites Mal. */
    private fun read(
        path: String,
        cookie: Cookie,
    ) = mvc.perform(request(GET, URI.create(path)).cookie(cookie)).andReturn()

    private fun query(
        body: String,
        cookie: Cookie,
        base: String = ITEMS,
    ) = call(POST, "$base/query", cookie, body)

    private fun MvcResult.ok() = also { assertThat(it.status).`as`(it.json.take(500)).isEqualTo(200) }

    /** Status, Schlüssel, Pfad und Art eines Fehlers; was fehlt, ist null. */
    private val MvcResult.refusal: List<Any?>
        get() = listOf(status) + listOf("key", "path", "problem").map { tree[it]?.stringValue() }

    /** Alles, was ein Aufrufer unterscheiden kann. Das CSRF-Token ist in jeder Antwort ohne eines neu und zufällig. */
    private val MvcResult.visible
        get() =
            Triple(
                status,
                json,
                response.headerNames.associateWith { name ->
                    response.getHeaders(name).map { it.replace(Regex("XSRF-TOKEN=[^;]+"), "XSRF-TOKEN=…") }
                },
            )

    private fun MvcResult.numbers() = tree["rows"].values().map { it["number"].intValue() }

    private fun condition(
        field: String,
        op: String,
        value: String,
    ) = """{"field":"$field","op":"$op","value":$value}"""

    private fun matching(text: String) = """{"where":${condition("text", "matches", mapper.writeValueAsString(text))}}"""

    @Test
    fun `a query answers with rows, the next page and the count`() {
        val s = Setup()
        val epic = s.ticket(title = "Drucker")
        val story = s.ticket(s.story, epic, "Papier")
        jdbc.sql("UPDATE work_item SET owner_id = :mia, priority = 2 WHERE number = $story").param("mia", s.miaId).update()
        val ids = jdbc.sql("SELECT id FROM work_item ORDER BY number").query(UUID::class.java).list()
        val status = """{"id":"${DEFAULT_WORKFLOW.statuses[0].id}","name":"Offen","category":"open"}"""
        val first =
            """{"id":"${ids[0]}","projectKey":"PT","number":1,"title":"Drucker","type":{"id":"${s.epic}","name":"epic"},"parent":null,""" +
                """"status":$status,"priority":null,"owner":null}"""
        val second =
            """{"id":"${ids[1]}","projectKey":"PT","number":2,"title":"Papier","type":{"id":"${s.story}","name":"story"},""" +
                """"parent":{"id":"${ids[0]}","number":1},"status":$status,"priority":2,"owner":{"id":"${s.miaId}","displayName":"mia"}}"""

        for (base in listOf(ITEMS, ALL)) {
            val all = query("{}", s.mia, base).ok()
            assertThat(all.json).isEqualTo("""{"rows":[$first,$second],"next":null,"count":null}""")
            assertThat(all.response.getHeader("Cache-Control")).contains("no-store")

            val sort = """"sort":[{"field":"priority","direction":"desc"}],"limit":1,"count":true"""
            val page = query("{$sort}", s.mia, base).ok()
            val next = page.tree["next"].stringValue()
            assertThat(page.json).isEqualTo("""{"rows":[$second],"next":"$next","count":{"value":2,"more":false}}""")
            assertThat(query("""{$sort,"after":"$next"}""", s.mia, base).ok().json)
                .isEqualTo("""{"rows":[$first],"next":null,"count":{"value":2,"more":false}}""")

            val where = condition("owner", "eq", "\"me\"")
            assertThat(query("""{"where":$where}""", s.mia, base).numbers()).containsExactly(2)
            assertThat(query("""{"where":{"not":$where},"sort":null,"limit":null,"after":null,"count":null}""", s.mia, base).numbers())
                .containsExactly(1)
        }
    }

    @Test
    fun `fields name type, comparisons and options`() {
        val s = Setup()
        val color = data.field("color", "select")
        val red = data.option(color, "Rot", 0)
        val size = data.field("size", "number", s.project.id)

        fun fields(base: String) = get("$base/query-fields", s.mia).ok().tree

        fun entry(
            base: String,
            field: String,
        ) = fields(base).values().single { it["field"].stringValue() == field }

        assertThat(fields(ALL).values().map { it["field"].stringValue() }).containsExactly(
            "project",
            "type",
            "status",
            "statusCategory",
            "owner",
            "reporter",
            "number",
            "priority",
            "title",
            "parent",
            "text",
            "changed",
            "custom:$color",
        )
        assertThat(fields(ITEMS).values().map { it["field"].stringValue() }).endsWith("custom:$color", "custom:$size")
        assertThat("${entry(ITEMS, "priority")}").isEqualTo(
            """{"field":"priority","name":null,"dataType":"integer","ops":["eq","ne","in","lt","le","gt","ge","empty","notEmpty"],""" +
                """"options":[]}""",
        )
        val option = """{"id":"$red","name":"Rot","archived":false,"category":null,"workflow":null,"project":null}"""
        for (base in listOf(ITEMS, ALL)) {
            assertThat("${entry(base, "custom:$color")}").isEqualTo(
                """{"field":"custom:$color","name":"color","dataType":"select","ops":["eq","ne","in","notIn","empty","notEmpty"],""" +
                    """"options":[$option]}""",
            )
            assertThat("${entry(base, "status")["options"][0]}").isEqualTo(
                """{"id":"${DEFAULT_WORKFLOW.statuses[0].id}","name":"Offen","archived":false,"category":"open","workflow":"Einfach",""" +
                    """"project":null}""",
            )
        }
        val known = QueryOp.entries.map { it.key }
        assertThat(fields(ITEMS).values().flatMap { f -> f["ops"].values().map { it.stringValue() } }).isSubsetOf(known)
    }

    @Test
    fun `people name id and display name only`() {
        val s = Setup()
        for (base in listOf(ITEMS, ALL)) {
            val all = read("$base/query-people", s.mia).ok()
            assertThat(all.json).isEqualTo(
                """[{"id":"${s.leaId}","displayName":"lea"},{"id":"${s.miaId}","displayName":"mia"},{"id":"${s.vicId}","displayName":"vic"}]""",
            )
            assertThat(read("$base/query-people?text=", s.mia).json).isEqualTo(all.json)
            assertThat(read("$base/query-people?text=IC", s.mia).json).isEqualTo("""[{"id":"${s.vicId}","displayName":"vic"}]""")
            assertThat(read("$base/query-people?text=%00", s.mia).refusal)
                .isEqualTo(listOf(400, "query.invalid", "text", "invalidCharacters"))
            assertThat(read("$base/query-people?text=${"x".repeat(201)}", s.mia).refusal)
                .isEqualTo(listOf(400, "query.invalid", "text", "tooLong"))
        }
    }

    /** Alle Methoden und Pfade der Controller dieses Pakets; kommt einer dazu, muss er in [paths]. */
    private fun mapped() =
        mappings.handlerMethods
            .filterValues { it.beanType.packageName == javaClass.packageName }
            .keys
            .flatMap { info -> info.patternValues.flatMap { p -> info.methodsCondition.methods.map { it.asHttpMethod() to p } } }

    @Test
    fun `rights per path and role`() {
        val s = Setup()
        s.ticket()
        assertThat(mapped()).containsExactlyInAnyOrderElementsOf(
            listOf("/api/v1/projects/{key}/work-items", ALL).flatMap { base -> paths.map { it.method to base + it.pattern } },
        )
        val cookies = mapOf("lea" to s.lea, "mia" to s.mia) + listOf("vic", "otto", "root").associateWith(::loggedIn)
        val missing = listOf(404, "project.notFound", null, null)
        for (probe in paths) {
            for ((who, cookie) in cookies) {
                val inProject = send(ITEMS, probe, cookie)
                if (who in setOf("otto", "root")) assertThat(inProject.refusal).`as`("$who $probe").isEqualTo(missing) else inProject.ok()
                send(ALL, probe, cookie).ok()
            }
        }
        for (cookie in listOf("otto", "root").map(cookies::getValue)) {
            assertThat(
                query("""{"count":true}""", cookie, ALL).json,
            ).isEqualTo("""{"rows":[],"next":null,"count":{"value":0,"more":false}}""")
            assertThat(get("$ALL/query-people", cookie).json).isEqualTo("[]")
            val options = get("$ALL/query-fields", cookie).tree.values().associate { it["field"].stringValue() to it["options"] }
            assertThat(options.getValue("project").isEmpty).isTrue()
        }
    }

    @Test
    fun `an invisible project answers like an unknown key, whatever the request`() {
        val s = Setup()
        s.ticket()
        val bodies =
            listOf(
                "{}",
                "{",
                "",
                "null",
                """{"nope":1}""",
                """{"where":{"and":[]}}""",
                """{"where":${condition("custom:${UUID.randomUUID()}", "empty", "null")}}""",
                """{"after":"x"}""",
                matching("!!!"),
            )
        val probes =
            bodies.map { Probe(POST, "/query", it) } + Probe(GET, "/query-fields") +
                listOf("", "?text=l", "?text=%00", "?text=${"x".repeat(201)}").map { Probe(GET, "/query-people", parameters = it) }
        assertThat(probes.map { it.method to it.pattern }.toSet()).isEqualTo(paths.map { it.method to it.pattern }.toSet())
        val unknown = "/api/v1/projects/XX/work-items"

        for (user in listOf("otto", "root")) {
            val cookie = loggedIn(user)
            for (probe in probes) {
                val invisible = send(ITEMS, probe, cookie)
                assertThat(invisible.visible).`as`("$probe").isEqualTo(send(unknown, probe, cookie).visible)
                val unreadable = probe.body in setOf("{", "")
                assertThat(invisible.refusal.take(2)).`as`("$probe").isEqualTo(
                    if (unreadable) listOf(400, "request.invalid") else listOf(404, "project.notFound"),
                )
            }
            // 406 und 415 entstehen vor dem Controller.
            for (probe in paths) {
                fun answer(
                    base: String,
                    accept: MediaType,
                    type: MediaType,
                ): MvcResult {
                    val builder = request(probe.method, base + probe.pattern).cookie(cookie).with(mvc.xsrf()).accept(accept)
                    probe.body?.let { builder.contentType(type).content(it) }
                    return mvc.perform(builder).andReturn()
                }
                val kinds =
                    listOfNotNull(
                        Triple(406, MediaType.TEXT_HTML, MediaType.APPLICATION_JSON),
                        probe.body?.let { Triple(415, MediaType.APPLICATION_JSON, MediaType.TEXT_PLAIN) },
                    )
                for ((status, accept, type) in kinds) {
                    val answers = listOf(ITEMS, unknown).map { answer(it, accept, type).visible }
                    assertThat(answers[0]).isEqualTo(answers[1])
                    assertThat(answers[0].first).isEqualTo(status)
                }
            }
            // Auch ein ausgelastetes Konto unterscheidet die beiden nicht.
            withoutPlaces(user) {
                for (probe in paths) {
                    val answers = listOf(ITEMS, unknown).map { send(it, probe, cookie).visible }
                    assertThat(answers[0]).isEqualTo(answers[1])
                    assertThat(answers[0].first).isEqualTo(404)
                }
            }
        }
    }

    @Test
    fun `without login, CSRF token or acceptable type nothing is answered`() {
        val s = Setup()
        for (base in listOf(ITEMS, ALL)) {
            for (probe in paths) {
                val builder = request(probe.method, base + probe.pattern).with(mvc.xsrf())
                probe.body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
                assertThat(mvc.perform(builder).andReturn().refusal).isEqualTo(listOf(401, "auth.required", null, null))

                val html =
                    request(probe.method, base + probe.pattern).cookie(s.mia).with(mvc.xsrf()).accept(MediaType.TEXT_HTML)
                probe.body?.let { html.contentType(MediaType.APPLICATION_JSON).content(it) }
                assertThat(mvc.perform(html).andReturn().refusal).isEqualTo(listOf(406, "request.invalid", null, null))
            }
            assertThat(call(POST, "$base/query", s.mia, "{}", csrf = false).refusal).isEqualTo(listOf(403, "auth.forbidden", null, null))
            val text =
                request(POST, "$base/query")
                    .cookie(s.mia)
                    .with(mvc.xsrf())
                    .contentType(MediaType.TEXT_PLAIN)
                    .content("{}")
            assertThat(mvc.perform(text).andReturn().refusal).isEqualTo(listOf(415, "request.invalid", null, null))
        }
    }

    @Test
    fun `an error names its place and kind, never the text of the request`() {
        val s = Setup()
        val color = data.field("color", "select")
        data.option(color, "Rot", 0)
        val word = "geheimwort"

        fun wrong(condition: String) = """{"where":{"and":[${condition("number", "eq", "1")},{"not":$condition}]}}"""
        val at = "where.and[1].not"

        fun invalid(
            path: String,
            problem: QueryProblem,
        ) = listOf(400, "query.invalid", path, problem.key)
        val cases =
            listOf(
                "null" to invalid("", QueryProblem.WRONG_TYPE),
                "[]" to invalid("", QueryProblem.WRONG_TYPE),
                "\"$word\"" to invalid("", QueryProblem.WRONG_TYPE),
                """{"$word":1}""" to invalid("", QueryProblem.UNKNOWN_PROPERTY),
                """{"where":{"$word":[]}}""" to invalid("where", QueryProblem.NOT_A_NODE),
                """{"where":{"and":[],"or":[]}}""" to invalid("where", QueryProblem.NOT_A_NODE),
                """{"where":{"and":[]}}""" to invalid("where.and", QueryProblem.EMPTY),
                wrong("""{"field":"number"}""") to invalid("$at.op", QueryProblem.MISSING),
                wrong("""{"field":"number","op":"eq"}""") to invalid("$at.value", QueryProblem.MISSING),
                wrong(condition("number", "empty", "1")) to invalid("$at.op", QueryProblem.OPERATOR_NOT_ALLOWED),
                wrong(condition("owner", "empty", "1")) to invalid("$at.value", QueryProblem.UNEXPECTED_VALUE),
                wrong(condition("number", word, "1")) to invalid("$at.op", QueryProblem.UNKNOWN_OPERATOR),
                wrong(condition("number", "eq", "\"$word\"")) to invalid("$at.value", QueryProblem.INVALID_VALUE),
                wrong(condition("number", "in", "[1,\"$word\"]")) to invalid("$at.value[1]", QueryProblem.INVALID_VALUE),
                wrong(condition("custom:$color", "eq", "\"${UUID.randomUUID()}\"")) to invalid("$at.value", QueryProblem.UNKNOWN_OPTION),
                wrong(condition("title", "eq", "\"$word\\u0000\"")) to invalid("$at.value", QueryProblem.INVALID_CHARACTERS),
                wrong(condition("title", "eq", "\"${word.repeat(21)}\"")) to invalid("$at.value", QueryProblem.TOO_LONG),
                wrong(condition(word, "eq", "1")) to listOf(400, "query.fieldUnknown", "$at.field", null),
                wrong(condition("custom:${UUID.randomUUID()}", "eq", "1")) to listOf(400, "query.fieldUnknown", "$at.field", null),
                wrong(condition("text", "matches", "\"-$word\"")) to listOf(400, "query.textEmpty", "$at.value", null),
                """{"after":"$word"}""" to listOf(400, "query.cursorInvalid", "after", null),
                """{"limit":0}""" to invalid("limit", QueryProblem.OUT_OF_RANGE),
                """{"limit":201}""" to invalid("limit", QueryProblem.OUT_OF_RANGE),
                """{"sort":[{"field":"$word"}]}""" to invalid("sort[0].field", QueryProblem.UNKNOWN_SORT),
                """{"sort":[{"field":"title"},{"field":"title"}]}""" to invalid("sort[1].field", QueryProblem.DUPLICATE_SORT),
                """{"sort":[{"field":"relevance"}]}""" to invalid("sort[0].field", QueryProblem.RELEVANCE_NOT_ALLOWED),
                """{"where":{"or":[${List(51) { condition("number", "eq", "1") }.joinToString(",")}]}}""" to
                    invalid("where.or[50]", QueryProblem.TOO_MANY),
                """{"where":{"not":{"not":{"not":{"not":{"not":{}}}}}}}""" to invalid("where.not.not.not.not.not", QueryProblem.TOO_DEEP),
            )
        for (base in listOf(ITEMS, ALL)) {
            for ((body, expected) in cases) {
                val answer = query(body, s.mia, base)
                assertThat(answer.refusal).`as`(body.take(300)).isEqualTo(expected)
                assertThat(answer.json).doesNotContain(word)
                assertThat(answer.response.contentType).startsWith("application/problem+json")
            }
        }
        assertThat(query(wrong(condition(word, "eq", "1")), s.mia).json).isEqualTo(
            """{"status":400,"title":"Bad Request","type":"about:blank","key":"query.fieldUnknown","path":"$at.field"}""",
        )
        // Bereichsvergleiche freier Felder gibt es nur im Projekt.
        val size = data.field("size", "number")
        val range = """{"where":${condition("custom:$size", "gt", "1")}}"""
        query(range, s.mia).ok()
        assertThat(query(range, s.mia, ALL).refusal).isEqualTo(invalid("where.op", QueryProblem.OPERATOR_NOT_ALLOWED))
    }

    @Test
    fun `hostile bodies are 400, never 500`() {
        val s = Setup()
        val size = data.field("size", "number")
        val open = condition("statusCategory", "eq", "\"open\"")

        fun nested(levels: Int) = """{"where":${"{\"not\":".repeat(levels)}$open${"}".repeat(levels)}}"""

        fun value(value: String) = """{"where":${condition("custom:$size", "eq", value)}}"""
        val unreadable =
            listOf(
                "",
                " ",
                "{",
                "{}{",
                "\u0000",
                nested(10_000),
                """{"where":${"[".repeat(10_000)}${"]".repeat(10_000)}}""",
                "[".repeat(10_000),
                """{"limit":1,"limit":2}""",
                """{"where":{"and":[$open],"and":[$open]}}""",
                """{"where":{"field":"number","field":"title","op":"eq","value":1}}""",
                """{"where":{"field":"changed","op":"matches","value":{"by":"human","by":"agent"}}}""",
                """{"limit":1e2147483648}""",
                value("1e2147483648"),
                value("-1e-2147483649"),
                value("1".repeat(1_001)),
                value("NaN"),
            )
        val refused =
            listOf(
                nested(400),
                """{"limit":1e2147483647}""",
                """{"limit":1.0}""",
                """{"limit":"1"}""",
                """{"limit":99999999999999999999}""",
                """{"count":"true"}""",
                """{"count":1}""",
                """{"after":1}""",
                """{"after":""}""",
                """{"after":"a\u0000b"}""",
                """{"after":"${"A".repeat(4_001)}"}""",
                """{"sort":{}}""",
                """{"sort":[null]}""",
                """{"sort":[{"field":"title","direction":"up"}]}""",
                """{"where":[]}""",
                """{"where":"x"}""",
                """{"where":{"and":{}}}""",
                """{"where":{"and":[null]}}""",
                """{"where":{"not":null}}""",
                """{"where":{"a\u0000":1}}""",
                """{"where":{"field":["number"],"op":"eq","value":1}}""",
                """{"where":${condition("number", "eq", "9223372036854775808")}}""",
                """{"where":${condition("number", "in", "[[1]]")}}""",
                """{"where":${condition("title", "contains", "\"\\ud800\"")}}""",
                """{"where":${condition("text", "matches", "\"a\\u0000b\"")}}""",
                """{"where":${condition("changed", "matches", "{\"from\":\"+999999999-12-31T23:59:59Z\"}")}}""",
                value("1e999999999"),
                value("1e-999999999"),
                value("{\"today\":1}"),
                value("null"),
            )
        for (base in listOf(ITEMS, ALL)) {
            unreadable.forEach {
                assertThat(query(it, s.mia, base).refusal).`as`(it.take(200)).isEqualTo(listOf(400, "request.invalid", null, null))
            }
            refused.forEach {
                val refusal = query(it, s.mia, base).refusal
                assertThat(refusal[0]).`as`(it.take(200)).isEqualTo(400)
                assertThat("${refusal[1]}").`as`(it.take(200)).startsWith("query.")
                assertThat(refusal[2]).`as`(it.take(200)).isNotNull()
            }
        }
    }

    /** Bis knapp unter 2 MiB kostet ein Körper das Lesen und endet an den Grenzen des Baums, darüber ist er 413. */
    @Test
    fun `a very large body is read once and refused at its limit`() {
        val s = Setup()
        val leaf = condition("number", "eq", "1")
        val wide = """{"where":{"or":[${List(40_000) { leaf }.joinToString(",")}]}}"""
        assertThat(wide.length).isGreaterThan(1_400_000)
        assertThat(query(wide, s.mia).refusal).isEqualTo(listOf(400, "query.invalid", "where.or[50]", "tooMany"))
        val list = """{"where":${condition("number", "in", "[${"1,".repeat(1_000_000)}1]")}}"""
        assertThat(query(list, s.mia).refusal).isEqualTo(listOf(400, "query.invalid", "where.value", "tooMany"))
        assertThat(query(matching("x".repeat(2_000_000)), s.mia).refusal)
            .isEqualTo(listOf(400, "query.invalid", "where.value", "tooLong"))
        assertThat(query("""{"after":"${"A".repeat(2_000_000)}"}""", s.mia).refusal)
            .isEqualTo(listOf(400, "query.cursorInvalid", "after", null))
        query("{${" ".repeat(2_000_000)}}", s.mia).ok()
        assertThat(query("{${" ".repeat(5_000_000)}}", s.mia).refusal).isEqualTo(listOf(413, "request.tooLarge", null, null))
    }

    /** Review Focus 4: ein Suchtext, wie Menschen ihn eintippen oder einfügen. */
    @Test
    fun `odd search texts find something sensible or name the problem`() {
        val s = Setup()
        val umlaut = s.ticket(title = "Größe der Übergänge prüfen").toInt()
        val code = s.ticket(title = "C++ & <b>fett</b> 100% a_b").toInt()
        val long = "Donaudampfschifffahrt".repeat(9)
        val word = s.ticket(title = long).toInt()
        val hidden = s.hiddenTicket()

        for (base in listOf(ITEMS, ALL)) {
            fun found(text: String) = query(matching(text), s.mia, base).ok().numbers()
            for (text in listOf("größe", "ÜBERGÄNGE", "\"größe der übergänge\"", "prüfen -drucker", "PT-$umlaut", " pt-$umlaut ")) {
                assertThat(found(text)).`as`(text).containsExactly(umlaut)
            }
            for (text in listOf("C++", "<b>fett</b>", "100%", "a_b", "fett & 100", "fett '", "fett\t\n100")) {
                assertThat(found(text)).`as`(text).containsExactly(code)
            }
            assertThat(found(long)).containsExactly(word)
            for (text in listOf(
                "'; DROP TABLE work_item; --",
                "PT-$hidden",
                "PT-999999999999999999",
                "PT-99999999999999999999999",
                "日本語",
                "😀 x",
            )) {
                assertThat(found(text)).`as`(text).isEmpty()
            }
            for (text in listOf("", "   ", "!!!", "-", "\"\"", "-größe", "größe or -b", "&|!():*", "\u200B")) {
                assertThat(query(matching(text), s.mia, base).refusal)
                    .`as`(text)
                    .isEqualTo(listOf(400, "query.textEmpty", "where.value", null))
            }
            assertThat(query(matching("ä".repeat(200)), s.mia, base).ok().numbers()).isEmpty()
            assertThat(query(matching("ä".repeat(201)), s.mia, base).refusal)
                .isEqualTo(listOf(400, "query.invalid", "where.value", "tooLong"))
        }
    }

    /** Belegt alle Plätze des Kontos [login], während [block] läuft. */
    private fun withoutPlaces(
        login: String,
        block: () -> Unit,
    ) {
        val id =
            jdbc
                .sql("SELECT id FROM app_user WHERE login = :login")
                .param("login", login)
                .query(UUID::class.java)
                .single()
        slots.use(id) { slots.use(id) { slots.use(id) { block() } } }
    }

    private fun together(calls: List<() -> MvcResult>): List<MvcResult> =
        Executors.newVirtualThreadPerTaskExecutor().use { threads -> threads.invokeAll(calls.map { Callable(it) }).map { it.get() } }

    @Test
    fun `an account without a free place is answered 429, others are not`() {
        val s = Setup()
        s.ticket()
        val calls = listOf(ITEMS, ALL).flatMap { base -> paths.map { base to it } }
        withoutPlaces("mia") {
            val refused = together(calls.map { (base, probe) -> { send(base, probe, s.mia) } })
            refused.forEach { assertThat(it.refusal).isEqualTo(listOf(429, "query.tooMany", null, null)) }
            calls.forEach { (base, probe) -> send(base, probe, s.lea).ok() }
        }
        calls.forEach { (base, probe) -> send(base, probe, s.mia).ok() }
        assertThat(slots.knownAccounts).isZero()
    }

    /** Die Sperre fällt erst nach den Antworten; nur die Zeitgrenze des Servers kann die Abfragen beenden. */
    @Test
    fun `a query over its time is answered 422`() {
        val s = Setup()
        s.ticket()
        val calls = listOf(ITEMS to paths[0], ALL to paths[0], ITEMS to paths[1])
        assertThat(calls[2].second.pattern).isEqualTo("/query-fields")
        dataSource.connection.use { c ->
            c.autoCommit = false
            try {
                c.createStatement().use { it.execute("LOCK TABLE work_item, work_item_type IN ACCESS EXCLUSIVE MODE") }
                together(calls.map { (base, probe) -> { send(base, probe, s.mia) } })
                    .forEach { assertThat(it.refusal).isEqualTo(listOf(422, "query.tooSlow", null, null)) }
            } finally {
                c.rollback()
                c.autoCommit = true
            }
        }
        calls.forEach { (base, probe) -> send(base, probe, s.mia).ok() }
    }

    private companion object {
        const val ALL = "/api/v1/work-items"
    }
}
