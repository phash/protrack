package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.springframework.test.context.TestPropertySource
import java.util.UUID

@TestPropertySource(properties = ["protrack.workflow.runtime=b", "flowable.async-executor-activate=false"])
class TableWorkflowRuntimeContractTest : WorkflowRuntimeContract() {
    override val expectedVariant = RuntimeVariant.B_ENGINE_ON_DEMAND

    /**
     * Variante B: Modell mit Timer → wie Variante A (assertEngineConsistent). Ohne Timer oder ohne Zeile: keine Instanz
     * zum Business-Key, processInstanceId der Zeile ist null.
     */
    override fun assertConsistent(workItemId: UUID) {
        val needsEngine =
            jdbc
                .sql(
                    """
                    SELECT v.needs_engine FROM work_item_workflow w
                    JOIN workflow_definition_version v ON v.id = w.definition_version_id WHERE w.work_item_id = ?
                    """.trimIndent(),
                ).param(workItemId)
                .query(Boolean::class.java)
                .optional()
                .orElse(false)
        if (needsEngine) return assertEngineConsistent(workItemId)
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
