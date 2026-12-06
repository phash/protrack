package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.flowable.engine.RuntimeService
import org.flowable.engine.TaskService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import java.util.UUID

@TestPropertySource(properties = ["protrack.workflow.runtime=a", "flowable.async-executor-activate=false"])
class EngineWorkflowRuntimeContractTest : WorkflowRuntimeContract() {
    @Autowired private lateinit var runtimeService: RuntimeService

    @Autowired private lateinit var taskService: TaskService

    override val expectedVariant = RuntimeVariant.A_ALWAYS_ENGINE

    private data class Row(
        val statusKey: String,
        val isEnd: Boolean,
        val processInstanceId: String?,
    )

    /**
     * Variante A: offener Status → genau eine Instanz zum Business-Key mit genau einem Task `status_<key>` und genau einem
     * Kind-Token, deren ID in der Zeile steht; End-Status oder keine Zeile → keine Instanz und keine ID in der Zeile.
     */
    override fun assertConsistent(workItemId: UUID) {
        val row =
            jdbc
                .sql(
                    """
                    SELECT s.key, s.is_end, w.process_instance_id FROM work_item_workflow w
                    JOIN workflow_status s ON s.id = w.status_id WHERE w.work_item_id = ?
                    """.trimIndent(),
                ).param(workItemId)
                .query { rs, _ -> Row(rs.getString(1), rs.getBoolean(2), rs.getString(3)) }
                .optional()
                .orElse(null)
        val instances = runtimeService.createProcessInstanceQuery().processInstanceBusinessKey(workItemId.toString()).list()
        if (row == null || row.isEnd) {
            assertThat(instances).isEmpty()
            assertThat(row?.processInstanceId).isNull()
            return
        }
        assertThat(instances).hasSize(1)
        val pid = instances.single().id
        assertThat(row.processInstanceId).isEqualTo(pid)
        assertThat(
            taskService
                .createTaskQuery()
                .processInstanceId(pid)
                .list()
                .map { it.taskDefinitionKey },
        ).containsExactly("status_" + row.statusKey)
        assertThat(
            runtimeService
                .createExecutionQuery()
                .processInstanceId(pid)
                .onlyChildExecutions()
                .count(),
        ).isEqualTo(1L)
    }
}
