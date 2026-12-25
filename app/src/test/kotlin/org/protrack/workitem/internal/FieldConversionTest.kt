package org.protrack.workitem.internal

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.workitem.FieldType
import org.protrack.workitem.FieldType.BOOLEAN
import org.protrack.workitem.FieldType.DATE
import org.protrack.workitem.FieldType.MULTI_SELECT
import org.protrack.workitem.FieldType.NUMBER
import org.protrack.workitem.FieldType.SELECT
import org.protrack.workitem.FieldType.TEXT
import org.protrack.workitem.FieldType.USER
import org.protrack.workitem.OptionRef
import tools.jackson.databind.JsonNode
import tools.jackson.databind.cfg.JsonNodeFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.JsonNodeFactory
import java.util.UUID

class FieldConversionTest {
    private val json = JsonMapper.builder().enable(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS).build()
    private val nodes = JsonNodeFactory.instance

    private val red = OptionRef(UUID.randomUUID(), "Rot", 0, false)
    private val blue = OptionRef(UUID.randomUUID(), "Blau", 1, false)
    private val gone = OptionRef(UUID.randomUUID(), "Alt", 2, true)
    private val options = listOf(blue, gone, red)
    private val user = UUID.randomUUID()

    @Test
    fun `exactly the conversions of the specification are allowed`() {
        val allowed =
            setOf(
                NUMBER to TEXT,
                DATE to TEXT,
                BOOLEAN to TEXT,
                SELECT to TEXT,
                MULTI_SELECT to TEXT,
                USER to TEXT,
                TEXT to NUMBER,
                TEXT to DATE,
                TEXT to BOOLEAN,
                TEXT to SELECT,
                SELECT to MULTI_SELECT,
                MULTI_SELECT to SELECT,
            )
        val all = FieldType.entries.flatMap { from -> FieldType.entries.map { from to it } }
        assertThat(all.filter { (from, to) -> FieldConversion.allowed(from, to) }).containsExactlyInAnyOrderElementsOf(allowed)
        (all - allowed).forEach { (from, to) ->
            listOf(text("1"), id(red), json.readTree("true"), json.readTree("1"), ids(red)).forEach {
                assertThat(convert(from, to, it)).`as`("$from to $to").isEqualTo(Converted.Impossible)
            }
        }
    }

    @Test
    fun `values become text`() {
        becomes(NUMBER, TEXT, json.readTree("0.000001"), text("0.000001"))
        becomes(NUMBER, TEXT, json.readTree("1e2"), text("100"))
        becomes(NUMBER, TEXT, json.readTree("123456789012345"), text("123456789012345"))
        becomes(DATE, TEXT, text("2026-12-25"), text("2026-12-25"))
        becomes(BOOLEAN, TEXT, json.readTree("true"), text("true"))
        becomes(BOOLEAN, TEXT, json.readTree("false"), text("false"))
        becomes(SELECT, TEXT, id(red), text("Rot"))
        becomes(SELECT, TEXT, id(gone), text("Alt"))
        becomes(MULTI_SELECT, TEXT, ids(blue, gone, red), text("Rot, Blau, Alt"))
        becomes(USER, TEXT, text("$user"), text("Eva Muster"))
    }

    @Test
    fun `stored values that do not fit their type do not become text`() {
        impossible(NUMBER, TEXT, text("1"))
        impossible(DATE, TEXT, text("2027-02-29"))
        impossible(BOOLEAN, TEXT, text("true"))
        impossible(SELECT, TEXT, text("${UUID.randomUUID()}"))
        impossible(MULTI_SELECT, TEXT, nodes.arrayNode())
        impossible(MULTI_SELECT, TEXT, nodes.arrayNode().add("${red.id}").add("${UUID.randomUUID()}"))
        impossible(USER, TEXT, text("${UUID.randomUUID()}"))
        impossible(USER, TEXT, nodes.nullNode())
    }

    /** „Nicht umwandelbar“ hieße hier, dass die Migration einen gültigen Wert leert. */
    @Test
    fun `a number read as double is a programming error`() {
        listOf(nodes.numberNode(0.1), nodes.numberNode(0.1f)).forEach { node ->
            assertThatIllegalStateException().isThrownBy { convert(NUMBER, TEXT, node) }
        }
    }

    @Test
    fun `text of more than 2000 characters is impossible`() {
        val emoji = "\uD83D\uDE00"
        // 19 Namen zu 100 Zeichen und einer zu 62 ergeben mit 19 Trennungen zu je 2 Zeichen genau 2 000.
        val many = List(20) { OptionRef(UUID.randomUUID(), emoji.repeat(if (it == 19) 62 else 100), it, false) }
        val value = ids(*many.toTypedArray())
        val fits = FieldConversion.convert(MULTI_SELECT, TEXT, value, many, emptyMap())
        assertThat(fits).isEqualTo(Converted.Value(text(many.joinToString(", ") { it.name })))
        val longer = many.map { if (it.position == 19) it.copy(name = it.name + "x") else it }
        assertThat(FieldConversion.convert(MULTI_SELECT, TEXT, value, longer, emptyMap())).isEqualTo(Converted.Impossible)
    }

    @ParameterizedTest
    @CsvSource("1.5, 1.5", "-3, -3", "1.50, 1.5", "0, 0", "123456789012345, 123456789012345", "0.000001, 0.000001")
    fun `text becomes a number`(
        input: String,
        number: String,
    ) = becomes(TEXT, NUMBER, text(input), json.readTree(number))

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "1,5", " 1", "1 ", "+1", "01", ".5", "1.", "1e2", "1e999999999", "0x1", "NaN", "eins", "٣",
            "1234567890123456", "0.1234567",
        ],
    )
    fun `text that is no exact number`(input: String) = impossible(TEXT, NUMBER, text(input))

    @Test
    fun `text becomes a date`() {
        becomes(TEXT, DATE, text("2028-02-29"), text("2028-02-29"))
        listOf("2027-02-29", "2026-1-1", "25.12.2026", "2026-12-25 ").forEach { impossible(TEXT, DATE, text(it)) }
    }

    @Test
    fun `text becomes a boolean`() {
        listOf("true", "false").forEach { becomes(TEXT, BOOLEAN, text(it), json.readTree(it)) }
        listOf("True", "ja", "1", " true").forEach { impossible(TEXT, BOOLEAN, text(it)) }
    }

    @Test
    fun `text becomes the option of the same name`() {
        becomes(TEXT, SELECT, text("Rot"), id(red))
        becomes(TEXT, SELECT, text("Alt"), id(gone))
        val active = OptionRef(UUID.randomUUID(), "Alt", 9, false)
        assertThat(FieldConversion.convert(TEXT, SELECT, text("Alt"), options + active, emptyMap()))
            .isEqualTo(Converted.Value(id(active)))
    }

    @Test
    fun `text without an option names the missing one if it can be created`() {
        listOf("rot", "Grün", "\uD83D\uDE00".repeat(100)).forEach {
            assertThat(convert(TEXT, SELECT, text(it))).isEqualTo(Converted.MissingOption(it))
        }
        listOf(" Rot", "Rot\n", "x".repeat(101), "\u0001", "").forEach { impossible(TEXT, SELECT, text(it)) }
        impossible(TEXT, SELECT, json.readTree("1"))
    }

    @Test
    fun `select becomes a list with one value`() {
        becomes(SELECT, MULTI_SELECT, id(red), ids(red))
        becomes(SELECT, MULTI_SELECT, id(gone), ids(gone))
        impossible(SELECT, MULTI_SELECT, text("${UUID.randomUUID()}"))
    }

    @Test
    fun `multi select becomes a select only with exactly one value`() {
        becomes(MULTI_SELECT, SELECT, ids(blue), id(blue))
        becomes(MULTI_SELECT, SELECT, ids(gone), id(gone))
        impossible(MULTI_SELECT, SELECT, ids(red, blue))
        impossible(MULTI_SELECT, SELECT, nodes.arrayNode())
    }

    private fun convert(
        from: FieldType,
        to: FieldType,
        value: JsonNode,
    ) = FieldConversion.convert(from, to, value, options, mapOf(user to "Eva Muster"))

    private fun becomes(
        from: FieldType,
        to: FieldType,
        value: JsonNode,
        expected: JsonNode,
    ) {
        assertThat(convert(from, to, value)).isEqualTo(Converted.Value(expected))
    }

    private fun impossible(
        from: FieldType,
        to: FieldType,
        value: JsonNode,
    ) {
        assertThat(convert(from, to, value)).`as`("$from to $to: $value").isEqualTo(Converted.Impossible)
    }

    private fun text(value: String): JsonNode = nodes.stringNode(value)

    private fun id(option: OptionRef) = text("${option.id}")

    private fun ids(vararg options: OptionRef): JsonNode = nodes.arrayNode().apply { options.forEach { add("${it.id}") } }
}
