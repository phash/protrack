package org.protrack.query.internal

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.common.ActorKind
import org.protrack.query.QueryException
import org.protrack.query.QueryField
import org.protrack.query.QueryField.Fixed
import org.protrack.query.QueryNode
import org.protrack.query.QueryNode.And
import org.protrack.query.QueryNode.Condition
import org.protrack.query.QueryNode.Not
import org.protrack.query.QueryNode.Or
import org.protrack.query.QueryOp
import org.protrack.query.QueryPerson
import org.protrack.query.QuerySort
import org.protrack.query.QuerySortField
import org.protrack.query.QueryValue
import org.protrack.query.WorkItemQuery
import tools.jackson.core.JacksonException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.JsonNode
import tools.jackson.databind.cfg.JsonNodeFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.JsonNodeFactory
import tools.jackson.databind.node.ObjectNode
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.util.UUID

private const val EMOJI = "\uD83D\uDE00"
private const val ID = "00000000-0000-4000-8000-00000000000a"
private const val LEAF = """{"field":"number","op":"eq","value":1}"""

class QueryParserTest {
    /** Eingestellt wie der gemeinsame Mapper in `application.yaml`. */
    private val json =
        JsonMapper
            .builder()
            .enable(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .build()
    private val nodes = JsonNodeFactory.instance
    private val leaf = Condition(Fixed.NUMBER, QueryOp.EQ, QueryValue.Number(BigDecimal.ONE))

    @Test
    fun `an empty body asks for all tickets with defaults`() {
        assertThat(parse("{}")).isEqualTo(WorkItemQuery(null, emptyList(), 50, null, false))
        assertThat(parse("""{"where":null,"sort":null,"limit":null,"after":null,"count":null}""")).isEqualTo(WorkItemQuery())
    }

    @Test
    fun `a full body is read completely`() {
        val query =
            parse(
                """{"where":{"and":[$LEAF,{"or":[$LEAF,{"not":$LEAF}]}]},"sort":[{"field":"priority","direction":"desc"},
                {"field":"title","direction":"asc"},{"field":"number"}],"limit":7,"after":"abc","count":true}""",
            )
        assertThat(query).isEqualTo(
            WorkItemQuery(
                And(listOf(leaf, Or(listOf(leaf, Not(leaf))))),
                listOf(
                    QuerySort(QuerySortField.PRIORITY, true),
                    QuerySort(QuerySortField.TITLE, false),
                    QuerySort(QuerySortField.NUMBER, false),
                ),
                7,
                "abc",
                true,
            ),
        )
    }

    @Test
    fun `relevance sorts best first unless the request says otherwise`() {
        assertThat(parse("""{"sort":[{"field":"relevance"}]}""").sort).containsExactly(QuerySort(QuerySortField.RELEVANCE, true))
        assertThat(parse("""{"sort":[{"field":"relevance","direction":"asc"}]}""").sort)
            .containsExactly(QuerySort(QuerySortField.RELEVANCE, false))
    }

    @ParameterizedTest
    @EnumSource
    fun `every fixed field has its name`(field: Fixed) {
        assertThat(condition("""{"field":"${field.key}","op":"empty"}""")).isEqualTo(Condition(field, QueryOp.EMPTY))
    }

    @Test
    fun `fixed field names, operators and sort fields are those of the spec`() {
        assertThat(Fixed.entries.map { it.key }).containsExactlyInAnyOrder(
            "project",
            "type",
            "status",
            "owner",
            "reporter",
            "statusCategory",
            "number",
            "priority",
            "title",
            "parent",
            "text",
            "changed",
        )
        assertThat(QueryOp.entries.map { it.key }).containsExactlyInAnyOrder(
            "eq",
            "ne",
            "in",
            "notIn",
            "lt",
            "le",
            "gt",
            "ge",
            "contains",
            "under",
            "matches",
            "hasAny",
            "hasAll",
            "hasNone",
            "empty",
            "notEmpty",
        )
        assertThat(QuerySortField.entries.map { it.key })
            .containsExactlyInAnyOrder("number", "title", "priority", "statusCategory", "relevance")
    }

    @ParameterizedTest
    @EnumSource
    fun `every operator has its name`(op: QueryOp) {
        assertThat(condition("""{"field":"title","op":"${op.key}"}""").op).isEqualTo(op)
    }

    @Test
    fun `a custom field is named by its id`() {
        val field = condition("""{"field":"custom:$ID","op":"empty"}""").field
        assertThat(field).isEqualTo(QueryField.Custom(UUID.fromString(ID)))
        assertThat(field.key).isEqualTo("custom:$ID")
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "Number", "foo", "custom:", "custom:1-1-1-1-1", "custom: $ID", "CUSTOM:$ID", "a\\u0000b", "' OR 1=1 --"])
    fun `an unknown field answers like a missing custom field`(name: String) {
        val e = error("""{"where":{"not":{"field":"$name","op":"nonsense","value":[[]]}}}""")
        assertThat(listOf(e.key, e.status, e.path, e.problem)).containsExactly("query.fieldUnknown", 400, "where.not.field", null)
        assertThat(e.message).isEqualTo("query.fieldUnknown")
    }

    @Test
    fun `values keep their kind and all digits`() {
        fun value(raw: String) = condition("""{"field":"title","op":"eq","value":$raw}""").value
        assertThat(value("\" a \"")).isEqualTo(QueryValue.Text(" a "))
        assertThat(value("true")).isEqualTo(QueryValue.Flag(true))
        assertThat(value("0.1234567890123456789")).isEqualTo(QueryValue.Number(BigDecimal("0.1234567890123456789")))
        assertThat(value("123456789012345678901234567890"))
            .isEqualTo(QueryValue.Number(BigDecimal("123456789012345678901234567890")))
        assertThat(value("""{"today":-3}""")).isEqualTo(QueryValue.Today(-3))
        assertThat(value("null")).isEqualTo(QueryValue.None)
        assertThat(value("""["a",1,false,{"today":0}]""")).isEqualTo(
            QueryValue.Many(
                listOf(QueryValue.Text("a"), QueryValue.Number(BigDecimal.ONE), QueryValue.Flag(false), QueryValue.Today(0)),
            ),
        )
    }

    @Test
    fun `changed reads each of its parts`() {
        assertThat(change("""{"by":"agent"}""")).isEqualTo(QueryValue.Change(by = ActorKind.AGENT))
        assertThat(change("""{"by":"human","principal":"me"}"""))
            .isEqualTo(QueryValue.Change(ActorKind.HUMAN, QueryPerson.Me))
        assertThat(
            change("""{"by":"system","principal":"$ID","token":"$ID","from":"2026-01-01T00:00:00Z","to":"2026-01-02T01:00:00+01:00"}"""),
        ).isEqualTo(
            QueryValue.Change(
                ActorKind.SYSTEM,
                QueryPerson.Id(UUID.fromString(ID)),
                UUID.fromString(ID),
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-02T00:00:00Z"),
            ),
        )
        assertThat(change("""{"by":"agent","token":null}""")).isEqualTo(QueryValue.Change(by = ActorKind.AGENT))
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            "{'by':'Agent'} | where.value.by | invalidValue",
            "{'by':1} | where.value.by | wrongType",
            "{'principal':'you'} | where.value.principal | invalidValue",
            "{'token':'me'} | where.value.token | invalidValue",
            "{'from':'2026-01-01'} | where.value.from | invalidValue",
            "{'from':'2026-01-01T00:00:00'} | where.value.from | invalidValue",
            "{'to':5} | where.value.to | wrongType",
            "{'who':'agent'} | where.value | unknownProperty",
            "'agent' | where.value | wrongType",
            "[{'by':'agent'}] | where.value | wrongType",
        ],
    )
    fun `changed refuses wrong parts`(
        value: String,
        path: String,
        problem: String,
    ) = invalid("""{"where":{"field":"changed","op":"matches","value":${value.replace('\'', '"')}}}""", path, problem)

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        quoteCharacter = '`',
        value = [
            "[] | `` | wrongType",
            "null | `` | wrongType",
            "5 | `` | wrongType",
            "{'filter':1} | `` | unknownProperty",
            "{'where':[]} | where | wrongType",
            "{'where':'x'} | where | wrongType",
            "{'where':{}} | where | notANode",
            "{'where':{'xor':[]}} | where | notANode",
            "{'where':{'op':'eq','value':1}} | where | notANode",
            "{'where':{'and':[],'or':[]}} | where | notANode",
            "{'where':{'and':{}}} | where.and | wrongType",
            "{'where':{'and':null}} | where.and | wrongType",
            "{'where':{'and':[]}} | where.and | empty",
            "{'where':{'or':[]}} | where.or | empty",
            "{'where':{'and':[null]}} | where.and[0] | wrongType",
            "{'where':{'not':null}} | where.not | wrongType",
            "{'where':{'not':[]}} | where.not | wrongType",
            "{'where':{'field':'number','op':'eq','value':1,'and':[]}} | where | unknownProperty",
            "{'where':{'field':1,'op':'eq'}} | where.field | wrongType",
            "{'where':{'field':null,'op':'eq'}} | where.field | missing",
            "{'where':{'field':'number'}} | where.op | missing",
            "{'where':{'field':'number','op':null}} | where.op | missing",
            "{'where':{'field':'number','op':true}} | where.op | wrongType",
            "{'where':{'field':'number','op':'EQ'}} | where.op | unknownOperator",
            "{'where':{'field':'number','op':'eq','value':{}}} | where.value | unknownProperty",
            "{'where':{'field':'number','op':'eq','value':{'today':1,'x':1}}} | where.value | unknownProperty",
            "{'where':{'field':'number','op':'eq','value':{'today':null}}} | where.value.today | missing",
            "{'where':{'field':'number','op':'eq','value':{'today':'1'}}} | where.value.today | wrongType",
            "{'where':{'field':'number','op':'eq','value':{'today':1.0}}} | where.value.today | wrongType",
            "{'where':{'field':'number','op':'eq','value':{'today':99999999999}}} | where.value.today | outOfRange",
            "{'where':{'field':'number','op':'in','value':[1,[2]]}} | where.value[1] | wrongType",
            "{'where':{'field':'number','op':'in','value':[null]}} | where.value[0] | wrongType",
            "{'where':{'field':'number','op':'in','value':[1,{'today':'x'}]}} | where.value[1].today | wrongType",
            "{'sort':{}} | sort | wrongType",
            "{'sort':['number']} | sort[0] | wrongType",
            "{'sort':[{'field':'number'},{}]} | sort[1].field | missing",
            "{'sort':[{'field':'rank'}]} | sort[0].field | unknownSort",
            "{'sort':[{'field':5}]} | sort[0].field | wrongType",
            "{'sort':[{'field':'number','direction':'up'}]} | sort[0].direction | invalidValue",
            "{'sort':[{'field':'number','dir':'asc'}]} | sort[0] | unknownProperty",
            "{'limit':'5'} | limit | wrongType",
            "{'limit':5.0} | limit | wrongType",
            "{'limit':99999999999999999999} | limit | outOfRange",
            "{'after':5} | after | wrongType",
            "{'count':'true'} | count | wrongType",
        ],
    )
    fun `a wrong shape names its place and kind`(
        body: String,
        path: String,
        problem: String,
    ) = invalid(body.replace('\'', '"'), path, problem)

    @Test
    fun `the path leads through every kind of node`() {
        invalid(
            """{"where":{"and":[$LEAF,$LEAF,{"or":[{"not":{"field":"number","op":"in","value":[1,2,[]]}}]}]}}""",
            "where.and[2].or[0].not.value[2]",
            "wrongType",
        )
    }

    @Test
    fun `five levels are read, six are not`() {
        assertThat(parse("""{"where":${nested(4)}}""").where).isEqualTo(Not(Not(Not(Not(leaf)))))
        invalid("""{"where":${nested(5)}}""", "where.not.not.not.not.not", "tooDeep")
        invalid(
            """{"where":{"and":[{"or":[{"and":[{"or":[{"and":[$LEAF]}]}]}]}]}}""",
            "where.and[0].or[0].and[0].or[0].and[0]",
            "tooDeep",
        )
    }

    @Test
    fun `fifty conditions are read, also spread over groups, the next one is not`() {
        assertThat((parse("""{"where":${group("and", 50)}}""").where as And).children).hasSize(50)
        invalid("""{"where":${group("and", 51)}}""", "where.and[50]", "tooMany")
        parse("""{"where":{"or":[${group("and", 25)},${group("and", 25)}]}}""")
        invalid("""{"where":{"or":[${group("and", 25)},${group("and", 26)}]}}""", "where.or[1].and[25]", "tooMany")
    }

    @Test
    fun `text and changed together are read five times, the sixth is not`() {
        val text = """{"field":"text","op":"matches","value":"a"}"""
        val changed = """{"field":"changed","op":"matches","value":{"by":"agent"}}"""

        fun body(vararg conditions: String) = """{"where":{"and":[$LEAF,{"or":[${conditions.joinToString()}]}]}}"""
        parse(body(text, changed, text, changed, text))
        invalid(body(text, changed, text, changed, text, changed), "where.and[1].or[5]", "tooMany")
        invalid(body(changed, changed, changed, changed, changed, text), "where.and[1].or[5]", "tooMany")
    }

    @Test
    fun `a list takes a hundred values and a sort three fields`() {
        fun list(size: Int) = """{"where":{"field":"number","op":"in","value":${(1..size).toList()}}}"""
        assertThat(((parse(list(100)).where as Condition).value as QueryValue.Many).items).hasSize(100)
        invalid(list(101), "where.value", "tooMany")

        fun sort(size: Int) = """{"sort":[${List(size) { """{"field":"number"}""" }.joinToString()}]}"""
        assertThat(parse(sort(3)).sort).hasSize(3)
        invalid(sort(4), "sort", "tooMany")
    }

    @Test
    fun `a text takes two hundred code points`() {
        fun title(text: String) = """{"where":{"field":"title","op":"contains","value":"$text"}}"""
        listOf("a", EMOJI).forEach {
            assertThat((parse(title(it.repeat(200))).where as Condition).value).isEqualTo(QueryValue.Text(it.repeat(200)))
            invalid(title(it.repeat(201)), "where.value", "tooLong")
        }
        invalid("""{"where":{"field":"title","op":"in","value":["a","${"a".repeat(201)}"]}}""", "where.value[1]", "tooLong")
    }

    @ParameterizedTest
    @ValueSource(strings = ["\\u0000", "a\\u0000b", "\\uD83D", "a\\uDE00"])
    fun `text PostgreSQL cannot store is refused`(text: String) {
        invalid("""{"where":{"field":"title","op":"eq","value":"$text"}}""", "where.value", "invalidCharacters")
        invalid("""{"where":{"field":"changed","op":"matches","value":{"by":"$text"}}}""", "where.value.by", "invalidCharacters")
    }

    @Test
    fun `a cursor is passed on unread, the rules judge it`() {
        listOf("\\u0000" to "\u0000", "a\\uD83D" to "a\uD83D", "" to "").forEach { (json, text) ->
            assertThat(parse("""{"after":"$json"}""").after).isEqualTo(text)
        }
    }

    @Test
    fun `NUL in a name is just an unknown name`() {
        invalid("""{"where":{"and\u0000":[]}}""", "where", "notANode")
        invalid("""{"where\u0000":null}""", "", "unknownProperty")
    }

    @Test
    fun `a body ten thousand levels deep neither overflows nor costs time`() {
        listOf("not", "and").forEach { kind ->
            var node: JsonNode = json.readTree(LEAF)
            repeat(10_000) {
                val child = node
                node = nodes.objectNode().apply { if (kind == "not") set(kind, child) else set(kind, nodes.arrayNode().add(child)) }
            }
            val body = nodes.objectNode().apply { set("where", node) }
            val e = assertTimeoutPreemptively(Duration.ofSeconds(2)) { failure(body) }
            assertThat(e.problem?.key).isEqualTo("tooDeep")
        }
        var list: JsonNode = nodes.arrayNode()
        repeat(10_000) {
            val child = list
            list = nodes.arrayNode().add(child)
        }
        val body = json.readTree("""{"where":$LEAF}""")
        (body.get("where") as ObjectNode).set("value", list)
        assertThat(failure(body).path).isEqualTo("where.value[0]")
    }

    @Test
    fun `reading stops at the first condition too many`() {
        val children = nodes.arrayNode()
        repeat(50) { children.add(json.readTree(LEAF)) }
        repeat(100_000) { children.add("never read") }
        val body = nodes.objectNode().apply { set("where", nodes.objectNode().apply { set("and", children) }) }
        assertThat(failure(body).path).isEqualTo("where.and[50]")
    }

    @Test
    fun `deep text and duplicate fields already fail while reading JSON`() {
        val deep = """{"where":""" + """{"not":""".repeat(10_000) + LEAF + "}".repeat(10_001)
        assertThatThrownBy { json.readTree(deep) }.isInstanceOf(JacksonException::class.java)
        listOf("""{"limit":1,"limit":2}""", """{"where":{"field":"number","field":"title","op":"empty"}}""").forEach {
            assertThatThrownBy { json.readTree(it) }.isInstanceOf(JacksonException::class.java)
        }
    }

    @Test
    fun `a huge number is read without being written out and an inexact one is refused`() {
        assertTimeoutPreemptively(Duration.ofSeconds(2)) {
            assertThat(condition("""{"field":"number","op":"eq","value":1e999999999}""").value)
                .isEqualTo(QueryValue.Number(BigDecimal("1e999999999")))
            invalid("""{"limit":1e999999999}""", "limit", "wrongType")
        }
        val inexact = JsonMapper().readTree("""{"where":{"field":"number","op":"eq","value":0.1}}""")
        assertThat(failure(inexact).path).isEqualTo("where.value")
    }

    @Test
    fun `no error repeats text of the request`() {
        val secret = "geheim"
        listOf(
            """{"$secret":1}""",
            """{"where":{"$secret":1}}""",
            """{"where":{"field":"$secret","op":"eq"}}""",
            """{"where":{"field":"title","op":"$secret"}}""",
            """{"where":{"field":"changed","op":"matches","value":{"from":"$secret"}}}""",
            """{"where":{"field":"title","op":"eq","value":{"$secret":1}}}""",
            """{"sort":[{"field":"$secret"}]}""",
            """{"sort":[{"field":"title","direction":"$secret"}]}""",
        ).forEach { body ->
            val e = error(body)
            assertThat("$e ${e.path} ${e.problem?.key}").doesNotContain(secret)
            assertThat(e.cause).isNull()
        }
    }

    /** Die Beschreibung der Schnittstelle nennt genau die Felder, die der Leser kennt: Er nimmt jedes, liest es auch und kennt kein weiteres. */
    @Test
    fun `the parser reads every field of the schemas and no other`() {
        val everywhere = { body: String -> body }
        val inWhere = { node: String -> """{"where":$node}""" }
        val changed = { value: String -> """{"where":{"field":"changed","op":"matches","value":$value}}""" }
        val inSort = { value: String -> """{"sort":[$value]}""" }
        val bodies =
            listOf(
                Triple(SearchBody, """{"where":$LEAF,"sort":[],"limit":5,"after":"x","count":true}""", everywhere),
                Triple(ConditionBody, LEAF, inWhere),
                Triple(AndBody, """{"and":[$LEAF]}""", inWhere),
                Triple(OrBody, """{"or":[$LEAF]}""", inWhere),
                Triple(NotBody, """{"not":$LEAF}""", inWhere),
                Triple(TodayBody, """{"today":3}""") { value -> """{"where":{"field":"custom:$ID","op":"eq","value":$value}}""" },
                Triple(SortBody, """{"field":"title","direction":"desc"}""", inSort),
                Triple(
                    ChangeBody,
                    """{"by":"agent","principal":"me","token":"$ID","from":"2026-01-01T00:00:00Z","to":"2026-01-02T00:00:00Z"}""",
                    changed,
                ),
            )
        for ((schema, valid, wrap) in bodies) {
            val node = json.readTree(valid) as ObjectNode
            assertThat(node.propertyNames()).describedAs(schema.schemaName).containsExactlyInAnyOrderElementsOf(schema.fieldNames)
            parse(wrap(valid))
            error(wrap("${node.deepCopy().put("nope", 1)}"))
            for (name in schema.fieldNames) error(wrap("${node.deepCopy().apply { putObject(name).put("nope", 1) }}"))
        }
    }

    private fun nested(nots: Int) = """{"not":""".repeat(nots) + LEAF + "}".repeat(nots)

    private fun group(
        kind: String,
        size: Int,
    ) = """{"$kind":[${List(size) { LEAF }.joinToString()}]}"""

    private fun parse(body: String) = QueryParser.parse(json.readTree(body))

    private fun condition(node: String): Condition = parse("""{"where":$node}""").where.let { it as QueryNode as Condition }

    private fun change(value: String) = condition("""{"field":"changed","op":"matches","value":$value}""").value

    private fun failure(body: JsonNode): QueryException =
        catchThrowableOfType(QueryException::class.java) { QueryParser.parse(body) }.also { assertThat(it).isNotNull() }

    private fun error(body: String) = failure(json.readTree(body))

    private fun invalid(
        body: String,
        path: String,
        problem: String,
    ) {
        val e = error(body)
        assertThat(listOf(e.key, e.status, e.path, e.problem?.key)).containsExactly("query.invalid", 400, path, problem)
    }
}
