package org.protrack.workflow.expression

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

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
        assertThat(accepted("field.due_at < today()")).isEqualTo(Expr.Comparison(f("due_at"), Op.LT, Operand.DateFunction(DateFn.TODAY, emptyList())))
        assertThat(accepted("daysBetween(field.created_at, now()) > 30")).isEqualTo(
            Expr.Comparison(Operand.DateFunction(DateFn.DAYS_BETWEEN, listOf(f("created_at"), Operand.DateFunction(DateFn.NOW, emptyList()))), Op.GT, lit(30L)))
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
}
