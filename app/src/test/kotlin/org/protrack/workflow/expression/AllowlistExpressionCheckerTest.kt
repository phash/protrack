package org.protrack.workflow.expression

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

class AllowlistExpressionCheckerTest {
    private val checker: ExpressionChecker = AllowlistExpressionChecker()

    private fun accepted(src: String) = (checker.check(src) as CheckResult.Accepted).expr

    private fun f(n: String) = Operand.Field(n)

    private fun lit(v: Any?) = Operand.Literal(v)

    @Test fun `field comparison with integer`() {
        assertThat(accepted("field.priority >= 3")).isEqualTo(Expr.Comparison(f("priority"), Op.GE, lit(3L)))
    }

    @Test fun `field comparison with text, boolean, null and negative integer`() {
        assertThat(accepted("field.note == 'ready to go'")).isEqualTo(Expr.Comparison(f("note"), Op.EQ, lit("ready to go")))
        assertThat(accepted("field.blocked != false")).isEqualTo(Expr.Comparison(f("blocked"), Op.NE, lit(false)))
        assertThat(accepted("field.owner_id == null")).isEqualTo(Expr.Comparison(f("owner_id"), Op.EQ, lit(null)))
        assertThat(accepted("field.delta < -5")).isEqualTo(Expr.Comparison(f("delta"), Op.LT, lit(-5L)))
    }

    @Test fun `all six operators`() {
        listOf("==" to Op.EQ, "!=" to Op.NE, "<" to Op.LT, "<=" to Op.LE, ">" to Op.GT, ">=" to Op.GE).forEach { (s, op) ->
            assertThat(accepted("field.a $s field.b")).isEqualTo(Expr.Comparison(f("a"), op, f("b")))
        }
    }

    @Test fun `role check`() {
        assertThat(accepted("hasRole('reviewer')")).isEqualTo(Expr.RoleCheck("reviewer"))
    }

    @Test fun `date functions`() {
        assertThat(
            accepted("field.due_at < today()"),
        ).isEqualTo(Expr.Comparison(f("due_at"), Op.LT, Operand.DateFunction(DateFn.TODAY, emptyList())))
        assertThat(
            accepted("daysBetween(field.created_at, now()) > 30"),
        ).isEqualTo(
            Expr.Comparison(
                Operand.DateFunction(DateFn.DAYS_BETWEEN, listOf(f("created_at"), Operand.DateFunction(DateFn.NOW, emptyList()))),
                Op.GT,
                lit(30L),
            ),
        )
    }

    @Test fun `whitespace around tokens is ignored`() {
        assertThat(accepted("  field.a==1  ")).isEqualTo(Expr.Comparison(f("a"), Op.EQ, lit(1L)))
    }

    @Test fun `a field may be named like a logical word`() {
        assertThat(accepted("field.or == 1")).isEqualTo(Expr.Comparison(f("or"), Op.EQ, lit(1L)))
    }

    @Test fun `exactly 500 characters are accepted`() {
        assertThat(checker.check("field.a == '" + "x".repeat(487) + "'")).isInstanceOf(CheckResult.Accepted::class.java)
    }

    @ParameterizedTest(name = "[{0}] -> {1}@{2}")
    @MethodSource("cases")
    fun rejects(
        source: String,
        reason: RejectionReason,
        position: Int,
    ) {
        assertThat(checker.check(source)).isEqualTo(CheckResult.Rejected(reason, position))
    }

    @Test fun `every rejection reason is covered`() {
        assertThat(cases.map { it.reason }.toSet()).isEqualTo(RejectionReason.entries.toSet())
    }

    data class Case(
        val source: String,
        val reason: RejectionReason,
        val position: Int,
    )

    companion object {
        private fun c(
            source: String,
            reason: RejectionReason,
            position: Int,
        ) = Case(source, reason, position)

        val cases =
            listOf(
                c("", RejectionReason.EMPTY, 0),
                c("   ", RejectionReason.EMPTY, 0),
                c("field.a == '" + "x".repeat(488) + "'", RejectionReason.TOO_LONG, 500),
                c("field.a == '\u00e4'", RejectionReason.ILLEGAL_CHARACTER, 12),
                c("field.a\t== 1", RejectionReason.ILLEGAL_CHARACTER, 7),
                c("field.a == \"x\"", RejectionReason.ILLEGAL_CHARACTER, 11),
                c("field.a == 1;", RejectionReason.ILLEGAL_CHARACTER, 12),
                c("\${field.a == 1}", RejectionReason.TEMPLATE_DELIMITER, 0),
                c("field.a == '#{x}'", RejectionReason.TEMPLATE_DELIMITER, 12),
                c("field.title.class == 'x'", RejectionReason.PROPERTY_NAVIGATION, 11),
                c("someBean.value == 1", RejectionReason.PROPERTY_NAVIGATION, 8),
                c("field.a == 1.5", RejectionReason.PROPERTY_NAVIGATION, 12),
                c("field.title.getClass() == 'x'", RejectionReason.METHOD_CALL, 11),
                c("field.title () == 'x'", RejectionReason.METHOD_CALL, 12),
                c("exec('rm')", RejectionReason.UNKNOWN_FUNCTION, 0),
                c("NOW() > field.a", RejectionReason.UNKNOWN_FUNCTION, 0),
                c("now(1) > field.a", RejectionReason.WRONG_ARGUMENTS, 0),
                c("daysBetween(now()) > 1", RejectionReason.WRONG_ARGUMENTS, 0),
                c("hasRole(field.a)", RejectionReason.WRONG_ARGUMENTS, 0),
                c("field.a == 1 && field.b == 2", RejectionReason.LOGICAL_OPERATOR, 13),
                c("field.a == 1 and field.b == 2", RejectionReason.LOGICAL_OPERATOR, 13),
                c("!hasRole('admin')", RejectionReason.LOGICAL_OPERATOR, 0),
                c("field.a + 1 == 2", RejectionReason.ARITHMETIC, 8),
                c("field.a -1 == 2", RejectionReason.ARITHMETIC, 8),
                c("field.tags[0] == 'x'", RejectionReason.INDEX_ACCESS, 10),
                c("field.a == 1 field.b", RejectionReason.TRAILING_INPUT, 13),
                c("hasRole('a') == true", RejectionReason.TRAILING_INPUT, 13),
                c("field.a", RejectionReason.SYNTAX, 7),
                c("field.a = 1", RejectionReason.SYNTAX, 8),
                c("(field.a == 1)", RejectionReason.SYNTAX, 0),
                c("field.Title == 1", RejectionReason.SYNTAX, 6),
                c("field.a == 'abc", RejectionReason.SYNTAX, 11),
                c("someBean == 1", RejectionReason.SYNTAX, 0),
                c("hasRole ('a')", RejectionReason.SYNTAX, 7),
                c("field.a == 1234567890123456789", RejectionReason.SYNTAX, 11),
            )

        @JvmStatic
        fun cases(): List<Arguments> = cases.map { Arguments.of(it.source, it.reason, it.position) }
    }
}
