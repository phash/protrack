package org.protrack.workflow.internal

import org.assertj.core.api.Assertions.assertThat
import org.flowable.engine.RepositoryService
import org.flowable.engine.TaskService
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowTemplates
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/** Flowable übernimmt jede erzeugte Datei mit seiner eigenen Prüfung samt XSD, und die Angaben von ProTrack bleiben ohne Wirkung. */
class BpmnDeploymentIT : PostgresTestBase() {
    @Autowired private lateinit var engine: EngineInstances

    @Autowired private lateinit var taskService: TaskService

    @Autowired private lateinit var repositoryService: RepositoryService

    @Test fun `every template deploys and runs through its first transition`() {
        assertThat(WorkflowTemplates.all).hasSize(4)
        for (template in WorkflowTemplates.all) {
            val model = template.toModel(UUID.randomUUID(), UUID.randomUUID()) { UUID.randomUUID() }
            deployed(model) { runFirstTransition(model) }
        }
    }

    @Test fun `texts that look like expressions or markup deploy and have no effect`() {
        val text = "\${runtimeService.x()} #{y} <a> & \"b\" 'c'\nä😀"
        val model = RandomWorkflows.withTexts(text, text)
        deployed(model) {
            runFirstTransition(model)
            val process = repositoryService.getBpmnModel(it).mainProcess
            assertThat(process.name).isNull()
            assertThat(process.executionListeners).isEmpty()
            assertThat(process.flowElements.map { e -> e.name }).allMatch { name -> name == null }
        }
    }

    @Test fun `the largest allowed model deploys`() {
        val model = RandomWorkflows.largest("\"", '<')
        deployed(model) { runFirstTransition(model) }
    }

    private fun runFirstTransition(model: WorkflowModel) {
        val instance = engine.start(UUID.randomUUID(), model)
        assertThat(openTask(instance)).isEqualTo("status_${model.initial.value}")
        val first = model.transitionsFrom(model.initial).first { it.timerAfter == null }
        engine.complete(instance, TransitionKey(first.key.value))
        assertThat(openTask(instance)).isEqualTo("status_${first.to.value}")
    }

    private fun openTask(instance: String): String? =
        taskService
            .createTaskQuery()
            .processInstanceId(instance)
            .singleResult()
            ?.taskDefinitionKey

    private fun deployed(
        model: WorkflowModel,
        block: (processDefinitionId: String) -> Unit,
    ) {
        val processDefinitionId = engine.ensureDeployed(model)
        try {
            block(processDefinitionId)
        } finally {
            repositoryService.deleteDeployment(repositoryService.getProcessDefinition(processDefinitionId).deploymentId, true)
        }
    }
}
