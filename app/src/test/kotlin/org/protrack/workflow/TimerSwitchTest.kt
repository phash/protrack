package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.flowable.engine.ManagementService
import org.flowable.engine.RepositoryService
import org.flowable.engine.RuntimeService
import org.flowable.engine.TaskService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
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

/** Wechsel „Workflow erhält Timer" (Prüfschwerpunkt 5): jedes offene Ticket erhält eine Instanz an seinem Status. */
abstract class TimerSwitchTest : PostgresTestBase() {
    @Autowired lateinit var runtime: WorkflowRuntime

    @Autowired lateinit var registry: WorkflowModelRegistry

    @Autowired lateinit var job: WorkflowMigrationJob

    @Autowired lateinit var store: WorkflowStateStore

    @Autowired lateinit var projector: StatusProjector

    @Autowired lateinit var conditions: ConditionCompiler

    @Autowired lateinit var evaluator: ExpressionEvaluator

    @Autowired lateinit var tx: TransactionOperations

    @Autowired lateinit var engine: EngineInstances

    @Autowired lateinit var runtimeService: RuntimeService

    @Autowired lateinit var taskService: TaskService

    @Autowired lateinit var managementService: ManagementService

    @Autowired lateinit var repositoryService: RepositoryService

    protected lateinit var fixtures: WorkflowFixtures
    protected lateinit var v1: WorkflowModel
    protected lateinit var timed: WorkflowModel
    protected val ctx = MapConditionContext(mapOf("estimate_min" to 30L), setOf("reviewer"))

    protected abstract val expectedOutcome: MigrationOutcome

    /** Setzt die Laufzeit der Variante von Hand zusammen, mit [projector] statt der Bean. */
    protected abstract fun buildRuntime(projector: StatusProjector): WorkflowRuntime

    protected fun register(model: WorkflowModel) = registry.register(model, BpmnGenerator.toBpmnXml(model))

    @BeforeEach
    fun registerModels() {
        fixtures = WorkflowFixtures(jdbc)
        v1 = WorkflowTestModels.simple().also { register(it) }
        timed = WorkflowTestModels.withTimer(v1).also { register(it) }
    }

    @Test fun `switch to a timer workflow gives every open ticket an instance at its current status`() {
        val inOpen = List(3) { fixtures.newWorkItem().also { runtime.start(it, v1) } }
        val inProgress =
            List(2) {
                fixtures.newWorkItem().also { t ->
                    runtime.start(t, v1)
                    runtime.fire(t, TransitionKey("start_work"), 1, ctx)
                }
            }
        val closed =
            fixtures.newWorkItem().also {
                runtime.start(it, v1)
                runtime.fire(it, TransitionKey("discard"), 1, ctx)
            }
        val report = job.run(v1.definitionVersionId, timed, emptyMap())
        assertThat(report.total).isEqualTo(5)
        assertThat(report.byOutcome).isEqualTo(mapOf(expectedOutcome to 5))
        (inOpen + inProgress).forEach { t ->
            val s = runtime.state(t)!!
            assertThat(s.definitionVersionId).isEqualTo(timed.definitionVersionId)
            assertThat(
                taskService
                    .createTaskQuery()
                    .processInstanceId(s.processInstanceId)
                    .singleResult()
                    .taskDefinitionKey,
            ).isEqualTo("status_" + s.status.key.value)
        }
        assertThat(
            runtime
                .state(inProgress[0])!!
                .status.key.value,
        ).isEqualTo("in_progress")
        assertThat(runtime.state(closed)!!.processInstanceId).isNull()
        assertNoOrphans(timed)
    }

    @Test fun `a ticket with an executable job is blocked`() {
        val t = fixtures.newWorkItem().also { runtime.start(it, timed) }
        runtime.fire(t, TransitionKey("ask"), 1, ctx)
        val timer = managementService.createTimerJobQuery().processInstanceId(runtime.state(t)!!.processInstanceId).singleResult()
        managementService.moveTimerToExecutableJob(timer.id) // Job ist fällig, aber nicht ausgeführt
        val next = timed.copy(version = 5, definitionVersionId = UUID.randomUUID())
        register(next)
        val report = job.run(timed.definitionVersionId, next, emptyMap())
        assertThat(report.byOutcome).isEqualTo(mapOf(MigrationOutcome.BLOCKED_ACTIVE_JOBS to 1))
        assertThat(report.blocked).containsExactly(t)
        assertThat(runtime.state(t)!!.definitionVersionId).isEqualTo(timed.definitionVersionId)
    }

    @Test fun `after the switch a migrated ticket runs into its timer`() {
        val t = fixtures.newWorkItem().also { runtime.start(it, v1) }
        job.run(v1.definitionVersionId, timed, emptyMap())
        val before = runtime.state(t)!!
        runtime.fire(t, TransitionKey("ask"), before.revision, ctx)
        val timer = managementService.createTimerJobQuery().processInstanceId(before.processInstanceId).singleResult()
        managementService.moveTimerToExecutableJob(timer.id)
        managementService.executeJob(timer.id)
        assertThat(
            runtime
                .state(t)!!
                .status.key.value,
        ).isEqualTo("done")
    }

    @Test fun `a failure for one ticket leaves neither an instance without row nor a row without instance`() {
        val tickets = List(5) { fixtures.newWorkItem().also { runtime.start(it, v1) } }
        val failing = FailingProjector(projector, setOf(tickets[2])) { IllegalStateException("boom") }
        val report = BatchWorkflowMigrationJob(buildRuntime(failing), jdbc).run(v1.definitionVersionId, timed, emptyMap())
        assertThat(report.failed).containsExactly(tickets[2])
        assertThat(report.byOutcome[MigrationOutcome.FAILED]).isEqualTo(1)
        assertThat(runtime.state(tickets[2])!!.definitionVersionId).isEqualTo(v1.definitionVersionId)
        assertNoOrphans(timed)
        assertNoOrphans(v1)
    }

    /**
     * Erwartet beide Mengen leer: (1) offene Zeilen der Version eines Modells mit Timer ohne laufende Instanz;
     * (2) laufende Instanzen der Prozessdefinition des Modells, deren Business-Key keine Zeile mit genau dieser ID hat.
     */
    private fun assertNoOrphans(model: WorkflowModel) {
        val rows =
            jdbc
                .sql(
                    """
                    SELECT w.work_item_id, w.process_instance_id FROM work_item_workflow w
                    JOIN workflow_status s ON s.id = w.status_id
                    WHERE w.definition_version_id = ? AND NOT s.is_end
                    """.trimIndent(),
                ).param(model.definitionVersionId)
                .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getString(2) }
                .list()
        val rowsWithoutInstance =
            if (model.needsEngine) {
                rows.filter { (_, pid) -> pid == null || runtimeService.createProcessInstanceQuery().processInstanceId(pid).count() == 0L }
            } else {
                emptyList()
            }
        assertThat(rowsWithoutInstance).isEmpty()

        val deployment = repositoryService.createDeploymentQuery().deploymentKey(model.definitionVersionId.toString()).singleResult()
        val instances =
            deployment?.let {
                val definitionId =
                    repositoryService
                        .createProcessDefinitionQuery()
                        .deploymentId(it.id)
                        .singleResult()
                        .id
                runtimeService.createProcessInstanceQuery().processDefinitionId(definitionId).list()
            } ?: emptyList()
        val instancesWithoutRow =
            instances.filter { pi ->
                jdbc
                    .sql("SELECT count(*) FROM work_item_workflow WHERE work_item_id = ? AND process_instance_id = ?")
                    .param(UUID.fromString(pi.businessKey))
                    .param(pi.id)
                    .query(Long::class.java)
                    .single() == 0L
            }
        assertThat(instancesWithoutRow.map { it.id }).isEmpty()
    }
}

@TestPropertySource(properties = ["protrack.workflow.runtime=a", "flowable.async-executor-activate=false"])
class TimerSwitchVariantATest : TimerSwitchTest() {
    override val expectedOutcome = MigrationOutcome.MIGRATED

    override fun buildRuntime(projector: StatusProjector): WorkflowRuntime =
        EngineWorkflowRuntime(store, registry, projector, conditions, evaluator, tx, engine)
}

@TestPropertySource(properties = ["protrack.workflow.runtime=b", "flowable.async-executor-activate=false"])
class TimerSwitchVariantBTest : TimerSwitchTest() {
    override val expectedOutcome = MigrationOutcome.MIGRATED_INSTANCE_CREATED

    override fun buildRuntime(projector: StatusProjector): WorkflowRuntime =
        TableWorkflowRuntime(store, registry, projector, conditions, evaluator, tx, engine)
}
