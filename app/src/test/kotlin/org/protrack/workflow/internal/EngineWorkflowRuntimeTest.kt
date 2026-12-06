package org.protrack.workflow.internal

import org.assertj.core.api.Assertions.assertThat
import org.flowable.common.engine.impl.history.HistoryLevel
import org.flowable.engine.RepositoryService
import org.flowable.engine.RuntimeService
import org.flowable.engine.TaskService
import org.flowable.spring.SpringProcessEngineConfiguration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.WorkflowFixtures
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowRuntime
import org.protrack.workflow.WorkflowTestModels
import org.protrack.workflow.expression.MapConditionContext
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@TestPropertySource(properties = ["protrack.workflow.runtime=a", "flowable.async-executor-activate=false"])
class EngineWorkflowRuntimeTest : PostgresTestBase() {
    @Autowired private lateinit var runtime: WorkflowRuntime

    @Autowired private lateinit var registry: WorkflowModelRegistry

    @Autowired private lateinit var runtimeService: RuntimeService

    @Autowired private lateinit var taskService: TaskService

    @Autowired private lateinit var repositoryService: RepositoryService

    @Autowired private lateinit var processEngineConfiguration: SpringProcessEngineConfiguration

    private lateinit var fixtures: WorkflowFixtures
    private lateinit var model: WorkflowModel
    private lateinit var id: UUID

    @BeforeEach
    fun registerModelAndCreateWorkItem() {
        fixtures = WorkflowFixtures(jdbc)
        model = WorkflowTestModels.simple()
        registry.register(model, BpmnGenerator.toBpmnXml(model))
        id = fixtures.newWorkItem()
    }

    private fun rows(
        tail: String,
        arg: Any,
    ): Long =
        jdbc
            .sql("SELECT count(*) FROM $tail")
            .param(arg)
            .query(Long::class.java)
            .single()

    @Test fun `engine runs with history level none`() { // Prüftest der Konfiguration aus Aufgabe 3, erwartet grün; Gegenprobe in Schritt 10
        assertThat(processEngineConfiguration.historyLevel).isEqualTo(HistoryLevel.NONE)
    }

    @Test fun `an open ticket costs one token, one task, no variables, no identity links, no history`() {
        val pid = runtime.start(id, model).processInstanceId!!
        runtime.fire(id, TransitionKey("start_work"), 1, MapConditionContext())
        assertThat(
            runtimeService
                .createExecutionQuery()
                .processInstanceId(pid)
                .onlyChildExecutions()
                .count(),
        ).isEqualTo(1)
        assertThat(rows("act_ru_execution WHERE proc_inst_id_ = ?", pid)).isEqualTo(2) // Wurzel und Token
        assertThat(
            taskService
                .createTaskQuery()
                .processInstanceId(pid)
                .list()
                .map { it.taskDefinitionKey },
        ).containsExactly("status_in_progress")
        assertThat(rows("act_ru_variable WHERE proc_inst_id_ = ?", pid)).isEqualTo(0)
        assertThat(rows("act_ru_identitylink WHERE proc_inst_id_ = ?", pid)).isEqualTo(0)
        // Gemessen, nicht 0: Flowable führt act_ru_actinst auch bei History-Level none, eine Zeile je durchlaufenem Element
        // (start, start_flow, status_open, to_gw_open, gw_open, tr_start_work, status_in_progress); docs/nachweise/migration-fehlerfaelle.md
        assertThat(rows("act_ru_actinst WHERE proc_inst_id_ = ?", pid)).isEqualTo(7)
        assertThat(rows("act_hi_procinst WHERE proc_inst_id_ = ?", pid)).isEqualTo(0)
        assertThat(rows("act_hi_taskinst WHERE proc_inst_id_ = ?", pid)).isEqualTo(0)
    }

    @Test fun `start creates one instance with the work item as business key`() {
        val s = runtime.start(id, model)
        assertThat(s.status.key.value).isEqualTo("open")
        assertThat(s.revision).isEqualTo(1L)
        val instances = runtimeService.createProcessInstanceQuery().processInstanceBusinessKey(id.toString()).list()
        assertThat(instances).hasSize(1)
        assertThat(instances.single().id).isEqualTo(s.processInstanceId)
        assertThat(instances.single().processDefinitionKey).isEqualTo(BpmnGenerator.processKey(model))
    }

    @Test fun `an end status ends the instance and clears the instance id`() {
        val pid = runtime.start(id, model).processInstanceId!!
        val end = runtime.fire(id, TransitionKey("discard"), 1, MapConditionContext())
        assertThat(end.status.isEnd).isTrue()
        assertThat(end.processInstanceId).isNull()
        assertThat(runtimeService.createProcessInstanceQuery().processInstanceId(pid).count()).isEqualTo(0L)
        assertThat(rows("act_ru_execution WHERE proc_inst_id_ = ?", pid)).isEqualTo(0L)
    }

    @Test fun `a second version of the same definition gets its own deployment`() {
        val v2 = WorkflowTestModels.simpleV2(model)
        registry.register(v2, BpmnGenerator.toBpmnXml(v2))
        val second = fixtures.newWorkItem()
        runtime.start(id, model)
        runtime.start(second, v2)
        assertThat(repositoryService.createDeploymentQuery().deploymentKey(model.definitionVersionId.toString()).count()).isEqualTo(1L)
        assertThat(repositoryService.createDeploymentQuery().deploymentKey(v2.definitionVersionId.toString()).count()).isEqualTo(1L)
        assertThat(runtime.state(second)!!.definitionVersionId).isEqualTo(v2.definitionVersionId)
    }

    @Test fun `parallel first starts of a new version share one deployment`() {
        repeat(5) {
            val fresh = WorkflowTestModels.simple()
            registry.register(fresh, BpmnGenerator.toBpmnXml(fresh))
            val tickets = List(2) { fixtures.newWorkItem() }
            val go = CountDownLatch(1)
            val pool = Executors.newFixedThreadPool(2)
            val results =
                tickets.map { t ->
                    pool.submit<Result<String?>> {
                        go.await()
                        runCatching { runtime.start(t, fresh).processInstanceId }
                    }
                }
            go.countDown()
            val done = results.map { it.get(30, TimeUnit.SECONDS) }
            pool.shutdown()
            assertThat(done).allMatch { it.isSuccess }
            assertThat(repositoryService.createDeploymentQuery().deploymentKey(fresh.definitionVersionId.toString()).count()).isEqualTo(1L)
        }
    }
}
