package org.protrack.workitem.internal

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.workitem.FieldType
import org.protrack.workitem.FieldValidation
import org.protrack.workitem.OptionRef
import org.protrack.workitem.WorkItemException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.cfg.JsonNodeFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.JsonNodeFactory
import tools.jackson.databind.node.ObjectNode
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

private const val EMOJI = "\uD83D\uDE00"

class FieldValuesTest {
    private val json = JsonMapper.builder().enable(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS).build()
    private val nodes = JsonNodeFactory.instance

    private val low = OptionRef(UUID.fromString("ffffffff-0000-4000-8000-00000000000a"), "Niedrig", 0, false)
    private val high = OptionRef(UUID.fromString("00000000-0000-4000-8000-00000000000b"), "Hoch", 1, false)
    private val old = OptionRef(UUID.fromString("00000000-0000-4000-8000-00000000000c"), "Alt", 2, true)
    private val options = listOf(high, old, low)

    @Test
    fun `field types have fixed keys`() {
        assertThat(FieldType.entries.map { it.key })
            .containsExactly("text", "number", "date", "boolean", "select", "multi_select", "user")
        assertThat(FieldType.entries.map { FieldType.fromKey(it.key) }).isEqualTo(FieldType.entries)
        assertThat(FieldType.fromKey("TEXT")).isNull()
    }

    @ParameterizedTest
    @EnumSource
    fun `null is empty`(type: FieldType) {
        assertThat(parse(type, nodes.nullNode())).isNull()
        assertThat(parse(type, nodes.missingNode())).isNull()
    }

    @ParameterizedTest
    @EnumSource
    fun `an object fits no type`(type: FieldType) {
        invalid(type, "{}")
        invalid(type, """{"a":1}""")
    }

    @Test
    fun `text stays as it is, blank text is empty`() {
        assertThat(parse(FieldType.TEXT, text(" Müller\n$EMOJI "))).isEqualTo(text(" Müller\n$EMOJI "))
        listOf("", "   ", "\t\n", "\u00A0").forEach { assertThat(parse(FieldType.TEXT, text(it))).isNull() }
    }

    @Test
    fun `text length counts code points`() {
        listOf("a", EMOJI).forEach {
            assertThat(parse(FieldType.TEXT, text(it.repeat(2000)))).isEqualTo(text(it.repeat(2000)))
            invalid(FieldType.TEXT, text(it.repeat(2001)))
            assertThat(parse(FieldType.TEXT, text(it.repeat(3)), FieldValidation.Text(3))).isEqualTo(text(it.repeat(3)))
            invalid(FieldType.TEXT, text(it.repeat(4)), FieldValidation.Text(3))
        }
    }

    @Test
    fun `text PostgreSQL cannot store is refused`() {
        listOf("\u0000", "a\u0000b", "\uD83D", "a\uDE00", "\uDE00\uD83D").forEach { invalid(FieldType.TEXT, text(it)) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["1", "1.5", "true", "[]", "[\"a\"]"])
    fun `text takes only strings`(input: String) = invalid(FieldType.TEXT, input)

    @ParameterizedTest
    @CsvSource(
        "0, 0",
        "-0, 0",
        "-0.0, 0",
        "0e999999999, 0",
        "0.1, 0.1",
        "-1.50, -1.5",
        "1e2, 100",
        "1.000000000, 1",
        "0.000001, 0.000001",
        "1e-6, 0.000001",
        "2147483648, 2147483648",
        "123456789012345, 123456789012345",
        "-999999999999999, -999999999999999",
        "1e14, 100000000000000",
        "123456789.123456, 123456789.123456",
        "12345678901234.5, 12345678901234.5",
    )
    fun `numbers are stored in plain normal form and survive writing and reading`(
        input: String,
        stored: String,
    ) {
        val value = parse(FieldType.NUMBER, json.readTree(input))
        assertThat(json.writeValueAsString(value)).isEqualTo(stored)
        assertThat(json.readTree(stored)).isEqualTo(value)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "1234567890123456", "1e15", "-1e15", "1234567890.123456", "0.1234567", "1e-7", "123456789012345.1",
            "\"1\"", "\"\"", "true", "[1]",
        ],
    )
    fun `numbers with too many digits and other forms are refused`(input: String) = invalid(FieldType.NUMBER, input)

    @ParameterizedTest
    @ValueSource(strings = ["1e999999999", "-1e999999999", "1e-999999999", "100e2147483647", "1.5e2147483647"])
    fun `huge exponents are refused quickly`(input: String) {
        assertTimeoutPreemptively(Duration.ofSeconds(2)) { invalid(FieldType.NUMBER, nodes.numberNode(BigDecimal(input))) }
    }

    /** Ein `double` hat seine Stellen womöglich schon verloren; NaN und unendlich haben gar keinen Dezimalwert. */
    @Test
    fun `numbers read as double are refused`() {
        listOf(0.1, 1.0, Double.NaN, Double.POSITIVE_INFINITY).forEach { invalid(FieldType.NUMBER, nodes.numberNode(it)) }
        invalid(FieldType.NUMBER, nodes.numberNode(0.5f))
    }

    @Test
    fun `numbers respect the range`() {
        val range = FieldValidation.Number(BigDecimal("-1.5"), BigDecimal("10"))
        listOf("-1.5", "0", "10", "1e1").forEach { assertThat(parse(FieldType.NUMBER, json.readTree(it), range)).isNotNull() }
        listOf("-1.500001", "10.000001").forEach { invalid(FieldType.NUMBER, json.readTree(it), range) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["2028-02-29", "0001-01-01", "9999-12-31"])
    fun `valid dates`(input: String) {
        assertThat(parse(FieldType.DATE, text(input))).isEqualTo(text(input))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", " ", "2027-02-29", "2026-1-1", "2026-13-01", "2026-04-31", "0000-01-01", "+12026-01-01", "-2026-01-01",
            "2026-01-01T00:00", " 2026-01-01", "2026-01-01\n", "٢٠٢٦-٠١-٠١", "25.12.2026",
        ],
    )
    fun `invalid dates`(input: String) = invalid(FieldType.DATE, text(input))

    @Test
    fun `dates respect the range and are strings`() {
        val range = FieldValidation.Date(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31))
        listOf("2026-01-01", "2026-12-31").forEach { assertThat(parse(FieldType.DATE, text(it), range)).isEqualTo(text(it)) }
        listOf("2025-12-31", "2027-01-01").forEach { invalid(FieldType.DATE, text(it), range) }
        invalid(FieldType.DATE, "20260101")
    }

    @Test
    fun `booleans are true or false`() {
        listOf("true", "false").forEach { assertThat(parse(FieldType.BOOLEAN, json.readTree(it))).isEqualTo(json.readTree(it)) }
        listOf("\"true\"", "0", "1", "\"\"", "[true]").forEach { invalid(FieldType.BOOLEAN, it) }
    }

    @Test
    fun `select takes the id of an option`() {
        assertThat(parse(FieldType.SELECT, id(high))).isEqualTo(id(high))
        assertThat(parse(FieldType.SELECT, text("${low.id}".uppercase()))).isEqualTo(id(low))
        listOf("", "Hoch", "1-1-1-1-1", "${UUID.randomUUID()}").forEach { invalid(FieldType.SELECT, text(it)) }
        listOf("1", "[\"${high.id}\"]").forEach { invalid(FieldType.SELECT, it) }
    }

    @Test
    fun `an archived option is only valid where it already stands`() {
        invalid(FieldType.SELECT, id(old))
        invalid(FieldType.SELECT, id(old), current = id(high))
        assertThat(parse(FieldType.SELECT, id(old), current = id(old))).isEqualTo(id(old))

        invalid(FieldType.MULTI_SELECT, ids(high, old))
        invalid(FieldType.MULTI_SELECT, ids(high, old), current = ids(high))
        assertThat(parse(FieldType.MULTI_SELECT, ids(old, high), current = ids(low, old))).isEqualTo(ids(high, old))
    }

    @Test
    fun `multi select is ordered by position and has no duplicates`() {
        assertThat(parse(FieldType.MULTI_SELECT, ids(high, low))).isEqualTo(ids(low, high))
        assertThat(parse(FieldType.MULTI_SELECT, json.readTree("[]"))).isNull()
        invalid(FieldType.MULTI_SELECT, ids(high, low, high))
        invalid(FieldType.MULTI_SELECT, """["${low.id}","${"${low.id}".uppercase()}"]""")
        invalid(FieldType.MULTI_SELECT, """["${low.id}","${UUID.randomUUID()}"]""")
        listOf("[null]", "[1]", "[[]]", "\"${low.id}\"", "\"\"").forEach { invalid(FieldType.MULTI_SELECT, it) }
    }

    @Test
    fun `options at the same position are ordered by id`() {
        val (first, second) = listOf(1, 2).map { OptionRef(UUID.fromString("00000000-0000-4000-8000-00000000000$it"), "O$it", 0, false) }
        for (options in listOf(listOf(first, second), listOf(second, first))) {
            val parsed = FieldValues.parse(FieldType.MULTI_SELECT, FieldValidation.None, options, ids(second, first), null)
            assertThat(parsed).isEqualTo(ids(first, second))
        }
    }

    @Test
    fun `user takes an id and leaves the account to the caller`() {
        val user = UUID.fromString("abcdef00-0000-4000-8000-000000000001")
        assertThat(parse(FieldType.USER, text("$user".uppercase()))).isEqualTo(text("$user"))
        listOf("", "max", "1-1-1-1-1", "$user ").forEach { invalid(FieldType.USER, text(it)) }
        invalid(FieldType.USER, "1")
    }

    @Test
    fun `validation is read and written as JSON`() {
        listOf(
            Triple(FieldType.TEXT, """{"maxLength":2000}""", FieldValidation.Text(2000)),
            Triple(FieldType.TEXT, "{}", FieldValidation.Text(null)),
            Triple(FieldType.NUMBER, """{"min":-0.5,"max":100}""", FieldValidation.Number(BigDecimal("-0.5"), BigDecimal("100"))),
            Triple(FieldType.NUMBER, """{"max":3}""", FieldValidation.Number(null, BigDecimal("3"))),
            Triple(FieldType.NUMBER, "{}", FieldValidation.Number(null, null)),
            Triple(
                FieldType.DATE,
                """{"earliest":"2026-01-01","latest":"2026-01-01"}""",
                FieldValidation.Date(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 1)),
            ),
            Triple(FieldType.BOOLEAN, "{}", FieldValidation.None),
            Triple(FieldType.USER, "{}", FieldValidation.None),
        ).forEach { (type, text, validation) ->
            assertThat(FieldValues.readValidation(type, json.readTree(text))).isEqualTo(validation)
            assertThat(json.writeValueAsString(FieldValues.writeValidation(validation))).isEqualTo(text)
        }
    }

    /** Die Beschreibung der Schnittstelle nennt genau die Felder, die der Leser nimmt: Jedes wirkt, und ein weiteres gibt es nicht. */
    @Test
    fun `every field of the schemas is read and no other`() {
        val bodies =
            listOf(
                Triple(FieldType.TEXT, TextValidation, """{"maxLength":5}"""),
                Triple(FieldType.NUMBER, NumberValidation, """{"min":1,"max":3}"""),
                Triple(FieldType.DATE, DateValidation, """{"earliest":"2026-01-01","latest":"2026-01-02"}"""),
            )
        for ((type, schema, text) in bodies) {
            val all = json.readTree(text) as ObjectNode
            assertThat(all.propertyNames()).describedAs("$type").containsExactlyInAnyOrderElementsOf(schema.fieldNames)
            val full = FieldValues.readValidation(type, all)
            for (name in schema.fieldNames) {
                val without = all.deepCopy().apply { remove(name) }
                assertThat(FieldValues.readValidation(type, without)).describedAs("$type without $name").isNotEqualTo(full)
            }
            val more = all.deepCopy().put("nope", 1)
            assertThat(catchThrowableOfType(WorkItemException::class.java) { FieldValues.readValidation(type, more) }).isNotNull()
        }
    }

    @Test
    fun `validation without limits may be missing, limits are normalized`() {
        assertThat(FieldValues.readValidation(FieldType.TEXT, null)).isEqualTo(FieldValidation.Text(null))
        assertThat(FieldValues.readValidation(FieldType.SELECT, nodes.nullNode())).isEqualTo(FieldValidation.None)
        assertThat(
            FieldValues.readValidation(FieldType.TEXT, json.readTree("""{"maxLength":null}""")),
        ).isEqualTo(FieldValidation.Text(null))
        assertThat(FieldValues.readValidation(FieldType.NUMBER, json.readTree("""{"min":1e2,"max":100.0}""")))
            .isEqualTo(FieldValidation.Number(BigDecimal("100"), BigDecimal("100")))
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "TEXT | []",
            "TEXT | \"x\"",
            "TEXT | {\"maxLength\":0}",
            "TEXT | {\"maxLength\":-1}",
            "TEXT | {\"maxLength\":2001}",
            "TEXT | {\"maxLength\":99999999999}",
            "TEXT | {\"maxLength\":1.5}",
            "TEXT | {\"maxLength\":\"5\"}",
            "TEXT | {\"min\":1}",
            "NUMBER | {\"min\":2,\"max\":1}",
            "NUMBER | {\"min\":1e999999999}",
            "NUMBER | {\"max\":0.1234567}",
            "NUMBER | {\"min\":\"1\"}",
            "NUMBER | {\"maxLength\":1}",
            "DATE | {\"earliest\":\"2026-01-02\",\"latest\":\"2026-01-01\"}",
            "DATE | {\"earliest\":\"2027-02-29\"}",
            "DATE | {\"latest\":20260101}",
            "BOOLEAN | {\"min\":1}",
            "SELECT | {\"x\":null}",
            "MULTI_SELECT | 1",
            "USER | false",
        ],
    )
    fun `invalid validation`(
        type: FieldType,
        input: String,
    ) {
        val e = catchThrowableOfType(WorkItemException::class.java) { FieldValues.readValidation(type, json.readTree(input)) }
        assertThat(e.key to e.status).isEqualTo("field.validationInvalid" to 400)
    }

    private fun parse(
        type: FieldType,
        input: JsonNode,
        validation: FieldValidation = FieldValidation.None,
        current: JsonNode? = null,
    ) = FieldValues.parse(type, validation, options, input, current)

    private fun invalid(
        type: FieldType,
        input: JsonNode,
        validation: FieldValidation = FieldValidation.None,
        current: JsonNode? = null,
    ) {
        val e = catchThrowableOfType(WorkItemException::class.java) { parse(type, input, validation, current) }
        assertThat(e).`as`("$type").isNotNull()
        assertThat(e.key to e.status).isEqualTo("field.valueInvalid" to 400)
    }

    private fun invalid(
        type: FieldType,
        input: String,
    ) = invalid(type, json.readTree(input))

    private fun text(value: String): JsonNode = nodes.stringNode(value)

    private fun id(option: OptionRef) = text("${option.id}")

    private fun ids(vararg options: OptionRef): JsonNode = nodes.arrayNode().apply { options.forEach { add("${it.id}") } }
}
