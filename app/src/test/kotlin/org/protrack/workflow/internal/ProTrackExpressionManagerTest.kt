package org.protrack.workflow.internal

import org.assertj.core.api.Assertions.assertThat
import org.flowable.common.engine.api.FlowableException
import org.flowable.common.engine.api.variable.VariableContainer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** Replacement of the engine's expression manager (concept 5.2, S0-7); no database. */
class ProTrackExpressionManagerTest {
    private val manager = ProTrackExpressionManager()

    @Test fun `selector form compares the transient variable`() {
        val e = manager.createExpression("\${protrack_transition == 'start_work'}")
        assertThat(e.getValue(variables("protrack_transition" to "start_work"))).isEqualTo(true)
        assertThat(e.getValue(variables("protrack_transition" to "discard"))).isEqualTo(false)
        assertThat(e.getValue(variables())).isEqualTo(false)
    }

    @Test fun `plain text is a fixed value`() {
        assertThat(manager.createExpression("PT48H").getValue(variables())).isEqualTo("PT48H")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "\${1 == 1}", "\${protrack_transition == 'a' || true}", "\${protrack_transition == 'A'}", "\${expressionProbe.touch()}",
            "#{expressionProbe.touch()}", "text \${x}", "\${protrack_transition == 'a'} ", "}", "{",
        ],
    )
    fun `everything else is rejected at creation`(text: String) {
        val e = assertThrows<FlowableException> { manager.createExpression(text) }
        assertThat(e.message).isEqualTo("expression rejected")
    }

    @Test fun `no expression can be written`() {
        assertThrows<FlowableException> { manager.createExpression("abc").setValue("x", variables()) }
    }

    @Test fun `getElContext is refused`() {
        val e = assertThrows<FlowableException> { manager.getElContext(variables()) }
        assertThat(e.message).isEqualTo("expression rejected")
    }

    @Test fun `setters store and getters return what was stored`() {
        assertThat(manager.beans).isEmpty()
        assertThat(manager.functionDelegates).isEmpty()
        assertThat(manager.astFunctionCreators).isEmpty()
        assertThat(manager.functionResolverFactory).isNull()
        val beans = mapOf<Any, Any>("a" to 1)
        manager.beans = beans
        assertThat(manager.beans).isSameAs(beans)
    }

    private fun variables(vararg pairs: Pair<String, Any?>): VariableContainer = TestVariables(mapOf(*pairs))

    /** Answers only [hasVariable] and [getVariable]; every other method throws. */
    private class TestVariables(
        private val values: Map<String, Any?>,
    ) : VariableContainer {
        override fun hasVariable(variableName: String): Boolean = values.containsKey(variableName)

        override fun getVariable(variableName: String): Any? = values[variableName]

        override fun setVariable(
            variableName: String,
            variableValue: Any?,
        ): Unit = throw UnsupportedOperationException()

        override fun setTransientVariable(
            variableName: String,
            variableValue: Any?,
        ): Unit = throw UnsupportedOperationException()

        override fun getTenantId(): String = throw UnsupportedOperationException()

        override fun getVariableNames(): Set<String> = throw UnsupportedOperationException()
    }
}
