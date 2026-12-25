package org.protrack.workflow.expression

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DefaultExpressionEvaluatorTest {
    private val evaluator: ExpressionEvaluator = DefaultExpressionEvaluator()

    private fun eval(
        src: String,
        ctx: ConditionContext,
    ): Boolean = evaluator.evaluate((AllowlistExpressionChecker().check(src) as CheckResult.Accepted).expr, ctx)

    /** Test double: records every call of [field] and [hasRole] with its argument. */
    class RecordingContext(
        private val fields: Map<String, Any?> = DEFAULT_FIELDS,
        override val now: Instant = Instant.parse("2026-12-04T11:00:00Z"),
        override val zone: ZoneId = ZoneId.of("Europe/Berlin"),
        private val roles: Set<String> = setOf("reviewer"),
    ) : ConditionContext {
        val calls = mutableListOf<String>()

        override fun field(name: String): Any? {
            calls += "field:$name"
            return fields[name]
        }

        override fun hasRole(roleKey: String): Boolean {
            calls += "hasRole:$roleKey"
            return roleKey in roles
        }
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("cases")
    fun `evaluates against the default context`(
        source: String,
        expected: Boolean,
    ) {
        assertThat(eval(source, RecordingContext())).isEqualTo(expected)
    }

    @Test fun `today follows the project time zone`() {
        val late = RecordingContext(fields = mapOf("due_at" to LocalDate.parse("2026-12-05")), now = Instant.parse("2026-12-04T23:30:00Z"))
        assertThat(eval("field.due_at == today()", late)).isTrue() // in Berlin ist es 00:30 Uhr am 5. Dezember
    }

    @Test fun `evaluation reads only the fields the expression names`() {
        val ctx = RecordingContext(fields = mapOf("priority" to 3L, "secret" to "x"))
        eval("field.priority >= 3", ctx)
        assertThat(ctx.calls).containsExactly("field:priority")
    }

    @Test fun `decimals compare by value, not by scale`() {
        val ctx = RecordingContext(fields = mapOf("half" to BigDecimal("2.50"), "whole" to BigDecimal("3.0"), "text" to "3"))
        val holds = listOf("field.whole == 3", "3 == field.whole", "field.half != 2", "field.half > 2", "field.half < 3", "2 < field.half")
        val fails = listOf("field.whole != 3", "field.half == 2", "field.half >= 3", "field.whole == '3'", "field.whole < 'x'")

        assertThat(holds.filterNot { eval(it, ctx) } + fails.filter { eval(it, ctx) }).isEmpty()
        assertThat(eval("field.whole == null", ctx)).isFalse()
        val scales = RecordingContext(fields = mapOf("a" to BigDecimal("1.50"), "b" to BigDecimal("1.5"), "c" to BigDecimal("1.51")))
        assertThat(eval("field.a == field.b", scales) && eval("field.a < field.c", scales)).isTrue()
    }

    @Test fun `an unsupported field type is an error, not a result`() {
        val ctx = RecordingContext(fields = mapOf("tags" to listOf("a")))
        assertThrows<IllegalStateException> { eval("field.tags == null", ctx) }
    }

    companion object {
        val DEFAULT_FIELDS: Map<String, Any?> =
            mapOf(
                "priority" to 3L,
                "count" to 3,
                "title" to "Bug",
                "blocked" to false,
                "owner_id" to null,
                "created_at" to Instant.parse("2026-11-01T10:00:00Z"),
                "due_at" to LocalDate.parse("2026-12-10"),
            )

        @JvmStatic
        fun cases(): List<Arguments> =
            listOf(
                "field.priority >= 3" to true,
                "field.priority > 3" to false,
                "field.count == 3" to true,
                "field.title == 'Bug'" to true,
                "field.title == 'bug'" to false,
                "field.title < 'Car'" to true,
                "field.blocked == false" to true,
                "field.owner_id == null" to true,
                "field.owner_id != null" to false,
                "field.missing == null" to true,
                "field.priority == '3'" to false,
                "field.priority != '3'" to true,
                "field.priority < 'x'" to false,
                "field.owner_id < 1" to false,
                "field.blocked < true" to false,
                "hasRole('reviewer')" to true,
                "hasRole('admin')" to false,
                "field.created_at < now()" to true,
                "field.due_at > today()" to true,
                "daysBetween(field.created_at, now()) == 33" to true,
                "daysBetween(today(), field.due_at) == 6" to true,
                "daysBetween(field.title, now()) == null" to true,
                "daysBetween(field.title, now()) > 0" to false,
            ).map { (src, expected) -> Arguments.of(src, expected) }
    }
}
