package org.protrack.workflow.internal

import org.flowable.common.engine.api.FlowableException
import org.flowable.common.engine.api.delegate.Expression
import org.flowable.common.engine.api.delegate.FlowableFunctionDelegate
import org.flowable.common.engine.api.variable.VariableContainer
import org.flowable.common.engine.impl.el.ExpressionManager
import org.flowable.common.engine.impl.el.FlowableAstFunctionCreator
import org.flowable.common.engine.impl.el.FlowableFunctionResolverFactory
import org.flowable.common.engine.impl.javax.el.ELContext

/**
 * Expression manager of the engine (concept 5.2): no expression language at all.
 *
 * Exactly two forms are accepted; everything else is rejected at creation without being evaluated:
 * 1. `${protrack_transition == '<key>'}` with `<key>` in `[a-z][a-z0-9_]{0,39}`: compared in Kotlin against the
 *    variable `protrack_transition` of the execution.
 * 2. text without any of `$`, `#`, `{`, `}`: a fixed value (for example the timer duration `PT48H`).
 *
 * Ticket conditions never reach the engine; only `DefaultExpressionEvaluator` evaluates them.
 */
class ProTrackExpressionManager : ExpressionManager {
    private var beans: Map<Any, Any> = emptyMap()
    private var functionDelegates: List<FlowableFunctionDelegate> = emptyList()
    private var astFunctionCreators: List<FlowableAstFunctionCreator> = emptyList()
    private var functionResolverFactory: FlowableFunctionResolverFactory? = null

    override fun createExpression(text: String): Expression {
        selectorKey(text)?.let { return SelectorExpression(text, it) }
        if (text.none { it in TEMPLATE_CHARACTERS }) return FixedExpression(text)
        throw rejected()
    }

    override fun getElContext(variableContainer: VariableContainer): ELContext = throw rejected()

    override fun getBeans(): Map<Any, Any> = beans

    override fun setBeans(beans: Map<Any, Any>) {
        this.beans = beans
    }

    override fun getFunctionDelegates(): List<FlowableFunctionDelegate> = functionDelegates

    override fun setFunctionDelegates(functionDelegates: List<FlowableFunctionDelegate>) {
        this.functionDelegates = functionDelegates
    }

    override fun getAstFunctionCreators(): List<FlowableAstFunctionCreator> = astFunctionCreators

    override fun setAstFunctionCreators(astFunctionCreators: List<FlowableAstFunctionCreator>) {
        this.astFunctionCreators = astFunctionCreators
    }

    override fun getFunctionResolverFactory(): FlowableFunctionResolverFactory? = functionResolverFactory

    override fun setFunctionResolverFactory(functionResolverFactory: FlowableFunctionResolverFactory?) {
        this.functionResolverFactory = functionResolverFactory
    }

    /** Returns the key of the selector form, or null if [text] is not exactly that form. */
    private fun selectorKey(text: String): String? {
        if (!text.startsWith(SELECTOR_PREFIX) || !text.endsWith(SELECTOR_SUFFIX)) return null
        if (text.length < SELECTOR_PREFIX.length + SELECTOR_SUFFIX.length) return null
        val key = text.substring(SELECTOR_PREFIX.length, text.length - SELECTOR_SUFFIX.length)
        if (key.isEmpty() || key.length > MAX_KEY_LENGTH || key[0] !in 'a'..'z') return null
        return key.takeIf { k -> k.all { it in 'a'..'z' || it in '0'..'9' || it == '_' } }
    }

    private class SelectorExpression(
        private val text: String,
        private val key: String,
    ) : Expression {
        override fun getValue(variableContainer: VariableContainer): Any = variableContainer.getVariable(TRANSITION_VARIABLE) == key

        override fun setValue(
            value: Any?,
            variableContainer: VariableContainer,
        ): Unit = throw readOnly()

        override fun getExpressionText(): String = text
    }

    private class FixedExpression(
        private val text: String,
    ) : Expression {
        override fun getValue(variableContainer: VariableContainer): Any = text

        override fun setValue(
            value: Any?,
            variableContainer: VariableContainer,
        ): Unit = throw readOnly()

        override fun getExpressionText(): String = text
    }

    private companion object {
        const val TRANSITION_VARIABLE = "protrack_transition"
        const val SELECTOR_PREFIX = "\${$TRANSITION_VARIABLE == '"
        const val SELECTOR_SUFFIX = "'}"
        const val MAX_KEY_LENGTH = 40
        const val TEMPLATE_CHARACTERS = "$#{}"

        fun rejected() = FlowableException("expression rejected")

        fun readOnly() = FlowableException("expression is read-only")
    }
}
