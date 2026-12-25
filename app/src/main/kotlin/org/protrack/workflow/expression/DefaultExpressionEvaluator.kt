package org.protrack.workflow.expression

import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Evaluates the allowlist syntax tree. Calls only [ConditionContext.field], [ConditionContext.hasRole],
 * [ConditionContext.now] and [ConditionContext.zone]; no reflection, no state. Decimals compare by value (`1.50` equals `1.5`).
 */
@Component
class DefaultExpressionEvaluator : ExpressionEvaluator {
    override fun evaluate(
        expr: Expr,
        context: ConditionContext,
    ): Boolean =
        when (expr) {
            is Expr.RoleCheck -> context.hasRole(expr.roleKey)
            is Expr.Comparison -> compare(value(expr.left, context), expr.op, value(expr.right, context))
        }

    private fun value(
        operand: Operand,
        context: ConditionContext,
    ): Any? =
        when (operand) {
            is Operand.Field -> {
                normalize(operand.name, context.field(operand.name))
            }

            is Operand.Literal -> {
                operand.value
            }

            is Operand.DateFunction -> {
                when (operand.name) {
                    DateFn.NOW -> {
                        context.now
                    }

                    DateFn.TODAY -> {
                        LocalDate.ofInstant(context.now, context.zone)
                    }

                    DateFn.DAYS_BETWEEN -> {
                        val from = toDate(value(operand.args[0], context), context)
                        val to = toDate(value(operand.args[1], context), context)
                        if (from == null || to == null) null else ChronoUnit.DAYS.between(from, to)
                    }
                }
            }
        }

    private fun normalize(
        name: String,
        raw: Any?,
    ): Any? =
        when (raw) {
            null, is String, is Long, is BigDecimal, is Boolean, is Instant, is LocalDate -> raw
            is Int -> raw.toLong()
            else -> throw IllegalStateException("Field '$name' has unsupported type ${raw::class.java.name}")
        }

    private fun toDate(
        v: Any?,
        context: ConditionContext,
    ): LocalDate? =
        when (v) {
            is LocalDate -> v
            is Instant -> LocalDate.ofInstant(v, context.zone)
            else -> null
        }

    private fun compare(
        left: Any?,
        op: Op,
        right: Any?,
    ): Boolean =
        when (op) {
            Op.EQ -> {
                isEqual(left, right)
            }

            Op.NE -> {
                !isEqual(left, right)
            }

            Op.LT, Op.LE, Op.GT, Op.GE -> {
                val c = order(left, right)
                c != null &&
                    when (op) {
                        Op.LT -> c < 0
                        Op.LE -> c <= 0
                        Op.GT -> c > 0
                        else -> c >= 0
                    }
            }
        }

    private fun isEqual(
        left: Any?,
        right: Any?,
    ): Boolean =
        if (left == null || right == null) {
            left == null && right == null
        } else if (left is BigDecimal || right is BigDecimal) {
            order(left, right) == 0
        } else {
            left::class == right::class && left == right
        }

    private fun order(
        left: Any?,
        right: Any?,
    ): Int? =
        when {
            left is Long && right is Long -> left.compareTo(right)
            left is BigDecimal && right is BigDecimal -> left.compareTo(right)
            left is BigDecimal && right is Long -> left.compareTo(right.toBigDecimal())
            left is Long && right is BigDecimal -> left.toBigDecimal().compareTo(right)
            left is String && right is String -> left.compareTo(right)
            left is Instant && right is Instant -> left.compareTo(right)
            left is LocalDate && right is LocalDate -> left.compareTo(right)
            else -> null
        }
}
