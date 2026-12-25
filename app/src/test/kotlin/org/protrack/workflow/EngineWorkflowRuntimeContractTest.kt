package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.test.context.TestPropertySource
import java.util.UUID

@TestPropertySource(properties = ["protrack.workflow.runtime=a", "flowable.async-executor-activate=false"])
class EngineWorkflowRuntimeContractTest : WorkflowRuntimeContract() {
    override val expectedVariant = RuntimeVariant.A_ALWAYS_ENGINE

    /** Variante A: jedes Ticket hat im offenen Status eine Instanz (assertEngineConsistent). */
    override fun assertConsistent(workItemId: UUID) = assertEngineConsistent(workItemId)

    @Test fun `variant A refuses to reopen and changes nothing`() {
        runtime.start(id, model)
        val closed = runtime.fire(id, TransitionKey("discard"), 1, ctx)

        assertThrows<UnsupportedOperationException> { runtime.reopen(id, model, StatusKey("open"), 2) }

        assertThat(runtime.state(id)).isEqualTo(closed)
        assertConsistent(id)
    }
}
