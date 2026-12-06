package org.protrack.workflow.internal

import org.protrack.workflow.TransitionDef
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.expression.CheckResult
import org.protrack.workflow.expression.Expr
import org.protrack.workflow.expression.ExpressionChecker
import org.springframework.stereotype.Component
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Turns the condition of a transition into the allowlist syntax tree, once per (definitionVersionId, TransitionKey). */
@Component
class ConditionCompiler(
    private val checker: ExpressionChecker,
) {
    private val cache = ConcurrentHashMap<Pair<UUID, TransitionKey>, Expr>()

    /** null, wenn die Transition keine Bedingung hat. Ergebnis je (definitionVersionId, TransitionKey) gemerkt. */
    fun compiled(
        model: WorkflowModel,
        transition: TransitionDef,
    ): Expr? {
        val source = transition.condition ?: return null
        return cache.computeIfAbsent(model.definitionVersionId to transition.key) {
            when (val result = checker.check(source)) {
                is CheckResult.Accepted -> {
                    result.expr
                }

                is CheckResult.Rejected -> {
                    throw IllegalStateException(
                        "Condition of transition ${transition.key.value} in version ${model.definitionVersionId} " +
                            "was rejected (${result.reason}); the registry must not accept it",
                    )
                }
            }
        }
    }
}
