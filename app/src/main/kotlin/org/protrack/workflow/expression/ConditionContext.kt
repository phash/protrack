package org.protrack.workflow.expression

/** Read-only facade through which a condition sees a work item (concept 5.2). */
interface ConditionContext {
    fun field(name: String): Any?

    fun hasRole(roleKey: String): Boolean

    val now: java.time.Instant
    val zone: java.time.ZoneId
}

/** Evaluates an expression accepted by an [ExpressionChecker] against a [ConditionContext]. */
interface ExpressionEvaluator {
    fun evaluate(
        expr: Expr,
        context: ConditionContext,
    ): Boolean
}
