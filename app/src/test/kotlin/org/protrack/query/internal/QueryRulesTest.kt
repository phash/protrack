package org.protrack.query.internal

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.common.ActorKind
import org.protrack.query.QueryDataType
import org.protrack.query.QueryException
import org.protrack.query.QueryField
import org.protrack.query.QueryField.Fixed
import org.protrack.query.QueryFieldInfo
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
import org.protrack.query.internal.CheckedQuery.QueryRules
import org.protrack.workflow.StatusCategory
import org.protrack.workitem.FieldType
import org.protrack.workitem.FieldValidation
import org.protrack.workitem.OptionRef
import org.protrack.workitem.WorkItemException
import org.protrack.workitem.internal.FieldValues
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import java.lang.reflect.Modifier
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class QueryRulesTest {
    private val id = UUID.fromString("00000000-0000-4000-8000-00000000000a")
    private val other = UUID.fromString("00000000-0000-4000-8000-00000000000b")
    private val red = OptionRef(UUID.fromString("00000000-0000-4000-8000-0000000000c1"), "Rot", 0, false)
    private val old = OptionRef(UUID.fromString("00000000-0000-4000-8000-0000000000c2"), "Alt", 1, true)
    private val custom = FieldType.entries.associateWith { UUID(1, it.ordinal.toLong()) }
    private val fields =
        Fixed.entries.map { QueryFieldInfo.fixed(it) } +
            custom.map { (type, id) ->
                val hasOptions = type == FieldType.SELECT || type == FieldType.MULTI_SELECT
                QueryFieldInfo.custom(id, type, inProject = true, if (hasOptions) listOf(red, old) else emptyList())
            }

    // Tabelle aus Spec 5.2 als Text, unabhängig von den Mengen im Programm.
    private val opsByField =
        mapOf(
            Fixed.PROJECT to "eq ne in notIn",
            Fixed.TYPE to "eq ne in notIn",
            Fixed.STATUS to "eq ne in notIn",
            Fixed.REPORTER to "eq ne in notIn",
            Fixed.OWNER to "eq ne in notIn empty notEmpty",
            Fixed.STATUS_CATEGORY to "eq ne in notIn",
            Fixed.NUMBER to "eq ne lt le gt ge in",
            Fixed.PRIORITY to "eq ne lt le gt ge in empty notEmpty",
            Fixed.TITLE to "contains eq",
            Fixed.PARENT to "eq empty notEmpty under",
            Fixed.TEXT to "matches",
            Fixed.CHANGED to "matches",
        )
    private val opsByType =
        mapOf(
            FieldType.TEXT to "contains eq empty notEmpty",
            FieldType.NUMBER to "eq ne lt le gt ge in empty notEmpty",
            FieldType.DATE to "eq ne lt le gt ge in empty notEmpty",
            FieldType.BOOLEAN to "eq ne empty notEmpty",
            FieldType.SELECT to "eq ne in notIn empty notEmpty",
            FieldType.MULTI_SELECT to "hasAny hasAll hasNone empty notEmpty",
            FieldType.USER to "eq ne in notIn empty notEmpty",
        )

    @ParameterizedTest
    @EnumSource
    fun `a fixed field takes exactly the operators of the spec`(field: Fixed) = takesExactly(field, opsByField.getValue(field))

    @ParameterizedTest
    @EnumSource
    fun `a custom field takes exactly the operators of its type`(type: FieldType) = takesExactly(field(type), opsByType.getValue(type))

    @ParameterizedTest
    @EnumSource
    fun `across projects a custom field has neither ranges nor contains`(type: FieldType) {
        val inProject = opsByType.getValue(type).split(' ')
        val across = inProject - setOf("lt", "le", "gt", "ge", "contains")
        val info = QueryFieldInfo.custom(custom.getValue(type), type, inProject = false)
        assertThat(info.ops.map { it.key }).containsExactlyInAnyOrderElementsOf(across)
        (inProject - across.toSet()).forEach { op ->
            val query = WorkItemQuery(Condition(info.field, QueryOp.fromKey(op)!!, text("a")))
            val e = catchThrowableOfType(QueryException::class.java) { QueryRules.check(query, listOf(info)) }
            assertThat(listOf(e.key, e.status, e.path, e.problem?.key))
                .containsExactly("query.invalid", 400, "where.op", "operatorNotAllowed")
        }
    }

    @Test
    fun `ids are read for project, type, status and parent`() {
        listOf(Fixed.PROJECT, Fixed.TYPE, Fixed.STATUS, Fixed.PARENT).forEach { field ->
            assertThat(value(field, QueryOp.EQ, text("$id"))).isEqualTo(CheckedValue.Ids(listOf(id)))
            listOf(text("me"), text("1-1-1-1-1"), text(""), number("1"), QueryValue.Flag(true), QueryValue.Today(0)).forEach {
                invalid(field, QueryOp.EQ, it, "where.value", "invalidValue")
            }
        }
        assertThat(value(Fixed.PROJECT, QueryOp.IN, many(text("$id"), text("$other"), text("$id".uppercase()))))
            .isEqualTo(CheckedValue.Ids(listOf(id, other)))
    }

    @Test
    fun `an id nobody knows is no error, so an invisible one cannot be told apart`() {
        val visible = QueryFieldInfo.fixed(Fixed.PROJECT, listOf(OptionRef(id, "Sichtbar", 0, false)))
        val query = WorkItemQuery(Condition(Fixed.PROJECT, QueryOp.EQ, text("$other")))
        assertThat((QueryRules.check(query, listOf(visible)).where as CheckedNode.Condition).value)
            .isEqualTo(CheckedValue.Ids(listOf(other)))
    }

    @Test
    fun `users are ids or me`() {
        listOf(Fixed.OWNER, Fixed.REPORTER, field(FieldType.USER)).forEach { field ->
            assertThat(value(field, QueryOp.EQ, text("me"))).isEqualTo(CheckedValue.People(listOf(QueryPerson.Me)))
            assertThat(value(field, QueryOp.NOT_IN, many(text("$id"), text("me"), text("me"))))
                .isEqualTo(CheckedValue.People(listOf(QueryPerson.Id(id), QueryPerson.Me)))
            listOf(text("ME"), text("you"), number("1")).forEach { invalid(field, QueryOp.EQ, it, "where.value", "invalidValue") }
        }
    }

    @Test
    fun `status categories have fixed names`() {
        assertThat(value(Fixed.STATUS_CATEGORY, QueryOp.IN, many(text("open"), text("in_progress"), text("done"))))
            .isEqualTo(CheckedValue.Categories(StatusCategory.entries))
        listOf(text("OPEN"), text("closed"), number("1")).forEach {
            invalid(Fixed.STATUS_CATEGORY, QueryOp.EQ, it, "where.value", "invalidValue")
        }
    }

    @Test
    fun `number and priority take whole numbers up to the limits of long`() {
        listOf(Fixed.NUMBER, Fixed.PRIORITY).forEach { field ->
            listOf(Long.MIN_VALUE, -1, 0, Long.MAX_VALUE).forEach {
                assertThat(value(field, QueryOp.GE, number("$it"))).isEqualTo(CheckedValue.Integers(listOf(it)))
            }
            assertTimeoutPreemptively(Duration.ofSeconds(2)) {
                listOf("9223372036854775808", "-9223372036854775809", "1.5", "1.0", "1e999999999", "1e-999999999").forEach {
                    invalid(field, QueryOp.EQ, number(it), "where.value", "invalidValue")
                }
            }
            invalid(field, QueryOp.EQ, text("1"), "where.value", "invalidValue")
        }
    }

    @Test
    fun `text is taken as it is but never blank`() {
        listOf(Fixed.TITLE, field(FieldType.TEXT)).forEach { field ->
            listOf(QueryOp.CONTAINS, QueryOp.EQ).forEach { op ->
                assertThat(value(field, op, text(" %_' OR 1=1 -- "))).isEqualTo(CheckedValue.Text(" %_' OR 1=1 -- "))
                invalid(field, op, text(""), "where.value", "empty")
                invalid(field, op, text(" \t"), "where.value", "empty")
                invalid(field, op, number("1"), "where.value", "invalidValue")
            }
        }
    }

    @Test
    fun `a blank search text has its own error`() {
        assertThat(value(Fixed.TEXT, QueryOp.MATCHES, text("KEY-12"))).isEqualTo(CheckedValue.Text("KEY-12"))
        val e = failure(WorkItemQuery(Condition(Fixed.TEXT, QueryOp.MATCHES, text("  "))))
        assertThat(listOf(e.key, e.status, e.path, e.problem)).containsExactly("query.textEmpty", 400, "where.value", null)
        invalid(Fixed.TEXT, QueryOp.MATCHES, number("1"), "where.value", "invalidValue")
    }

    @Test
    fun `text is measured and checked here too, for queries that were not read from JSON`() {
        value(Fixed.TITLE, QueryOp.EQ, text("a".repeat(200)))
        invalid(Fixed.TITLE, QueryOp.EQ, text("a".repeat(201)), "where.value", "tooLong")
        invalid(Fixed.TITLE, QueryOp.EQ, text("a\u0000"), "where.value", "invalidCharacters")
    }

    @Test
    fun `yes or no takes only booleans`() {
        assertThat(value(field(FieldType.BOOLEAN), QueryOp.EQ, QueryValue.Flag(false))).isEqualTo(CheckedValue.Flag(false))
        listOf(text("true"), number("0")).forEach {
            invalid(field(FieldType.BOOLEAN), QueryOp.EQ, it, "where.value", "invalidValue")
        }
    }

    @Test
    fun `options must belong to the field, archived ones count`() {
        assertThat(value(field(FieldType.SELECT), QueryOp.EQ, text("${old.id}"))).isEqualTo(CheckedValue.Ids(listOf(old.id)))
        assertThat(value(field(FieldType.MULTI_SELECT), QueryOp.HAS_ALL, many(text("${red.id}"), text("${old.id}"))))
            .isEqualTo(CheckedValue.Ids(listOf(red.id, old.id)))
        invalid(field(FieldType.SELECT), QueryOp.EQ, text("$id"), "where.value", "unknownOption")
        invalid(field(FieldType.SELECT), QueryOp.EQ, text("Rot"), "where.value", "invalidValue")
        invalid(field(FieldType.MULTI_SELECT), QueryOp.HAS_ANY, many(text("${red.id}"), text("$id")), "where.value[1]", "unknownOption")
    }

    @Test
    fun `dates are days or relative to today`() {
        val date = field(FieldType.DATE)
        assertThat(value(date, QueryOp.EQ, text("2024-02-29"))).isEqualTo(CheckedValue.Days(listOf(QueryDay.On(LocalDate.of(2024, 2, 29)))))
        listOf(-3650, 0, 3650).forEach {
            assertThat(value(date, QueryOp.LT, QueryValue.Today(it))).isEqualTo(CheckedValue.Days(listOf(QueryDay.Today(it))))
        }
        listOf(-3651, 3651, Int.MIN_VALUE).forEach {
            invalid(date, QueryOp.LT, QueryValue.Today(it), "where.value", "outOfRange")
        }
        invalid(Fixed.NUMBER, QueryOp.EQ, QueryValue.Today(0), "where.value", "invalidValue")
    }

    /** Wert wie am Ticket: Die Regeln stehen in zwei Modulen und dürfen nicht auseinanderlaufen. */
    @ParameterizedTest
    @ValueSource(
        strings = [
            "0", "-0.0", "0e999999999", "1", "1.50", "-1.5", "1e2", "0.000001", "0.0000001", "1.0000000",
            "123456789012345", "1234567890123456", "999999999999999.5", "123456789.123456", "123456789.1234567",
            "1e14", "1e15", "1e-6", "1e-7", "1e999999999", "1e-999999999",
        ],
    )
    fun `custom numbers follow the rules of ticket values`(raw: String) {
        val stored = stored(FieldType.NUMBER) { it.numberNode(BigDecimal(raw)) }
        val condition = Condition(field(FieldType.NUMBER), QueryOp.EQ, number(raw))
        assertTimeoutPreemptively(Duration.ofSeconds(2)) {
            if (stored == null) {
                invalid(condition, "where.value", "invalidValue")
            } else {
                assertThat(checked(condition).value).isEqualTo(CheckedValue.Numbers(listOf(stored.decimalValue())))
            }
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "2026-01-01", "0001-01-01", "9999-12-31", "0000-01-01", "2025-02-29", "2026-1-1", "+12026-01-01",
            "", "today", "2026-01-01T00:00:00Z",
        ],
    )
    fun `custom dates follow the rules of ticket values`(raw: String) {
        val stored = stored(FieldType.DATE) { it.stringNode(raw) }
        val condition = Condition(field(FieldType.DATE), QueryOp.EQ, text(raw))
        if (stored == null) {
            invalid(condition, "where.value", "invalidValue")
        } else {
            assertThat(checked(condition).value)
                .isEqualTo(CheckedValue.Days(listOf(QueryDay.On(LocalDate.parse(stored.stringValue())))))
        }
    }

    @Test
    fun `equal numbers in a list count once`() {
        assertThat(value(field(FieldType.NUMBER), QueryOp.IN, many(number("1.0"), number("1"), number("0.10"))))
            .isEqualTo(CheckedValue.Numbers(listOf(BigDecimal("1"), BigDecimal("0.1"))))
    }

    @Test
    fun `lists and single values do not replace each other`() {
        invalid(Fixed.NUMBER, QueryOp.EQ, many(number("1")), "where.value", "wrongType")
        invalid(Fixed.NUMBER, QueryOp.IN, number("1"), "where.value", "wrongType")
        invalid(Fixed.NUMBER, QueryOp.IN, many(), "where.value", "empty")
        invalid(Fixed.NUMBER, QueryOp.IN, many(number("1"), many()), "where.value[1]", "invalidValue")
        invalid(Fixed.NUMBER, QueryOp.IN, many(number("1"), text("x")), "where.value[1]", "invalidValue")
    }

    @Test
    fun `a list takes a hundred values`() {
        fun list(size: Int) = QueryValue.Many((1..size).map { number("$it") })
        assertThat((value(Fixed.NUMBER, QueryOp.IN, list(100)) as CheckedValue.Integers).numbers).hasSize(100)
        invalid(Fixed.NUMBER, QueryOp.IN, list(101), "where.value", "tooMany")
    }

    @Test
    fun `a value is missing or unexpected`() {
        invalid(Fixed.NUMBER, QueryOp.EQ, QueryValue.None, "where.value", "missing")
        invalid(Fixed.OWNER, QueryOp.EMPTY, text("me"), "where.value", "unexpectedValue")
        assertThat(value(Fixed.OWNER, QueryOp.NOT_EMPTY, QueryValue.None)).isEqualTo(CheckedValue.None)
    }

    @Test
    fun `changed needs at least one part and a period that can hold something`() {
        val early = Instant.parse("2026-01-01T00:00:00Z")
        val parts =
            listOf(
                QueryValue.Change(by = ActorKind.AGENT),
                QueryValue.Change(principal = QueryPerson.Me),
                QueryValue.Change(token = id),
                QueryValue.Change(from = early),
                QueryValue.Change(to = early),
                QueryValue.Change(from = early, to = early.plusNanos(1)),
            )
        parts.forEach { assertThat(value(Fixed.CHANGED, QueryOp.MATCHES, it)).isEqualTo(CheckedValue.Change(it)) }
        invalid(Fixed.CHANGED, QueryOp.MATCHES, QueryValue.Change(), "where.value", "empty")
        invalid(Fixed.CHANGED, QueryOp.MATCHES, text("agent"), "where.value", "invalidValue")
        invalid(Fixed.CHANGED, QueryOp.MATCHES, QueryValue.Change(from = early, to = early), "where.value.to", "outOfRange")
    }

    @Test
    fun `times lie in the years 1 to 9999`() {
        val first = Instant.parse("0001-01-01T00:00:00Z")
        val end = Instant.parse("+10000-01-01T00:00:00Z")
        value(Fixed.CHANGED, QueryOp.MATCHES, QueryValue.Change(from = first, to = end.minusNanos(1)))
        invalid(Fixed.CHANGED, QueryOp.MATCHES, QueryValue.Change(from = first.minusNanos(1)), "where.value.from", "outOfRange")
        invalid(Fixed.CHANGED, QueryOp.MATCHES, QueryValue.Change(to = end), "where.value.to", "outOfRange")
        invalid(Fixed.CHANGED, QueryOp.MATCHES, QueryValue.Change(from = Instant.MIN), "where.value.from", "outOfRange")
    }

    @Test
    fun `a field that is not offered is unknown before anything else is looked at`() {
        val missing = QueryField.Custom(id)
        listOf(QueryValue.None, text("$id"), many()).forEach { value ->
            QueryOp.entries.forEach { op ->
                val e = failure(WorkItemQuery(And(listOf(leaf, Condition(missing, op, value)))))
                assertThat(listOf(e.key, e.status, e.path, e.problem))
                    .containsExactly("query.fieldUnknown", 400, "where.and[1].field", null)
            }
        }
        val e =
            catchThrowableOfType(QueryException::class.java) {
                QueryRules.check(WorkItemQuery(leaf), listOf(QueryFieldInfo.fixed(Fixed.TITLE)))
            }
        assertThat(e.key).isEqualTo("query.fieldUnknown")
    }

    @Test
    fun `the tree keeps its shape and its type information`() {
        val query = WorkItemQuery(And(listOf(leaf, Or(listOf(Not(leaf), Condition(field(FieldType.DATE), QueryOp.EMPTY))))), count = true)
        val checked = QueryRules.check(query, fields)

        fun number(path: String) =
            CheckedNode.Condition(Fixed.NUMBER, Fixed.NUMBER.dataType, QueryOp.EQ, CheckedValue.Integers(listOf(1)), path)
        val empty =
            CheckedNode.Condition(field(FieldType.DATE), QueryDataType.DATE, QueryOp.EMPTY, CheckedValue.None, "where.and[1].or[1]")
        val or = CheckedNode.Or(listOf(CheckedNode.Not(number("where.and[1].or[0].not")), empty))
        assertThat(checked.where).isEqualTo(CheckedNode.And(listOf(number("where.and[0]"), or)))
        assertThat(checked.count).isTrue()
        assertThat(QueryRules.check(WorkItemQuery(), emptyList()).where).isNull()
    }

    @Test
    fun `the bounds of the tree hold for queries that were not read from JSON`() {
        check(WorkItemQuery(nested(4)))
        invalid(WorkItemQuery(nested(5)), "where.not.not.not.not.not", "tooDeep")
        invalid(WorkItemQuery(nested(100_000)), "where.not.not.not.not.not", "tooDeep")
        check(WorkItemQuery(And(List(50) { leaf })))
        invalid(WorkItemQuery(And(List(51) { leaf })), "where.and[50]", "tooMany")
        invalid(WorkItemQuery(Or(listOf(And(List(25) { leaf }), And(List(26) { leaf })))), "where.or[1].and[25]", "tooMany")
        invalid(WorkItemQuery(And(emptyList())), "where.and", "empty")
        invalid(WorkItemQuery(Not(Or(emptyList()))), "where.not.or", "empty")
    }

    @Test
    fun `text and changed together are allowed five times`() {
        val text = Condition(Fixed.TEXT, QueryOp.MATCHES, text("a"))
        val changed = Condition(Fixed.CHANGED, QueryOp.MATCHES, QueryValue.Change(by = ActorKind.AGENT))
        check(WorkItemQuery(And(listOf(leaf, text, changed, text, changed, text))))
        invalid(WorkItemQuery(And(listOf(leaf, text, changed, text, changed, text, changed))), "where.and[6]", "tooMany")
        invalid(WorkItemQuery(And(listOf(Or(List(5) { changed }), Not(text)))), "where.and[1].not", "tooMany")
    }

    @Test
    fun `every checked condition knows its place`() {
        val tree = And(listOf(leaf, Or(listOf(Not(leaf), Condition(Fixed.OWNER, QueryOp.EMPTY)))))

        fun paths(node: CheckedNode): List<String> =
            when (node) {
                is CheckedNode.And -> node.children.flatMap(::paths)
                is CheckedNode.Or -> node.children.flatMap(::paths)
                is CheckedNode.Not -> paths(node.child)
                is CheckedNode.Condition -> listOf(node.path)
            }
        val checked = check(WorkItemQuery(tree)).where!!
        assertThat(paths(checked)).containsExactly("where.and[0]", "where.and[1].or[0].not", "where.and[1].or[1]")
        assertThat(checked(leaf).path).isEqualTo("where")
    }

    @Test
    fun `a page has one to two hundred rows`() {
        listOf(1, 200).forEach { assertThat(check(WorkItemQuery(limit = it)).limit).isEqualTo(it) }
        listOf(0, -1, 201).forEach { invalid(WorkItemQuery(limit = it), "limit", "outOfRange") }
    }

    @Test
    fun `a cursor that no page ever returned is invalid`() {
        assertThat(check(WorkItemQuery(after = "a".repeat(4000))).after).hasSize(4000)
        listOf("", "a".repeat(4001), "\u0000", "a\u0000b", "a\uD83D", "\uDE00a").forEach {
            val e = failure(WorkItemQuery(after = it))
            assertThat(listOf(e.key, e.status, e.path, e.problem)).containsExactly("query.cursorInvalid", 400, "after", null)
        }
    }

    @Test
    fun `at most three different sort fields`() {
        val sort = listOf(QuerySort(QuerySortField.NUMBER), QuerySort(QuerySortField.TITLE, true), QuerySort(QuerySortField.PRIORITY))
        assertThat(check(WorkItemQuery(sort = sort)).sort).isEqualTo(sort)
        invalid(WorkItemQuery(sort = sort + QuerySort(QuerySortField.STATUS_CATEGORY)), "sort", "tooMany")
        invalid(WorkItemQuery(sort = sort.take(2) + QuerySort(QuerySortField.TITLE)), "sort[2].field", "duplicateSort")
    }

    @Test
    fun `relevance needs exactly one text that must match, stands alone and descends`() {
        val text = Condition(Fixed.TEXT, QueryOp.MATCHES, text("Fehler"))
        val relevance = QuerySort(QuerySortField.RELEVANCE)
        listOf(text, And(listOf(leaf, text)), And(listOf(Or(listOf(leaf, leaf)), And(listOf(text))))).forEach {
            assertThat(check(WorkItemQuery(it, listOf(relevance))).sort).containsExactly(relevance)
        }
        listOf(
            null,
            leaf,
            Not(text),
            And(listOf(leaf, Not(text))),
            Or(listOf(text)),
            And(listOf(leaf, Or(listOf(leaf, text)))),
            And(listOf(text, text)),
            And(listOf(text, Not(text))),
            And(listOf(text, Or(listOf(leaf, text)))),
        ).forEach {
            invalid(WorkItemQuery(it, listOf(relevance)), "sort[0].field", "relevanceNotAllowed")
        }
        invalid(WorkItemQuery(text, listOf(relevance, QuerySort(QuerySortField.NUMBER))), "sort[0].field", "relevanceNotAllowed")
        invalid(WorkItemQuery(text, listOf(QuerySort(QuerySortField.NUMBER), relevance)), "sort[1].field", "relevanceNotAllowed")
        invalid(WorkItemQuery(text, listOf(relevance.copy(descending = false))), "sort[0].direction", "relevanceNotAllowed")
    }

    @Test
    fun `nobody else creates a checked query or changes one afterwards`() {
        val constructors = CheckedQuery::class.java.declaredConstructors.filterNot { it.isSynthetic }
        assertThat(constructors).isNotEmpty().allMatch { Modifier.isPrivate(it.modifiers) }
        assertThat(CheckedQuery::class.java.methods.map { it.name }).doesNotContain("copy")

        val children = mutableListOf<QueryNode>(leaf)
        val sort = mutableListOf(QuerySort(QuerySortField.NUMBER))
        val checked = check(WorkItemQuery(And(children), sort))
        children.clear()
        sort.clear()
        assertThat((checked.where as CheckedNode.And).children).hasSize(1)
        assertThat(checked.sort).hasSize(1)
    }

    private val leaf = Condition(Fixed.NUMBER, QueryOp.EQ, number("1"))

    private fun field(type: FieldType) = QueryField.Custom(custom.getValue(type))

    private fun text(text: String) = QueryValue.Text(text)

    private fun number(number: String) = QueryValue.Number(BigDecimal(number))

    private fun many(vararg items: QueryValue) = QueryValue.Many(items.toList())

    private fun nested(nots: Int): QueryNode = (1..nots).fold(leaf as QueryNode) { node, _ -> Not(node) }

    private fun stored(
        type: FieldType,
        input: (JsonNodeFactory) -> JsonNode,
    ) = try {
        FieldValues.parse(type, FieldValidation.None, emptyList(), input(JsonNodeFactory.instance), null)
    } catch (e: WorkItemException) {
        null
    }

    /** Ein erlaubter Vergleich scheitert ohne passenden Wert erst am Wert, ein verbotener immer am Vergleich. */
    private fun takesExactly(
        field: QueryField,
        ops: String,
    ) {
        val allowed = ops.split(' ').toSet()
        assertThat(
            fields
                .single { it.field == field }
                .ops
                .map { it.key },
        ).containsExactlyInAnyOrderElementsOf(allowed)
        QueryOp.entries.forEach { op ->
            val condition = Condition(field, op)
            when {
                op.key !in allowed -> invalid(condition, "where.op", "operatorNotAllowed")
                op == QueryOp.EMPTY || op == QueryOp.NOT_EMPTY -> assertThat(checked(condition).value).isEqualTo(CheckedValue.None)
                else -> invalid(condition, "where.value", "missing")
            }
        }
    }

    private fun check(query: WorkItemQuery) = QueryRules.check(query, fields)

    private fun checked(condition: Condition) = check(WorkItemQuery(condition)).where as CheckedNode.Condition

    private fun value(
        field: QueryField,
        op: QueryOp,
        value: QueryValue,
    ) = checked(Condition(field, op, value)).value

    private fun failure(query: WorkItemQuery): QueryException =
        catchThrowableOfType(QueryException::class.java) { check(query) }.also { assertThat(it).isNotNull() }

    private fun invalid(
        query: WorkItemQuery,
        path: String,
        problem: String,
    ) {
        val e = failure(query)
        assertThat(listOf(e.key, e.status, e.path, e.problem?.key)).containsExactly("query.invalid", 400, path, problem)
    }

    private fun invalid(
        condition: Condition,
        path: String,
        problem: String,
    ) = invalid(WorkItemQuery(condition), path, problem)

    private fun invalid(
        field: QueryField,
        op: QueryOp,
        value: QueryValue,
        path: String,
        problem: String,
    ) = invalid(Condition(field, op, value), path, problem)
}
