package org.protrack.common.http

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.JsonNode
import tools.jackson.databind.exc.MismatchedInputException
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.jacksonTypeRef
import java.util.UUID

private const val ID = "00000000-0000-4000-8000-00000000000a"

class BodySchemaTest {
    private object Inner : BodySchema("Inner") {
        val flag = required("flag", BodyType.FLAG)
    }

    private object Outer : BodySchema("Outer") {
        val text = required("text", BodyType.TEXT)
        val moved = nullable("moved", BodyType.LONG)
        val id = optional("id", BodyType.ID)
        val days = withDefault("days", BodyType.INT, 30)
        val soft = withDefault("soft", BodyType.INT, 7, nullable = true)
        val title = changeable("title", BodyType.TEXT)
        val kind = optional("kind", BodyType.oneOf(mapOf("a" to 1, "b" to 2)))
        val inner = optional("inner", BodyType.listOf(BodyType.objectOf(Inner)))
        val values = withDefault("values", BodyType.VALUES, emptyMap())
        val any = optional("any", BodyType.JSON)
    }

    /** Wie in `application.yaml`. */
    private val mapper = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).build()

    private fun unread(json: String): UnreadBody<Outer> = mapper.readValue(json, jacksonTypeRef<UnreadBody<Outer>>())

    private fun body(more: String = "") = unread("""{"text":"t","moved":null$more}""").read(Outer)

    /** Liest [field], bei einer Liste von Objekten auch deren Felder. */
    private fun readFully(
        json: String,
        field: BodyField<*>,
    ) {
        val value = unread(json).read(Outer)[field]
        if (value is List<*>) value.forEach { (it as JsonBody)[Inner.flag] }
    }

    private fun refusal(block: () -> Unit) = catchThrowableOfType(RequestException::class.java) { block() }?.let { it.key to it.status }

    private val invalid = "request.invalid" to 400

    @Test
    fun `a missing field has the meaning its schema gives it`() {
        val body = body()
        assertThat(body[Outer.text]).isEqualTo("t")
        assertThat(body[Outer.moved]).isNull()
        assertThat(body[Outer.id]).isNull()
        assertThat(body[Outer.days]).isEqualTo(30)
        assertThat(body[Outer.soft]).isEqualTo(7)
        assertThat(body[Outer.values]).isEmpty()
        assertThat(body.has(Outer.title)).isFalse()
        assertThat(refusal { unread("""{"moved":null}""").read(Outer)[Outer.text] }).isEqualTo(invalid)
        assertThat(refusal { unread("""{"text":"t"}""").read(Outer)[Outer.moved] }).isEqualTo(invalid)
    }

    @Test
    fun `null is accepted exactly where the schema says so`() {
        val nullable = Outer.allFields.filter { it.nullable }
        for (field in Outer.allFields) {
            val body = unread("""{"${field.name}":null}""").read(Outer)
            val refusal = refusal { body[field] }
            // Beliebiges JSON und Pflichtfelder ausgenommen, unterscheidet nur `nullable`.
            assertThat(refusal).describedAs(field.name).isEqualTo(if (field in nullable) null else invalid)
        }
        assertThat(body(""","soft":null""")[Outer.soft]).isEqualTo(7)
    }

    @Test
    fun `a value of another type is refused, not converted`() {
        val wrong =
            mapOf(
                Outer.text to listOf("1", "true", "{}", "\"a\\u0000b\"", "\"\\ud800\""),
                Outer.moved to listOf("\"5\"", "5.0", "9223372036854775808", "true"),
                Outer.id to listOf("\"1-1-1-1-1\"", "\"\"", "7"),
                Outer.days to listOf("2147483648", "\"1\"", "1.5"),
                Outer.kind to listOf("\"A\"", "\"c\"", "1"),
                Outer.inner to listOf("{}", "[1]", "[{}]", """[{"flag":true,"x":1}]""", """[{"flag":"true"}]"""),
                Outer.values to listOf("[]", """{"x":1}""", """{"$ID":1,"${ID.uppercase()}":2}"""),
            )
        for ((field, values) in wrong) {
            for (value in values) {
                val body = """{"${field.name}":$value}"""
                assertThat(refusal { readFully(body, field) }).describedAs(body).isEqualTo(invalid)
            }
        }
    }

    @Test
    fun `values arrive as they were sent`() {
        val body = body(""","id":"$ID","days":1,"title":"x","kind":"b","inner":[{"flag":true}],"values":{"$ID":null},"any":{"q":[1]}""")
        assertThat(body[Outer.id]).isEqualTo(UUID.fromString(ID))
        assertThat(body[Outer.days]).isEqualTo(1)
        assertThat(body[Outer.title]).isEqualTo("x")
        assertThat(body[Outer.kind]).isEqualTo(2)
        assertThat(body[Outer.inner]!!.map { it[Inner.flag] }).containsExactly(true)
        assertThat(body[Outer.values][UUID.fromString(ID)]!!.isNull).isTrue()
        assertThat(body[Outer.any]).isEqualTo(mapper.readTree("""{"q":[1]}"""))
    }

    @Test
    fun `anything but an object and any unknown field is refused`() {
        for (json in listOf("null", "[]", "\"x\"", "1", """{"text":"t","moved":null,"more":1}""", """{"Text":"t"}""")) {
            assertThat(refusal { unread(json).read(Outer) }).describedAs(json).isEqualTo(invalid)
        }
        assertThatThrownBy { unread("""{"text":"a","text":"b"}""") }.isInstanceOf(MismatchedInputException::class.java)
    }

    /** Der ungelesene Körper ist genau der Baum, den Jackson sonst als `JsonNode` lieferte. */
    @Test
    fun `an unread body keeps the tree`() {
        for (json in listOf("null", "[1]", """{"a":{"b":null}}""")) {
            assertThat(unread(json).node).isEqualTo(mapper.readValue(json, JsonNode::class.java))
        }
    }

    @Test
    fun `a field of another schema or a second one of the same name is a mistake in the code`() {
        assertThatThrownBy { body()[Inner.flag] }.isInstanceOf(IllegalStateException::class.java)
        assertThatThrownBy {
            object : BodySchema("Twice") {
                val a = required("a", BodyType.TEXT)
                val b = required("a", BodyType.TEXT)
            }
        }.isInstanceOf(IllegalStateException::class.java)
    }
}
