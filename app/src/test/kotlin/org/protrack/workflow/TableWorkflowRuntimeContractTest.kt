package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.protrack.common.RevisionConflictException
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

    private fun closed() {
        runtime.start(id, model)
        runtime.fire(id, TransitionKey("discard"), 1, ctx)
    }

    @Test fun `reopen puts a closed ticket into an open status of any definition`() {
        val other = WorkflowTestModels.simple()
        register(other)
        closed()

        val open = runtime.reopen(id, other, StatusKey("review"), 2)

        assertThat(open).isEqualTo(runtime.state(id))
        assertThat(open).isEqualTo(WorkflowState(id, other.status(StatusKey("review"))!!, other.definitionVersionId, null, 3))
        assertConsistent(id)
    }

    @Test fun `reopen into a workflow with a timer starts an instance at the target`() {
        val timer = WorkflowTestModels.withTimer(model)
        register(timer)
        closed()

        val open = runtime.reopen(id, timer, StatusKey("waiting"), 2)

        assertThat(open.processInstanceId).isNotNull()
        assertConsistent(id)
    }

    @Test fun `reopen refuses an open ticket, a stale revision, an end status and a foreign status`() {
        closed()
        val before = runtime.state(id)
        assertThrows<RevisionConflictException> { runtime.reopen(id, model, StatusKey("open"), 1) }
        assertThrows<IllegalArgumentException> { runtime.reopen(id, model, StatusKey("done"), 2) }
        // `review` gehört zur Definition, aber nicht zu dieser Version.
        val v2 = WorkflowTestModels.simpleV2(model).also(::register)
        assertThrows<IllegalArgumentException> { runtime.reopen(id, v2, StatusKey("review"), 2) }
        assertThat(runtime.state(id)).isEqualTo(before)

        runtime.reopen(id, model, StatusKey("open"), 2)
        assertThrows<IllegalStateException> { runtime.reopen(id, model, StatusKey("review"), 3) }
        assertThat(runtime.state(id)!!.revision).isEqualTo(3)
    }
}
