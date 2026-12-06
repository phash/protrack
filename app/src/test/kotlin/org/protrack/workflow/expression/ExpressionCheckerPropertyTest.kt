package org.protrack.workflow.expression

import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.Codepoint
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.printableAscii
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import java.time.Duration

/** Property tests of the allowlist checker (concept 5.2, S0-7). */
class ExpressionCheckerPropertyTest {
    private val checker = AllowlistExpressionChecker()

    @Test fun `whatever is accepted consists only of allowlisted nodes and survives a round trip`() =
        runBlocking<Unit> {
            checkAll(PropTestConfig(seed = 20261204, iterations = 5_000), mutatedSources) { src ->
                when (val r = checker.check(src)) {
                    is CheckResult.Rejected -> {
                        assertThat(r.position).isBetween(0, maxOf(src.length, 500))
                    }

                    is CheckResult.Accepted -> {
                        assertThat(src).doesNotContain("\${", "#{", "\\", "[")
                        assertThat(checker.check(ExprPrinter.print(r.expr))).isEqualTo(CheckResult.Accepted(r.expr))
                    }
                }
            }
        }

    @Test fun `the checker never throws and never runs long`() =
        runBlocking<Unit> {
            checkAll(PropTestConfig(seed = 20261204, iterations = 5_000), Arb.string(0..600, Codepoint.printableAscii())) { src ->
                assertTimeoutPreemptively(Duration.ofMillis(200)) { checker.check(src) }
            }
        }
}

/** Accepted sources of task 25, step 1. */
private val acceptedSources =
    listOf(
        "field.priority >= 3",
        "field.note == 'ready to go'",
        "field.blocked != false",
        "field.owner_id == null",
        "field.delta < -5",
        "field.a == field.b",
        "field.a != field.b",
        "field.a < field.b",
        "field.a <= field.b",
        "field.a > field.b",
        "field.a >= field.b",
        "hasRole('reviewer')",
        "field.due_at < today()",
        "daysBetween(field.created_at, now()) > 30",
        "  field.a==1  ",
        "field.or == 1",
        "field.a == '" + "x".repeat(487) + "'",
    )

private const val INSERTABLE = "\${}#.()[]'\"\\ !&|+-"

private val corpusSources = ExpressionAttackTest.attacks().map { it.source }

/** An accepted source with zero to three changes: insert, delete, swap two pieces, append a corpus entry. */
private val mutatedSources: Arb<String> =
    arbitrary { rs ->
        val random = rs.random
        var s = acceptedSources[random.nextInt(acceptedSources.size)]
        repeat(random.nextInt(4)) {
            s =
                when (random.nextInt(4)) {
                    0 -> {
                        val at = random.nextInt(s.length + 1)
                        s.substring(0, at) + INSERTABLE[random.nextInt(INSERTABLE.length)] + s.substring(at)
                    }

                    1 -> {
                        if (s.isEmpty()) {
                            s
                        } else {
                            val at = random.nextInt(s.length)
                            s.removeRange(at, at + 1)
                        }
                    }

                    2 -> {
                        val cuts = List(3) { random.nextInt(s.length + 1) }.sorted()
                        val (i, j, k) = cuts
                        s.substring(0, i) + s.substring(j, k) + s.substring(i, j) + s.substring(k)
                    }

                    else -> {
                        s + corpusSources[random.nextInt(corpusSources.size)]
                    }
                }
        }
        s
    }

/** Canonical form of an accepted expression: one space on each side of the operator. */
object ExprPrinter {
    fun print(expr: Expr): String =
        when (expr) {
            is Expr.Comparison -> "${print(expr.left)} ${op(expr.op)} ${print(expr.right)}"
            is Expr.RoleCheck -> "hasRole('${expr.roleKey}')"
        }

    private fun print(operand: Operand): String =
        when (operand) {
            is Operand.Field -> {
                "field.${operand.name}"
            }

            is Operand.Literal -> {
                when (val v = operand.value) {
                    is String -> "'$v'"
                    else -> v.toString()
                }
            }

            is Operand.DateFunction -> {
                when (operand.name) {
                    DateFn.NOW -> "now()"
                    DateFn.TODAY -> "today()"
                    DateFn.DAYS_BETWEEN -> "daysBetween(${operand.args.joinToString(", ") { print(it) }})"
                }
            }
        }

    private fun op(op: Op): String =
        when (op) {
            Op.EQ -> "=="
            Op.NE -> "!="
            Op.LT -> "<"
            Op.LE -> "<="
            Op.GT -> ">"
            Op.GE -> ">="
        }
}
