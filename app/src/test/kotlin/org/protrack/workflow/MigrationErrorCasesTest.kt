package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.flowable.engine.RepositoryService
import org.flowable.engine.RuntimeService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.RevisionConflictException
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workflow.expression.ExpressionEvaluator
import org.protrack.workflow.expression.MapConditionContext
import org.protrack.workflow.internal.BatchWorkflowMigrationJob
import org.protrack.workflow.internal.BpmnGenerator
import org.protrack.workflow.internal.ConditionCompiler
import org.protrack.workflow.internal.EngineInstances
import org.protrack.workflow.internal.EngineWorkflowRuntime
import org.protrack.workflow.internal.TableWorkflowRuntime
import org.protrack.workflow.internal.WorkflowStateStore
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.support.TransactionOperations
import java.util.UUID

/** Test double: fails the projection for the given tickets, delegates otherwise. */
class FailingProjector(
    private val delegate: StatusProjector,
    private val failFor: Set<UUID>,
    private val error: () -> RuntimeException,
) : StatusProjector {
    override fun project(
        workItemId: UUID,
        status: StatusDef,
        definitionVersionId: UUID,
        processInstanceId: String?,
        expectedRevision: Long?,
    ): Long {
        if (workItemId in failFor) throw error()
        return delegate.project(workItemId, status, definitionVersionId, processInstanceId, expectedRevision)
    }
}

/**
 * Fehlerfälle des Migrationsauftrags für einfache Workflows (Bedingung 3 der Regel aus 5.5, Zählregel im Plan).
 * Jede Testmethode ist ein Fehlerfall; gemeinsame Fälle hier, der Fall nur einer Variante in ihrer Unterklasse.
 */
abstract class MigrationErrorCases : PostgresTestBase() {
    @Autowired lateinit var runtime: WorkflowRuntime

    @Autowired lateinit var registry: WorkflowModelRegistry

    @Autowired lateinit var job: WorkflowMigrationJob

    @Autowired lateinit var store: WorkflowStateStore

    @Autowired lateinit var projector: StatusProjector

    @Autowired lateinit var conditions: ConditionCompiler

    @Autowired lateinit var evaluator: ExpressionEvaluator

    @Autowired lateinit var tx: TransactionOperations

    @Autowired lateinit var engine: EngineInstances

    protected lateinit var fixtures: WorkflowFixtures
    protected lateinit var model: WorkflowModel
    protected lateinit var v2: WorkflowModel
    protected val ctx = MapConditionContext(mapOf("estimate_min" to 30L), setOf("reviewer"))

    /** Setzt die Laufzeit der Variante von Hand zusammen, mit [projector] statt der Bean. */
    protected abstract fun buildRuntime(projector: StatusProjector): WorkflowRuntime

    /** Zusatz-Zusicherung zu F3 je Variante; kein eigener Fall. */
    protected open fun assertAfterFailure(ticket: UUID) {}

    protected fun register(model: WorkflowModel) = registry.register(model, BpmnGenerator.toBpmnXml(model))

    @BeforeEach
    fun registerModels() {
        fixtures = WorkflowFixtures(jdbc)
        model = WorkflowTestModels.simple().also { register(it) }
        v2 = WorkflowTestModels.simpleV2(model).also { register(it) }
    }

    protected fun openTicket(): UUID = fixtures.newWorkItem().also { runtime.start(it, model) }

    protected fun ticketInReview(): UUID =
        openTicket().also {
            runtime.fire(it, TransitionKey("start_work"), 1, ctx)
            runtime.fire(it, TransitionKey("to_review"), 2, ctx)
        }

    @Test fun `F1 status is missing in the target and not mapped`() {
        val ticket = ticketInReview()
        val before = runtime.state(ticket)
        val report = job.run(model.definitionVersionId, v2, emptyMap())
        assertThat(report.byOutcome).isEqualTo(mapOf(MigrationOutcome.BLOCKED_STATUS_MISSING to 1))
        assertThat(report.blocked).containsExactly(ticket)
        assertThat(runtime.state(ticket)).isEqualTo(before)
    }

    @Test fun `F2 mapping points to a status the target lacks`() {
        val ticket = ticketInReview()
        val before = runtime.state(ticket)
        val report = job.run(model.definitionVersionId, v2, mapOf(StatusKey("review") to StatusKey("review")))
        assertThat(report.byOutcome).isEqualTo(mapOf(MigrationOutcome.BLOCKED_STATUS_MISSING to 1))
        assertThat(report.blocked).containsExactly(ticket)
        assertThat(runtime.state(ticket)).isEqualTo(before)
    }

    @Test fun `F3 ticket is changed during the run`() {
        val tickets = List(5) { openTicket() }
        val ticket = tickets[1]
        val failing = FailingProjector(projector, setOf(ticket)) { RevisionConflictException("work_item_workflow", ticket, 1) }
        val report = BatchWorkflowMigrationJob(buildRuntime(failing), jdbc).run(model.definitionVersionId, v2, emptyMap())
        assertThat(report.byOutcome).isEqualTo(mapOf(MigrationOutcome.MIGRATED to 4, MigrationOutcome.FAILED to 1))
        assertThat(report.failed).containsExactly(ticket)
        assertThat(runtime.state(ticket)!!.definitionVersionId).isEqualTo(model.definitionVersionId)
        assertThat(tickets - ticket).allMatch { runtime.state(it)!!.definitionVersionId == v2.definitionVersionId }
        assertAfterFailure(ticket)
    }

    @Test fun `F4 target belongs to another definition`() {
        val tickets = List(3) { openTicket() }
        val before = tickets.map { runtime.state(it) }
        val other = WorkflowTestModels.simple().also { register(it) }
        val report = job.run(model.definitionVersionId, other, emptyMap())
        assertThat(report.byOutcome).isEqualTo(mapOf(MigrationOutcome.FAILED to 3))
        assertThat(report.failed).containsExactlyInAnyOrderElementsOf(tickets)
        assertThat(tickets.map { runtime.state(it) }).isEqualTo(before)
    }

    @Test fun `F6 mapping points to an end status of the target`() {
        val ticket = openTicket()
        val before = runtime.state(ticket)
        val report = job.run(model.definitionVersionId, v2, mapOf(StatusKey("open") to StatusKey("done")))
        assertThat(report.byOutcome).isEqualTo(mapOf(MigrationOutcome.BLOCKED_END_STATUS to 1))
        assertThat(report.blocked).containsExactly(ticket)
        assertThat(runtime.state(ticket)).isEqualTo(before)
    }
}

@TestPropertySource(properties = ["protrack.workflow.runtime=a", "flowable.async-executor-activate=false"])
class MigrationErrorCasesVariantATest : MigrationErrorCases() {
    @Autowired lateinit var runtimeService: RuntimeService

    @Autowired lateinit var repositoryService: RepositoryService

    override fun buildRuntime(projector: StatusProjector): WorkflowRuntime =
        EngineWorkflowRuntime(store, registry, projector, conditions, evaluator, tx, engine)

    /** In A zusätzlich: Instanz steht auf der alten Prozessdefinition. */
    override fun assertAfterFailure(ticket: UUID) {
        val pid = store.read(ticket, false)!!.processInstanceId!!
        val pi = runtimeService.createProcessInstanceQuery().processInstanceId(pid).singleResult()
        assertThat(
            repositoryService
                .createProcessDefinitionQuery()
                .processDefinitionId(pi.processDefinitionId)
                .singleResult()
                .deploymentId,
        ).isEqualTo(
            repositoryService
                .createDeploymentQuery()
                .deploymentKey(model.definitionVersionId.toString())
                .singleResult()
                .id,
        )
    }

    @Test fun `F5 row points to an instance the engine does not have`() {
        val ticket = openTicket()
        val before = runtime.state(ticket)
        runtimeService.deleteProcessInstance(before!!.processInstanceId, "test")
        val report = job.run(model.definitionVersionId, v2, emptyMap())
        assertThat(report.byOutcome).isEqualTo(mapOf(MigrationOutcome.FAILED to 1))
        assertThat(report.failed).containsExactly(ticket)
        assertThat(runtime.state(ticket)).isEqualTo(before)
    }
}

@TestPropertySource(properties = ["protrack.workflow.runtime=b", "flowable.async-executor-activate=false"])
class MigrationErrorCasesVariantBTest : MigrationErrorCases() {
    override fun buildRuntime(projector: StatusProjector): WorkflowRuntime =
        TableWorkflowRuntime(store, registry, projector, conditions, evaluator, tx, engine)
}
