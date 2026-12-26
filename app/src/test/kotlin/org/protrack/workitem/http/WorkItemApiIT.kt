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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.net.URI
import java.util.UUID

private const val REV1 = "\"1\""

class WorkItemApiIT : WorkItemApiTestBase() {
    /** Anfrage unterhalb eines Tickets; [pattern] ist das Muster der Zuordnung, [path] der Pfad dazu. */
    private data class Probe(
        val method: HttpMethod,
        val pattern: String,
        val path: String = pattern,
        val body: String? = null,
        val ifMatch: String? = null,
    )

    private fun ticketProbes(
        s: Setup,
        commentId: String,
    ) = listOf(
        Probe(GET, ""),
        Probe(PATCH, "", body = """{"title":"neu"}""", ifMatch = REV1),
        Probe(GET, "/children"),
        Probe(PUT, "/parent", body = """{"parentNumber":null}""", ifMatch = REV1),
        Probe(PUT, "/security-level", body = """{"levelId":"${s.security.levelIds[0]}"}""", ifMatch = REV1),
        Probe(GET, "/activity"),
        Probe(GET, "/comments"),
        Probe(POST, "/comments", body = """{"body":"Text"}"""),
        Probe(PATCH, "/comments/{id}", "/comments/$commentId", """{"body":"neu"}""", REV1),
        Probe(DELETE, "/comments/{id}", "/comments/$commentId", ifMatch = REV1),
        Probe(GET, "/workflow"),
        Probe(POST, "/workflow/transitions", body = """{"transition":"start_work"}""", ifMatch = REV1),
        Probe(POST, "/workflow/reopen", body = """{"targetStatus":"open"}""", ifMatch = REV1),
    )

    /** Dieselbe Anfrage gültig, ohne und mit falscher Revision und mit falschem Körper. */
    private fun variants(p: Probe) =
        listOf(
            p,
            p.copy(ifMatch = null),
            p.copy(ifMatch = "\"77\""),
            p.copy(ifMatch = "x"),
            p.copy(body = "{"),
            p.copy(body = """{"nope":1}"""),
        ).distinct()

    private fun send(
        base: String,
        probe: Probe,
        cookie: Cookie,
    ) = call(probe.method, base + probe.path, cookie, probe.body, ifMatch = probe.ifMatch)

    /** Alles, was ein Aufrufer unterscheiden kann; der angefragte Pfad [base] steht als `instance` in der Antwort. */
    private fun visible(
        result: MvcResult,
        base: String,
    ) = Triple(result.status, result.json.replace(base, "{base}"), result.response.headerNames.associateWith(result.response::getHeaders))

    private fun JsonNode.names() = propertyNames().toList()

    private fun rows(): List<Map<String, Any?>> = jdbc.sql("SELECT * FROM work_item ORDER BY id").query().listOfRows()

    @Test
    fun `epic, story, subtask, level, comment and history`() {
        val s = Setup()
        val created =
            call(
                POST,
                ITEMS,
                s.mia,
                """{"typeId":"${s.epic}","title":" Epic ","description":"**x**","ownerId":"${s.vicId}","priority":2}""",
            )
        assertThat(created.status).isEqualTo(201)
        assertThat(created.etag).isEqualTo(REV1)
        val epic = created.tree
        assertThat(epic).isEqualTo(
            mapper.readTree(
                """
                {"id":"${epic["id"].stringValue()}","number":1,"typeId":"${s.epic}","title":"Epic","description":"**x**",
                 "descriptionHtml":"<p><strong>x</strong></p>\n","parentId":null,"parentNumber":null,"path":"1","ownerId":"${s.vicId}",
                 "reporterId":"${s.miaId}","priority":2,"levelId":"${s.security.levelIds[0]}","revision":1,"fields":{}}
                """.trimIndent(),
            ),
        )
        val story = s.ticket(s.story, 1)
        val subtask = s.ticket(s.subtask, story)
        assertThat(subtask).isEqualTo(3)
        assertThat(get("$ITEMS/3", s.mia).tree["path"].stringValue()).isEqualTo("1.2.3")
        assertThat(get("$ITEMS/1/children", s.mia).tree.values().map { it["number"].longValue() }).containsExactly(2)

        // Die Stufe aus den Einstellungen, nicht die Projektstufe; dieselbe ID steht danach in Ticket und Historie.
        val internal = s.security.levelIds[1]
        val levelled = call(PUT, "$ITEMS/1/security-level", s.lea, """{"levelId":"$internal"}""", ifMatch = REV1)
        assertThat(levelled.status).isEqualTo(200)
        assertThat(levelled.etag).isEqualTo("\"2\"")
        assertThat(levelled.tree["levelId"].stringValue()).isEqualTo("$internal")
        assertThat(levelled.tree["ownerId"].isNull).isTrue()
        assertThat(get("$ITEMS/3", s.lea).tree["levelId"].stringValue()).isEqualTo("$internal")
        assertThat(get("$ITEMS/3", s.mia).key).isEqualTo("workItem.notFound")

        val comment = call(POST, "$ITEMS/3/comments", s.lea, """{"body":"*hi*"}""")
        assertThat(comment.status).isEqualTo(201)
        assertThat(comment.etag).isEqualTo(REV1)
        assertThat(comment.tree.names())
            .containsExactlyInAnyOrder(
                "id",
                "body",
                "bodyHtml",
                "actorKind",
                "principalId",
                "tokenId",
                "createdAt",
                "editedAt",
                "deletedAt",
                "revision",
            )
        assertThat(comment.tree["bodyHtml"].stringValue()).isEqualTo("<p><em>hi</em></p>\n")
        assertThat(comment.tree["actorKind"].stringValue()).isEqualTo("human")
        assertThat(comment.tree["principalId"].stringValue()).isEqualTo("${s.leaId}")
        assertThat(comment.tree["tokenId"].isNull).isTrue()

        val history = get("$ITEMS/3/activity", s.lea).tree
        assertThat(history.values().map { it["field"].stringValue() }).containsExactly("comment_added", "security_level", "created")
        assertThat(history[0]["commentId"].stringValue()).isEqualTo(comment.field("id"))
        val level = history[1]
        assertThat(level.names())
            .containsExactlyInAnyOrder(
                "id",
                "createdAt",
                "actorKind",
                "principalId",
                "tokenId",
                "field",
                "oldValue",
                "newValue",
                "causeKind",
                "causeWorkItemId",
                "commentId",
                "truncated",
            )
        assertThat(level["oldValue"].stringValue()).isEqualTo("${s.security.levelIds[0]}")
        assertThat(level["newValue"].stringValue()).isEqualTo("$internal")
        assertThat(level["causeKind"].stringValue()).isEqualTo("container_level")
        assertThat(level["causeWorkItemId"]).isEqualTo(epic["id"])
        assertThat(level["actorKind"].stringValue()).isEqualTo("human")
    }

    @Test
    fun `an invisible ticket answers like a missing one on every path and method`() {
        val s = Setup()
        val hidden = s.hiddenTicket()
        val commentId = call(POST, "$ITEMS/$hidden/comments", s.lea, """{"body":"geheim"}""").field("id")
        val probes = ticketProbes(s, commentId)
        // Kommt ein Pfad dazu, muss er in die Tabelle.
        assertThat(probes.map { it.method to it.pattern }.toSet())
            .isEqualTo(mappedPaths("/api/v1/projects/{key}/work-items/{number}"))
        val before = rows()

        listOf(s.mia, loggedIn("vic")).forEach { cookie ->
            probes.forEach { probe ->
                variants(probe).forEach { variant ->
                    val invisible = send("$ITEMS/$hidden", variant, cookie)
                    val missing = send("$ITEMS/999", variant, cookie)
                    assertThat(visible(invisible, "$ITEMS/$hidden")).`as`("$variant").isEqualTo(visible(missing, "$ITEMS/999"))
                }
                val valid = send("$ITEMS/$hidden", probe, cookie)
                assertThat(valid.status to valid.key).`as`("$probe").isEqualTo(404 to "workItem.notFound")
            }
        }
        assertThat(rows()).isEqualTo(before)
        // Gegenprobe: Dieselben Anfragen erreichen das Ticket, wenn es sichtbar ist.
        assertThat(send("$ITEMS/$hidden", probes.first(), s.lea).status).isEqualTo(200)
        assertThat(get(ITEMS, s.mia).json).isEqualTo("[]")
    }

    @Test
    fun `an invisible project answers like an unknown key, also to an administrator`() {
        val s = Setup()
        val number = s.ticket()
        val commentId = call(POST, "$ITEMS/$number/comments", s.lea, """{"body":"Text"}""").field("id")
        val probes =
            ticketProbes(s, commentId).map { it.copy(pattern = "/{number}" + it.pattern, path = "/$number" + it.path) } +
                Probe(GET, "") +
                Probe(POST, "", body = """{"typeId":"${s.epic}","title":"neu"}""") +
                Probe(POST, "/query", body = "{}") +
                Probe(GET, "/query-fields") +
                Probe(GET, "/query-people")
        assertThat(probes.map { it.method to it.pattern }.toSet()).isEqualTo(mappedPaths("/api/v1/projects/{key}/work-items"))
        val before = rows()
        val unknown = "/api/v1/projects/XX/work-items"

        listOf("otto", "root").map(::loggedIn).forEach { cookie ->
            probes.forEach { probe ->
                variants(probe).forEach { variant ->
                    val invisible = send(ITEMS, variant, cookie)
                    val missing = send(unknown, variant, cookie)
                    assertThat(visible(invisible, ITEMS)).`as`("$variant").isEqualTo(visible(missing, unknown))
                }
                val valid = send(ITEMS, probe, cookie)
                assertThat(valid.status to valid.key).`as`("$probe").isEqualTo(404 to "project.notFound")
            }
        }
        assertThat(rows()).isEqualTo(before)
    }

    @Test
    fun `an invisible parent answers like a missing one when creating and moving`() {
        val s = Setup()
        val hidden = s.hiddenTicket()
        val story = s.ticket(s.story)
        val before = rows()

        fun create(parent: Long) = call(POST, ITEMS, s.mia, """{"typeId":"${s.story}","title":"x","parentNumber":$parent}""")

        fun move(parent: Long) = call(PUT, "$ITEMS/$story/parent", s.mia, """{"parentNumber":$parent}""", ifMatch = REV1)

        listOf(::create, ::move).forEach { request ->
            val invisible = request(hidden)
            assertThat(invisible.status to invisible.key).isEqualTo(404 to "workItem.notFound")
            assertThat(visible(invisible, "")).isEqualTo(visible(request(999), ""))
        }
        assertThat(rows()).isEqualTo(before)
    }

    /** Jackson wirft bei diesen Exponenten eine rohe `NumberFormatException`, wenn es Kommazahlen als `BigDecimal` liest. */
    @Test
    fun `a number with an exponent out of range is an invalid request`() {
        val s = Setup()
        val number = s.ticket()

        for (value in listOf("1e99999999999", "1e2147483648", "1e-2147483648")) {
            val created = call(POST, ITEMS, s.lea, """{"typeId":"${s.epic}","title":"x","priority":$value}""")
            assertThat(created.status to created.key).`as`(value).isEqualTo(400 to "request.invalid")
            val changed = call(PATCH, "$ITEMS/$number", s.lea, """{"priority":$value}""", ifMatch = REV1)
            assertThat(changed.status to changed.key).`as`(value).isEqualTo(400 to "request.invalid")
        }
        assertThat(get("$ITEMS/$number", s.lea).etag).isEqualTo(REV1)
    }

    @Test
    fun `patch keeps missing fields and empties fields set to null`() {
        val s = Setup()
        call(POST, ITEMS, s.mia, """{"typeId":"${s.epic}","title":"Alt","description":"d","ownerId":"${s.miaId}","priority":3}""")

        val unchanged = call(PATCH, "$ITEMS/1", s.mia, "{}", ifMatch = REV1)
        assertThat(unchanged.status).isEqualTo(200)
        assertThat(unchanged.etag).isEqualTo(REV1)

        val renamed = call(PATCH, "$ITEMS/1", s.mia, """{"title":"Neu"}""", ifMatch = REV1)
        assertThat(renamed.etag).isEqualTo("\"2\"")
        assertThat(renamed.tree["title"].stringValue()).isEqualTo("Neu")
        assertThat(renamed.tree["description"].stringValue()).isEqualTo("d")
        assertThat(renamed.tree["ownerId"].stringValue()).isEqualTo("${s.miaId}")
        assertThat(renamed.tree["priority"].intValue()).isEqualTo(3)

        val body = """{"description":null,"ownerId":null,"priority":null}"""
        val emptied = call(PATCH, "$ITEMS/1", s.mia, body, ifMatch = "\"2\"").tree
        listOf("description", "descriptionHtml", "ownerId", "priority").forEach { assertThat(emptied[it].isNull).`as`(it).isTrue() }
        assertThat(emptied["title"].stringValue()).isEqualTo("Neu")

        val noTitle = call(PATCH, "$ITEMS/1", s.mia, """{"title":null}""", ifMatch = "\"3\"")
        assertThat(noTitle.status to noTitle.key).isEqualTo(400 to "request.invalid")
        assertThat(get("$ITEMS/1", s.mia).etag).isEqualTo("\"3\"")
    }

    @Test
    fun `changes need the current revision in If-Match`() {
        val s = Setup()
        val number = s.ticket()
        val commentId = call(POST, "$ITEMS/$number/comments", s.lea, """{"body":"Text"}""").field("id")
        val changes = ticketProbes(s, commentId).filter { it.ifMatch != null }
        assertThat(changes).hasSize(7)

        changes.forEach { probe ->
            fun answer(ifMatch: String?) = send("$ITEMS/$number", probe.copy(ifMatch = ifMatch), s.lea).let { it.status to it.key }
            assertThat(answer(null)).`as`("$probe").isEqualTo(428 to "request.ifMatchMissing")
            listOf("", "1", "*", "W/\"1\"", "\"x\"", "\"-1\"", "\"1\",\"2\"", "\"9223372036854775808\"").forEach {
                assertThat(answer(it)).`as`("$probe $it").isEqualTo(400 to "request.invalid")
            }
            val conflict =
                when {
                    "comments" in probe.path -> "comment.revisionConflict"
                    "workflow" in probe.path -> "workflow.stateConflict"
                    else -> "workItem.revisionConflict"
                }
            assertThat(answer("\"2\"")).`as`("$probe").isEqualTo(412 to conflict)
        }
        assertThat(get("$ITEMS/$number", s.lea).etag).isEqualTo(REV1)
    }

    @Test
    fun `writing without a CSRF token is refused`() {
        val s = Setup()
        val number = s.ticket()
        val before = rows()

        ticketProbes(s, "${UUID.randomUUID()}").filter { it.method != GET }.forEach { probe ->
            val result = call(probe.method, "$ITEMS/$number${probe.path}", s.lea, probe.body, csrf = false, ifMatch = probe.ifMatch)
            assertThat(result.status).`as`("$probe").isEqualTo(403)
        }
        assertThat(call(POST, ITEMS, s.lea, """{"typeId":"${s.epic}","title":"x"}""", csrf = false).status).isEqualTo(403)
        assertThat(rows()).isEqualTo(before)
    }

    @Test
    fun `a viewer reads but does not write`() {
        val s = Setup()
        val number = s.ticket()
        val commentId = call(POST, "$ITEMS/$number/comments", s.lea, """{"body":"Text"}""").field("id")
        val vic = loggedIn("vic")

        ticketProbes(s, commentId).forEach { probe ->
            val result = send("$ITEMS/$number", probe, vic)
            if (probe.method == GET) {
                assertThat(result.status).`as`("$probe").isEqualTo(200)
            } else {
                assertThat(result.status to result.key).`as`("$probe").isEqualTo(403 to "auth.forbidden")
            }
        }
        assertThat(call(POST, ITEMS, vic, """{"typeId":"${s.epic}","title":"x"}""").status).isEqualTo(403)
    }

    @Test
    fun `roots and history come in pages`() {
        val s = Setup()
        repeat(52) { data.workItem(s.project.id, s.epic, s.project.securityLevelIds[0]) }

        fun numbers(query: String) = get("$ITEMS$query", s.mia).tree.values().map { it["number"].longValue() }
        assertThat(numbers("")).isEqualTo((1L..50L).toList())
        assertThat(numbers("?afterNumber=50")).containsExactly(51, 52)
        assertThat(numbers("?afterNumber=3&limit=2")).containsExactly(4, 5)

        call(PATCH, "$ITEMS/1", s.mia, """{"title":"a"}""", ifMatch = REV1)
        call(PATCH, "$ITEMS/1", s.mia, """{"title":"b"}""", ifMatch = "\"2\"")
        val newest = get("$ITEMS/1/activity?limit=1", s.mia).tree.single()
        assertThat(newest["newValue"].stringValue()).isEqualTo("b")
        val older = get("$ITEMS/1/activity?before=${newest["id"].stringValue()}", s.mia).tree.single()
        assertThat(older["newValue"].stringValue()).isEqualTo("a")
    }

    @Test
    fun `children and comments come in pages of 50, at most 100`() {
        val s = Setup()
        val parent = s.ticket()
        val parentId = UUID.fromString(get("$ITEMS/$parent", s.lea).field("id"))
        repeat(101) { data.workItem(s.project.id, s.story, s.project.securityLevelIds[0], parentId) }
        repeat(101) { data.comment(parentId, s.miaId, "K$it") }

        for ((path, next, id) in listOf(Triple("children", "afterNumber", "number"), Triple("comments", "after", "id"))) {
            fun page(query: String) =
                get("$ITEMS/$parent/$path$query", s.mia).also { assertThat(it.status).`as`(it.json).isEqualTo(200) }.tree.values().map {
                    it[id].asString()
                }
            val first = page("")
            assertThat(first).`as`(path).hasSize(50)
            val all = page("?limit=100")
            assertThat(all).`as`(path).hasSize(100).startsWith(*first.toTypedArray())
            assertThat(page("?$next=${first.last()}")).`as`(path).isEqualTo(all.drop(50))
            assertThat(page("?$next=${all.last()}&limit=100")).`as`(path).hasSize(1).doesNotContainAnyElementsOf(all)
            assertThat(page("?$next=&limit=")).`as`(path).isEqualTo(first)
            for (bad in listOf("limit=0", "limit=101", "limit=x", "limit=-1", "$next=x", "$next=%00")) {
                val answer = get("$ITEMS/$parent/$path?$bad", s.mia)
                assertThat(answer.status to answer.key).`as`("$path $bad").isEqualTo(400 to "request.invalid")
            }
        }
    }

    /** „Weggelassen“ sieht anders aus als „leer“: Die Felder fehlen ganz. */
    @Test
    fun `lists of tickets leave the description out`() {
        val s = Setup()
        val field = data.field("own", "text", s.project.id)
        data.binding(s.story, field, s.project.id)
        val parent = s.ticket()
        val body =
            """{"typeId":"${s.story}","title":"K","description":"**x**","parentNumber":$parent,"ownerId":"${s.miaId}","priority":2,""" +
                """"fields":{"$field":"Wert"}}"""
        val child = call(POST, ITEMS, s.lea, body).also { assertThat(it.status).`as`(it.json).isEqualTo(201) }.tree as ObjectNode

        val listed = get("$ITEMS/$parent/children", s.mia).tree.single()
        assertThat(listed).isEqualTo(child.deepCopy().without("description", "descriptionHtml"))
        val root = get("$ITEMS/$parent", s.lea).tree as ObjectNode
        assertThat(get(ITEMS, s.mia).tree.single()).isEqualTo(root.without("description", "descriptionHtml"))
    }

    private fun ObjectNode.without(vararg names: String): ObjectNode {
        names.forEach { assertThat(remove(it)).`as`(it).isNotNull() }
        return this
    }

    @Test
    fun `history says when a text is cut`() {
        val s = Setup()
        val number = s.ticket()
        call(PATCH, "$ITEMS/$number", s.mia, """{"description":"${"x".repeat(1_500)}"}""", ifMatch = REV1)
        call(PATCH, "$ITEMS/$number", s.mia, """{"description":"kurz"}""", ifMatch = "\"2\"")
        call(PATCH, "$ITEMS/$number", s.mia, """{"title":"neu"}""", ifMatch = "\"3\"")

        val history = get("$ITEMS/$number/activity", s.mia).tree.toList()
        assertThat(history.map { it["truncated"].booleanValue() }).containsExactly(false, true, true, false)
        assertThat(history[1]["oldValue"].stringValue()).isEqualTo("x".repeat(1_000))
        assertThat(history[1]["newValue"].stringValue()).isEqualTo("kurz")
    }

    @Test
    fun `comments are edited and deleted`() {
        val s = Setup()
        val number = s.ticket()
        val id = call(POST, "$ITEMS/$number/comments", s.mia, """{"body":"alt"}""").field("id")

        val edited = call(PATCH, "$ITEMS/$number/comments/$id", s.mia, """{"body":"neu"}""", ifMatch = REV1)
        assertThat(edited.status).isEqualTo(200)
        assertThat(edited.etag).isEqualTo("\"2\"")
        assertThat(edited.tree["body"].stringValue()).isEqualTo("neu")
        assertThat(edited.tree["editedAt"].isNull).isFalse()

        val deleted = call(DELETE, "$ITEMS/$number/comments/$id", s.mia, ifMatch = "\"2\"")
        assertThat(deleted.status).isEqualTo(204)
        assertThat(deleted.json).isEmpty()
        val listed = get("$ITEMS/$number/comments", s.mia).tree.single()
        assertThat(listed["body"].isNull && listed["bodyHtml"].isNull).isTrue()
        assertThat(listed["deletedAt"].isNull).isFalse()
        val gone = call(DELETE, "$ITEMS/$number/comments/$id", s.mia, ifMatch = "\"3\"")
        assertThat(gone.status to gone.key).isEqualTo(404 to "comment.notFound")
    }

    @Test
    fun `malformed input is 400, never 500`() {
        val s = Setup()
        val number = s.ticket()
        val id = call(POST, "$ITEMS/$number/comments", s.lea, """{"body":"Text"}""").field("id")
        val nul = "a\\u0000b"
        val tooBig = "9223372036854775808"
        val type = "\"typeId\":\"${s.epic}\""
        val invalid =
            listOf(
                Probe(GET, "/abc"),
                Probe(GET, "/$tooBig"),
                Probe(GET, "/1.5"),
                Probe(GET, "?limit=0"),
                Probe(GET, "?limit=101"),
                Probe(GET, "?limit=x"),
                Probe(GET, "?limit=99999999999"),
                Probe(GET, "?afterNumber=x"),
                Probe(GET, "?afterNumber=$tooBig"),
                Probe(GET, "/$number/activity?limit=0"),
                Probe(GET, "/$number/activity?limit=101"),
                Probe(GET, "/$number/activity?before=x"),
                Probe(PATCH, "/$number/comments/x", body = """{"body":"x"}""", ifMatch = REV1),
                Probe(DELETE, "/$number/comments/x", ifMatch = REV1),
            ) +
                listOf(
                    "",
                    "null",
                    "[]",
                    "\"x\"",
                    "{}",
                    "{$type}",
                    """{"title":"x"}""",
                    """{$type,"title":null}""",
                    """{$type,"title":5}""",
                    """{$type,"title":"$nul"}""",
                    """{$type,"title":"x","description":"$nul"}""",
                    """{$type,"title":"x","description":["x"]}""",
                    """{$type,"title":"x","status":"open"}""",
                    """{$type,"title":"x","levelId":"${s.security.levelIds[0]}"}""",
                    """{"typeId":"x","title":"x"}""",
                    """{"typeId":7,"title":"x"}""",
                    """{$type,"title":"x","ownerId":"x"}""",
                    """{$type,"title":"x","parentNumber":"1"}""",
                    """{$type,"title":"x","parentNumber":1.5}""",
                    """{$type,"title":"x","parentNumber":$tooBig}""",
                    """{$type,"title":"x","priority":true}""",
                    """{$type,"title":"x","priority":2.5}""",
                    """{$type,"title":"x","priority":$tooBig}""",
                    """{$type,"title":"x"} x""",
                ).map { Probe(POST, "", body = it) } +
                listOf("""{"title":"$nul"}""", """{"description":"$nul"}""", """{"parentNumber":1}""", """{"priority":"1"}""", "[]")
                    .map { Probe(PATCH, "/$number", body = it, ifMatch = REV1) } +
                listOf("{}", """{"parentNumber":"1"}""", """{"parentNumber":$tooBig}""", """{"parentNumber":null,"x":1}""")
                    .map { Probe(PUT, "/$number/parent", body = it, ifMatch = REV1) } +
                listOf("{}", """{"levelId":null}""", """{"levelId":"x"}""", """{"levelId":"${s.security.levelIds[1]}","x":1}""")
                    .map { Probe(PUT, "/$number/security-level", body = it, ifMatch = REV1) } +
                listOf("{}", """{"body":null}""", """{"body":1}""", """{"body":"$nul"}""", """{"body":"x","x":1}""").flatMap {
                    listOf(
                        Probe(POST, "/$number/comments", body = it),
                        Probe(PATCH, "/$number/comments/$id", body = it, ifMatch = REV1),
                    )
                }
        val before = rows()

        invalid.forEach { probe ->
            val result = send(ITEMS, probe, s.lea)
            assertThat(result.status to result.key).`as`("$probe").isEqualTo(400 to "request.invalid")
        }
        val title = call(POST, ITEMS, s.lea, """{$type,"title":" "}""")
        assertThat(title.status to title.key).isEqualTo(400 to "workItem.titleInvalid")
        val priority = call(POST, ITEMS, s.lea, """{$type,"title":"x","priority":6}""")
        assertThat(priority.status to priority.key).isEqualTo(400 to "workItem.priorityInvalid")
        assertThat(rows()).isEqualTo(before)
        // Ein halbes Ersatzpaar ist kein speicherbares Zeichen.
        listOf("""{"title":"a\ud800"}""", """{"description":"a\ud800"}""").forEach {
            assertThat(call(PATCH, "$ITEMS/$number", s.lea, it, ifMatch = REV1).status).`as`(it).isEqualTo(400)
        }
    }

    @Test
    fun `numbers and ids count only in their canonical form, whether the ticket is visible, invisible or missing`() {
        val s = Setup()
        val hidden = s.hiddenTicket()
        val open = s.ticket()
        call(POST, "$ITEMS/$open/comments", s.lea, """{"body":"Text"}""")
        val before = rows()

        listOf(open, hidden, 999L).forEach { number ->
            listOf("0x${number.toString(16)}", "+$number", "0$number", "-$number", "%20$number", "%23$number").forEach {
                ticketProbes(s, "${UUID.randomUUID()}").forEach { probe ->
                    // URI statt Zeichenkette: Der Pfad ist schon kodiert.
                    val builder = request(probe.method, URI.create("$ITEMS/$it${probe.path}")).cookie(s.mia).with(mvc.xsrf())
                    probe.ifMatch?.let { value -> builder.header("If-Match", value) }
                    probe.body?.let { body -> builder.contentType(MediaType.APPLICATION_JSON).content(body) }
                    val result = mvc.perform(builder).andReturn()
                    assertThat(result.status to result.key).`as`("$it $probe").isEqualTo(400 to "request.invalid")
                }
            }
        }
        val short = "1-1-1-1-1"
        // 36 Zeichen, aber falsch gruppiert.
        val shifted = "000000001-000-7000-8000-000000000301"
        val type = "\"typeId\":\"${s.epic}\",\"title\":\"x\""
        val probes =
            listOf(
                "?afterNumber=01",
                "?afterNumber=0x1",
                "?afterNumber=-1",
                "?limit=0x10",
                "?limit=010",
                "?limit=-1",
            ).map { Probe(GET, it) } +
                listOf(short, shifted).flatMap {
                    listOf(
                        Probe(GET, "/$open/activity?before=$it"),
                        Probe(DELETE, "/$open/comments/$it", ifMatch = REV1),
                        Probe(PATCH, "/$open/comments/$it", body = """{"body":"x"}""", ifMatch = REV1),
                        Probe(POST, "", body = """{$type,"ownerId":"$it"}"""),
                    )
                } +
                listOf("\"01\"", "\"+1\"").map { Probe(PATCH, "/$open", body = """{"title":"x"}""", ifMatch = it) }
        probes.forEach { probe ->
            val result = send(ITEMS, probe, s.lea)
            assertThat(result.status to result.key).`as`("$probe").isEqualTo(400 to "request.invalid")
        }
        val upper = "${s.leaId}".uppercase()
        assertThat(call(POST, ITEMS, s.lea, """{$type,"ownerId":"$upper"}""").status).isEqualTo(201)
        assertThat(rows().filter { it["title"] != "x" }).isEqualTo(before)
    }

    @Test
    fun `an empty query value counts as not given`() {
        val s = Setup()
        repeat(51) { s.ticket() }
        repeat(50) { call(PATCH, "$ITEMS/1", s.lea, """{"title":"t$it"}""", ifMatch = "\"${it + 1}\"") }

        listOf(
            "" to listOf("?afterNumber=", "?limit=", "?afterNumber=&limit="),
            "/1/activity" to listOf("?before=", "?limit=", "?before=&limit="),
        ).forEach { (path, queries) ->
            val expected = get("$ITEMS$path", s.lea)
            assertThat(expected.tree.size()).isEqualTo(50)
            queries.forEach {
                val result = get("$ITEMS$path$it", s.lea)
                assertThat(result.status to result.json).`as`("$path$it").isEqualTo(200 to expected.json)
            }
        }
    }

    @Test
    fun `an unacceptable Accept is refused before anything is written`() {
        val s = Setup()
        val hidden = s.hiddenTicket()
        val number = s.ticket()
        val commentId = call(POST, "$ITEMS/$number/comments", s.mia, """{"body":"Text"}""").field("id")
        val typeId = data.type("free", projectId = s.project.id)
        val root = loggedIn("root")
        val draft = """"name":"x","icon":"flag","capabilities":[],"parentTypeIds":[],"mayBeRoot":true}"""

        fun html(
            probe: Probe,
            base: String,
            cookie: Cookie,
        ): MvcResult {
            val builder = request(probe.method, base + probe.path).cookie(cookie).with(mvc.xsrf()).accept(MediaType.TEXT_HTML)
            probe.ifMatch?.let { builder.header("If-Match", it) }
            probe.body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
            return mvc.perform(builder).andReturn()
        }

        fun stored() =
            listOf("work_item", "work_item_comment", "work_item_type", "activity").map {
                jdbc
                    .sql("SELECT * FROM $it ORDER BY id")
                    .query()
                    .listOfRows()
                    .toString()
            }
        val before = stored()

        val ticket = ticketProbes(s, commentId)
        val types =
            listOf(Probe(POST, "", body = """{"key":"new",$draft"""), Probe(PATCH, "/$typeId", body = "{$draft"), Probe(DELETE, "/$typeId"))
        val global = listOf(Probe(POST, "", body = """{"key":"new",$draft"""), Probe(PATCH, "/${s.epic}", body = "{$draft"))
        val answers =
            ticket.map { html(it, "$ITEMS/$number", s.lea) } +
                html(Probe(POST, "", body = """{"typeId":"${s.epic}","title":"x"}"""), ITEMS, s.lea) +
                types.map { html(it, "/api/v1/projects/PT/work-item-types", s.lea) } +
                global.map { html(it, "/api/v1/admin/work-item-types", root) }
        answers.forEach {
            val request = "${it.request.method} ${it.request.requestURI}"
            assertThat(it.status to it.key).`as`(request).isEqualTo(406 to "request.invalid")
            assertThat(it.response.contentType).`as`(request).isEqualTo("application/problem+json")
        }
        assertThat(stored()).isEqualTo(before)

        ticket.forEach { probe ->
            val invisible = html(probe, "$ITEMS/$hidden", s.mia)
            val missing = html(probe, "$ITEMS/999", s.mia)
            assertThat(visible(invisible, "$ITEMS/$hidden")).`as`("$probe").isEqualTo(visible(missing, "$ITEMS/999"))
        }
    }

    @Test
    fun `a field given twice is refused`() {
        val s = Setup()
        val number = s.ticket()
        val levelId = s.security.levelIds[1]
        val probes =
            listOf(
                Probe(POST, "", body = """{"typeId":"${s.epic}","title":"a","title":"b"}"""),
                Probe(PATCH, "/$number", body = """{"title":"a","title":"a"}""", ifMatch = REV1),
                Probe(PUT, "/$number/parent", body = """{"parentNumber":7,"parentNumber":null}""", ifMatch = REV1),
                Probe(PUT, "/$number/security-level", body = """{"levelId":"$levelId","levelId":"$levelId"}""", ifMatch = REV1),
                Probe(POST, "/$number/comments", body = """{"body":"a","body":"b"}"""),
            )
        val before = rows()

        probes.forEach { probe ->
            val result = send(ITEMS, probe, s.lea)
            assertThat(result.status to result.key).`as`("$probe").isEqualTo(400 to "request.invalid")
        }
        assertThat(rows()).isEqualTo(before)
    }

    @Test
    fun `wrong media type and method answer as problem json, in every module`() {
        Setup()
        val root = loggedIn("root")

        fun answer(
            method: HttpMethod,
            path: String,
            change: MockHttpServletRequestBuilder.() -> Unit = {},
        ): MvcResult {
            val result = mvc.perform(request(method, path).cookie(root).with(mvc.xsrf()).apply(change)).andReturn()
            assertThat(result.response.contentType).`as`("$method $path").isEqualTo("application/problem+json")
            assertThat(result.key).`as`("$method $path").isEqualTo("request.invalid")
            assertThat(result.tree["status"].intValue()).isEqualTo(result.status)
            return result
        }

        listOf(ITEMS, "/api/v1/admin/work-item-types", "/api/v1/admin/groups").forEach { path ->
            assertThat(answer(POST, path) { content("{}") }.status).isEqualTo(415)
            assertThat(answer(POST, path) { content("{}").contentType(MediaType.TEXT_PLAIN) }.status).isEqualTo(415)
            val wrongMethod = answer(PUT, path)
            assertThat(wrongMethod.status).isEqualTo(405)
            assertThat(wrongMethod.response.getHeader("Allow")).contains("GET", "POST")
        }
        listOf("/api/v1/projects", "/api/v1/admin/work-item-types", "/api/v1/admin/groups").forEach { path ->
            assertThat(answer(GET, path) { accept(MediaType.TEXT_HTML) }.status).isEqualTo(406)
        }
    }
}
