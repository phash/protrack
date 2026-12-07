package org.protrack.workflow

import org.springframework.test.context.TestPropertySource
import java.util.UUID

@TestPropertySource(properties = ["protrack.workflow.runtime=a", "flowable.async-executor-activate=false"])
class EngineWorkflowRuntimeContractTest : WorkflowRuntimeContract() {
    override val expectedVariant = RuntimeVariant.A_ALWAYS_ENGINE

    /** Variante A: jedes Ticket hat im offenen Status eine Instanz (assertEngineConsistent). */
    override fun assertConsistent(workItemId: UUID) = assertEngineConsistent(workItemId)
}
