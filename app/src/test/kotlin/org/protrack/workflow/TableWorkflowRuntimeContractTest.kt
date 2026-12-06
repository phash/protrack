package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.flowable.engine.RuntimeService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import java.util.UUID

@TestPropertySource(properties = ["protrack.workflow.runtime=b", "flowable.async-executor-activate=false"])
class TableWorkflowRuntimeContractTest : WorkflowRuntimeContract() {
    @Autowired private lateinit var runtimeService: RuntimeService

    override val expectedVariant = RuntimeVariant.B_ENGINE_ON_DEMAND

    /** Variante B ohne Timer: keine Instanz zum Business-Key, processInstanceId der Zeile ist null. */
    override fun assertConsistent(workItemId: UUID) {
        assertThat(runtimeService.createProcessInstanceQuery().processInstanceBusinessKey(workItemId.toString()).count()).isEqualTo(0L)
        val instanceIds =
            jdbc
                .sql("SELECT process_instance_id FROM work_item_workflow WHERE work_item_id = ?")
                .param(workItemId)
                .query { rs, _ -> rs.getString(1) }
                .list()
        assertThat(instanceIds).allMatch { it == null }
    }
}
