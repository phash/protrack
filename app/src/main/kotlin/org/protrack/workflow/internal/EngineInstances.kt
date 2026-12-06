package org.protrack.workflow.internal

import org.flowable.engine.ManagementService
import org.flowable.engine.ProcessMigrationService
import org.flowable.engine.RepositoryService
import org.flowable.engine.RuntimeService
import org.flowable.engine.TaskService
import org.flowable.engine.migration.ActivityMigrationMapping
import org.protrack.workflow.StatusKey
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.WorkflowModel
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

/** Kapselt alle Aufrufe der Engine. Keine Prozessvariablen mit Ticket-Daten; die Transition reist als transiente Variable. */
@Component
class EngineInstances(
    private val runtimeService: RuntimeService,
    private val taskService: TaskService,
    private val repositoryService: RepositoryService,
    private val managementService: ManagementService,
    private val processMigrationService: ProcessMigrationService,
    transactionManager: PlatformTransactionManager,
) {
    /**
     * Search and deploy run in their own transaction that commits before the monitor is released. Inside the caller's
     * transaction a second thread would not see the uncommitted deployment and would deploy the same version again.
     */
    private val ownTransaction =
        TransactionTemplate(transactionManager).apply {
            propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW
        }

    /** Flowable-ID der Prozessdefinition; Deployment-Key = definitionVersionId. */
    @Synchronized
    fun ensureDeployed(model: WorkflowModel): String {
        val deploymentKey = model.definitionVersionId.toString()
        val deploymentId =
            ownTransaction.execute {
                repositoryService
                    .createDeploymentQuery()
                    .deploymentKey(deploymentKey)
                    .singleResult()
                    ?.id
                    ?: repositoryService
                        .createDeployment()
                        .key(deploymentKey)
                        .addString("${BpmnGenerator.processKey(model)}.bpmn20.xml", BpmnGenerator.toBpmnXml(model))
                        .deploy()
                        .id
            }!!
        return repositoryService
            .createProcessDefinitionQuery()
            .deploymentId(deploymentId)
            .singleResult()
            ?.id
            ?: throw IllegalStateException("Deployment $deploymentId of workflow version $deploymentKey has no process definition")
    }

    /** processInstanceId; Business-Key = workItemId.toString(). */
    fun start(
        workItemId: UUID,
        model: WorkflowModel,
    ): String =
        runtimeService
            .createProcessInstanceBuilder()
            .processDefinitionId(ensureDeployed(model))
            .businessKey(workItemId.toString())
            .start()
            .id

    /** Schließt den einen offenen Task der Instanz; der Gateway wählt den Fluss tr_<transition> über die transiente Variable. */
    fun complete(
        processInstanceId: String,
        transition: TransitionKey,
    ) {
        val task =
            taskService.createTaskQuery().processInstanceId(processInstanceId).singleResult()
                ?: throw IllegalStateException("Process instance $processInstanceId has no open task")
        taskService.complete(task.id, null as Map<String, Any>?, mapOf(BpmnGenerator.SELECTOR_VARIABLE to transition.value))
    }

    fun exists(processInstanceId: String): Boolean =
        runtimeService.createProcessInstanceQuery().processInstanceId(processInstanceId).count() > 0

    /**
     * Stellt die Instanz auf die Prozessdefinition von [target] um. Gleiche Activity-IDs ordnet Flowable selbst zu;
     * ein Mapping entsteht nur, wenn der Status wechselt.
     */
    fun migrate(
        processInstanceId: String,
        target: WorkflowModel,
        from: StatusKey,
        to: StatusKey,
    ) {
        val builder = processMigrationService.createProcessInstanceMigrationBuilder().migrateToProcessDefinition(ensureDeployed(target))
        if (from != to) {
            builder.addActivityMigrationMapping(ActivityMigrationMapping.createMappingFor("status_${from.value}", "status_${to.value}"))
        }
        builder.migrate(processInstanceId)
    }

    /** Instanz, deren Token auf status_<status> steht: Start am Anfangsstatus, dann gegebenenfalls Versetzen des Tokens. */
    fun startAt(
        workItemId: UUID,
        model: WorkflowModel,
        status: StatusKey,
    ): String {
        val processInstanceId = start(workItemId, model)
        if (status != model.initial) {
            runtimeService
                .createChangeActivityStateBuilder()
                .processInstanceId(processInstanceId)
                .moveActivityIdTo("status_${model.initial.value}", "status_${status.value}")
                .changeState()
        }
        return processInstanceId
    }

    /** Nur ausführbare Jobs der Instanz; wartende Timer zählen nicht. */
    fun hasActiveJobs(processInstanceId: String): Boolean =
        managementService
            .createJobQuery()
            .processInstanceId(processInstanceId)
            .count() > 0
}
