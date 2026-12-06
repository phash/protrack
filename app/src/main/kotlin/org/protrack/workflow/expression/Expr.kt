package org.protrack.workflow.expression

/** Syntax tree of an accepted condition (allowlist in concept 5.2). */
sealed interface Expr {
    data class Comparison(
        val left: Operand,
        val op: Op,
        val right: Operand,
    ) : Expr

    data class RoleCheck(
        val roleKey: String,
    ) : Expr
}

enum class Op { EQ, NE, LT, LE, GT, GE }

sealed interface Operand {
    data class Field(
        val name: String,
    ) : Operand

    data class Literal(
        val value: Any?,
    ) : Operand // String, Long, Boolean or null

    data class DateFunction(
        val name: DateFn,
        val args: List<Operand>,
    ) : Operand
}

enum class DateFn { NOW, TODAY, DAYS_BETWEEN }

sealed interface CheckResult {
    data class Accepted(
        val expr: Expr,
    ) : CheckResult

    data class Rejected(
        val reason: RejectionReason,
        val position: Int,
    ) : CheckResult
}

enum class RejectionReason {
    EMPTY,
    TOO_LONG,
    ILLEGAL_CHARACTER,
    TEMPLATE_DELIMITER,
    METHOD_CALL,
    PROPERTY_NAVIGATION,
    UNKNOWN_FUNCTION,
    WRONG_ARGUMENTS,
    LOGICAL_OPERATOR,
    ARITHMETIC,
    INDEX_ACCESS,
    TRAILING_INPUT,
    SYNTAX,
}

interface ExpressionChecker {
    fun check(source: String): CheckResult
}
