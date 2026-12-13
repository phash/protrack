package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.flowable.engine.ManagementService
import org.flowable.engine.RuntimeService
import org.flowable.engine.TaskService
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.function.ThrowingSupplier
import org.protrack.common.RevisionConflictException
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workflow.expression.MapConditionContext
import org.protrack.workflow.internal.BpmnGenerator
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionOperations
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Contract of [WorkflowRuntime]; every case runs against variant A and variant B (Prüfschwerpunkt 2). */
abstract class WorkflowRuntimeContract : PostgresTestBase() {
    @Autowired lateinit var runtime: WorkflowRuntime

    @Autowired lateinit var registry: WorkflowModelRegistry

    @Autowired lateinit var tx: TransactionOperations

    @Autowired lateinit var job: WorkflowMigrationJob

    @Autowired lateinit var runtimeService: RuntimeService

    @Autowired lateinit var taskService: TaskService

    @Autowired lateinit var managementService: ManagementService

    protected lateinit var fixtures: WorkflowFixtures
    protected lateinit var model: WorkflowModel
    protected lateinit var id: UUID
    protected lateinit var ctx: MapConditionContext

    protected abstract val expectedVariant: RuntimeVariant

    /** Prüft, dass Tabelle und Laufzeit denselben Zustand zeigen. */
    protected abstract fun assertConsistent(workItemId: UUID)

    protected fun register(model: WorkflowModel) = registry.register(model, bpmnXml(model))

    private data class Row(
        val statusKey: String,
        val isEnd: Boolean,
        val processInstanceId: String?,
        val definitionVersionId: UUID,
    )

    /**
     * Zustand mit Instanz (Variante A immer, Variante B bei Modellen mit Timer): offener Status → genau eine Instanz zum
     * Business-Key mit genau einem Task `status_<key>` und genau einem Kind-Token, deren ID in der Zeile steht;
     * End-Status oder keine Zeile → keine Instanz und keine ID in der Zeile.
     *
     * Flowable 8.0.0 führt je wartendem Boundary-Timer ein weiteres Kind-Token und einen Timer-Job; erwartet sind deshalb
     * 1 + Zahl der Timer-Transitionen aus dem Status (Befund in docs/nachweise/migration-fehlerfaelle.md, Abschnitt (c)).
     */
    protected fun assertEngineConsistent(workItemId: UUID) {
        val row =
            jdbc
                .sql(
                    """
                    SELECT s.key, s.is_end, w.process_instance_id, w.definition_version_id FROM work_item_workflow w
                    JOIN workflow_status s ON s.id = w.status_id WHERE w.work_item_id = ?
                    """.trimIndent(),
                ).param(workItemId)
                .query { rs, _ -> Row(rs.getString(1), rs.getBoolean(2), rs.getString(3), rs.getObject(4, UUID::class.java)) }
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
        val timers =
            registry
                .byVersion(row.definitionVersionId)
                .transitionsFrom(StatusKey(row.statusKey))
                .count { it.timerAfter != null }
                .toLong()
        assertThat(
            runtimeService
                .createExecutionQuery()
                .processInstanceId(pid)
                .onlyChildExecutions()
                .count(),
        ).isEqualTo(1L + timers)
        assertThat(managementService.createTimerJobQuery().processInstanceId(pid).count()).isEqualTo(timers)
    }

    protected open fun bpmnXml(model: WorkflowModel): String = BpmnGenerator.toBpmnXml(model)

    @BeforeEach
    fun registerModelAndCreateWorkItem() {
        fixtures = WorkflowFixtures(jdbc)
        model = WorkflowTestModels.simple()
        register(model)
        id = fixtures.newWorkItem()
        ctx = MapConditionContext(mapOf("estimate_min" to 30L), setOf("reviewer"))
    }

    private fun key(value: String) = TransitionKey(value)

    private fun refused(block: () -> Unit): TransitionNotAllowedException = assertThrows<TransitionNotAllowedException> { block() }

    @Test fun `variant matches the configured property`() {
        assertThat(runtime.variant).isEqualTo(expectedVariant)
        assertConsistent(id)
    }

    @Test fun `state of an unknown ticket is null`() {
        assertThat(runtime.state(UUID.randomUUID())).isNull()
        assertConsistent(id)
    }

    @Test fun `start sets the initial status with revision 1`() {
        val s = runtime.start(id, model)
        assertThat(s.status.key.value).isEqualTo("open")
        assertThat(s.revision).isEqualTo(1L)
        assertThat(s.definitionVersionId).isEqualTo(model.definitionVersionId)
        assertThat(runtime.state(id)).isEqualTo(s)
        assertConsistent(id)
    }

    @Test fun `starting a ticket twice fails and leaves one consistent state`() {
        runtime.start(id, model)
        val e = assertThrows<RevisionConflictException> { runtime.start(id, model) }
        assertThat(e.expected).isEqualTo(0L)
        assertThat(runtime.state(id)!!.revision).isEqualTo(1L)
        assertConsistent(id)
    }

    @Test fun `available transitions are the direct successors in model order`() {
        runtime.start(id, model)
        assertThat(runtime.availableTransitions(id, ctx).map { it.key.value }).containsExactly("start_work", "discard")
        assertConsistent(id)
    }

    @Test fun `available transitions hide a transition whose condition is false`() {
        runtime.start(id, model)
        runtime.fire(id, key("start_work"), 1, ctx)
        val zero = MapConditionContext(mapOf("estimate_min" to 0L), setOf("reviewer"))
        assertThat(runtime.availableTransitions(id, zero).map { it.key.value }).containsExactly("back")
        assertThat(runtime.availableTransitions(id, ctx).map { it.key.value }).containsExactly("to_review", "back")
        assertConsistent(id)
    }

    @Test fun `fire moves along the path open, in_progress, review, done`() {
        runtime.start(id, model)
        assertThat(
            runtime
                .fire(id, key("start_work"), 1, ctx)
                .status.key.value,
        ).isEqualTo("in_progress")
        assertThat(
            runtime
                .fire(id, key("to_review"), 2, ctx)
                .status.key.value,
        ).isEqualTo("review")
        val end = runtime.fire(id, key("approve"), 3, ctx)
        assertThat(end.status.key.value).isEqualTo("done")
        assertThat(end.revision).isEqualTo(4L)
        assertThat(end.processInstanceId).isNull()
        assertThat(runtime.state(id)).isEqualTo(end)
        assertConsistent(id)
    }

    @Test fun `fire with a stale revision fails before any other check`() {
        val before = runtime.start(id, model)
        val e = assertThrows<RevisionConflictException> { runtime.fire(id, key("nope"), 7, ctx) }
        assertThat(e.resource).isEqualTo("work_item_workflow")
        assertThat(e.id).isEqualTo(id)
        assertThat(e.expected).isEqualTo(7L)
        assertThat(runtime.state(id)).isEqualTo(before)
        assertConsistent(id)
    }

    @Test fun `fire of an unknown key is refused`() {
        runtime.start(id, model)
        val e = refused { runtime.fire(id, key("nope"), 1, ctx) }
        assertThat(e.reason).isEqualTo(TransitionNotAllowedException.Reason.UNKNOWN_TRANSITION)
        assertThat(e.workItemId).isEqualTo(id)
        assertThat(e.transition.value).isEqualTo("nope")
        assertConsistent(id)
    }

    @Test fun `fire from the wrong status is refused`() {
        runtime.start(id, model)
        val e = refused { runtime.fire(id, key("approve"), 1, ctx) }
        assertThat(e.reason).isEqualTo(TransitionNotAllowedException.Reason.NOT_FROM_CURRENT_STATUS)
        assertThat(runtime.state(id)!!.revision).isEqualTo(1L)
        assertConsistent(id)
    }

    @Test fun `fire with a false condition is refused`() {
        runtime.start(id, model)
        runtime.fire(id, key("start_work"), 1, ctx)
        val zero = MapConditionContext(mapOf("estimate_min" to 0L), setOf("reviewer"))
        val e = refused { runtime.fire(id, key("to_review"), 2, zero) }
        assertThat(e.reason).isEqualTo(TransitionNotAllowedException.Reason.CONDITION_FALSE)
        val s = runtime.state(id)!!
        assertThat(s.status.key.value).isEqualTo("in_progress")
        assertThat(s.revision).isEqualTo(2L)
        assertConsistent(id)
    }

    @Test fun `fire without the required role is refused`() {
        runtime.start(id, model)
        runtime.fire(id, key("start_work"), 1, ctx)
        runtime.fire(id, key("to_review"), 2, ctx)
        val noRoles = MapConditionContext(mapOf("estimate_min" to 30L), emptySet())
        val e = refused { runtime.fire(id, key("approve"), 3, noRoles) }
        assertThat(e.reason).isEqualTo(TransitionNotAllowedException.Reason.CONDITION_FALSE)
        assertThat(
            runtime
                .state(id)!!
                .status.key.value,
        ).isEqualTo("review")
        assertConsistent(id)
    }

    @Test fun `nothing can be fired from an end status`() {
        runtime.start(id, model)
        runtime.fire(id, key("discard"), 1, ctx)
        val e = refused { runtime.fire(id, key("start_work"), 2, ctx) }
        assertThat(e.reason).isEqualTo(TransitionNotAllowedException.Reason.NOT_FROM_CURRENT_STATUS)
        assertConsistent(id)
    }

    @Test fun `fire on a ticket without workflow state fails`() {
        assertThrows<IllegalStateException> { runtime.fire(id, key("start_work"), 1, ctx) }
        assertConsistent(id)
    }

    @Test fun `two concurrent transitions on one ticket - exactly one wins`() {
        repeat(50) {
            val ticket = fixtures.newWorkItem()
            runtime.start(ticket, model)
            val go = CountDownLatch(1)
            val pool = Executors.newFixedThreadPool(2)
            val results =
                listOf("start_work", "discard").map { key ->
                    pool.submit<Result<WorkflowState>> {
                        go.await()
                        runCatching { runtime.fire(ticket, TransitionKey(key), 1, ctx) }
                    }
                }
            go.countDown()
            val done = results.map { it.get(10, TimeUnit.SECONDS) }
            pool.shutdown()
            assertThat(done.count { it.isSuccess }).isEqualTo(1)
            assertThat(done.single { it.isFailure }.exceptionOrNull()).isInstanceOf(RevisionConflictException::class.java)
            val winner = done.single { it.isSuccess }.getOrThrow()
            assertThat(runtime.state(ticket)).isEqualTo(winner)
            assertThat(winner.revision).isEqualTo(2L)
            assertConsistent(ticket)
        }
    }

    @Test fun `a transition neither waits for a lock on the schedule row nor writes it`() {
        runtime.start(id, model)
        fixtures.newScheduleRow(id)
        val locked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder =
            thread {
                tx.execute {
                    jdbc
                        .sql("SELECT 1 FROM work_item_schedule WHERE work_item_id = ? FOR UPDATE")
                        .param(id)
                        .query(Int::class.java)
                        .single()
                    locked.countDown()
                    release.await(20, TimeUnit.SECONDS)
                }
            }
        locked.await()
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(5)) { runtime.fire(id, TransitionKey("start_work"), 1, ctx) }
        } finally {
            release.countDown()
            holder.join()
        }
        assertThat(
            jdbc
                .sql("SELECT revision FROM work_item_schedule WHERE work_item_id = ?")
                .param(id)
                .query(Long::class.java)
                .single(),
        ).isEqualTo(1L)
        assertConsistent(id)
    }

    private fun simpleV2(): WorkflowModel = WorkflowTestModels.simpleV2(model).also { register(it) }

    /** Startet das Ticket und feuert start_work und to_review; danach Revision 3. */
    private fun moveToReview(workItemId: UUID) {
        runtime.start(workItemId, model)
        runtime.fire(workItemId, key("start_work"), 1, ctx)
        runtime.fire(workItemId, key("to_review"), 2, ctx)
    }

    @Test fun `migrate moves an open ticket to the new version and keeps its status`() {
        val v2 = simpleV2()
        runtime.start(id, model)
        runtime.fire(id, key("start_work"), 1, ctx)
        assertThat(runtime.migrate(id, v2, emptyMap())).isEqualTo(MigrationOutcome.MIGRATED)
        val s = runtime.state(id)!!
        assertThat(s.definitionVersionId).isEqualTo(v2.definitionVersionId)
        assertThat(s.status.key.value).isEqualTo("in_progress")
        assertThat(s.revision).isEqualTo(3L)
        assertConsistent(id)
        assertThat(
            runtime
                .fire(id, key("finish"), 3, ctx)
                .status.key.value,
        ).isEqualTo("done")
        assertConsistent(id)
    }

    @Test fun `migrate blocks a ticket whose status is missing in the target`() {
        val v2 = simpleV2()
        moveToReview(id)
        assertThat(runtime.migrate(id, v2, emptyMap())).isEqualTo(MigrationOutcome.BLOCKED_STATUS_MISSING)
        val s = runtime.state(id)!!
        assertThat(s.definitionVersionId).isEqualTo(model.definitionVersionId)
        assertThat(s.status.key.value).isEqualTo("review")
        assertThat(s.revision).isEqualTo(3L)
        assertConsistent(id)
    }

    @Test fun `migrate applies the status mapping`() {
        val v2 = simpleV2()
        moveToReview(id)
        val outcome = runtime.migrate(id, v2, mapOf(StatusKey("review") to StatusKey("in_progress")))
        assertThat(outcome).isEqualTo(MigrationOutcome.MIGRATED)
        assertThat(
            runtime
                .state(id)!!
                .status.key.value,
        ).isEqualTo("in_progress")
        assertConsistent(id)
    }

    @Test fun `migrate blocks when the mapping points to a status the target lacks`() {
        val v2 = simpleV2()
        moveToReview(id)
        val outcome = runtime.migrate(id, v2, mapOf(StatusKey("review") to StatusKey("review")))
        assertThat(outcome).isEqualTo(MigrationOutcome.BLOCKED_STATUS_MISSING)
        assertConsistent(id)
    }

    @Test fun `migrate blocks when the mapping points to an end status of the target`() {
        val v2 = simpleV2()
        val before = runtime.start(id, model)
        val outcome = runtime.migrate(id, v2, mapOf(StatusKey("open") to StatusKey("done")))
        assertThat(outcome).isEqualTo(MigrationOutcome.BLOCKED_END_STATUS)
        assertThat(runtime.state(id)).isEqualTo(before)
        assertConsistent(id)
    }

    @Test fun `migrate to the current version is unchanged`() {
        runtime.start(id, model)
        assertThat(runtime.migrate(id, model, emptyMap())).isEqualTo(MigrationOutcome.UNCHANGED)
        assertThat(runtime.state(id)!!.revision).isEqualTo(1L)
        assertConsistent(id)
    }

    private fun versionOf(workItemId: UUID): UUID = runtime.state(workItemId)!!.definitionVersionId

    @Test fun `job migrates all open tickets in batches and reports blockers`() {
        val v2 = simpleV2()
        val open = List(1_201) { fixtures.newWorkItem().also { runtime.start(it, model) } }
        val inReview = fixtures.newWorkItem().also { moveToReview(it) }
        val closed = fixtures.newWorkItem().also { runtime.start(it, model) }
        runtime.fire(closed, key("discard"), 1, ctx)
        val report = job.run(model.definitionVersionId, v2, emptyMap(), batchSize = 500)
        assertThat(report.total).isEqualTo(1_202)
        assertThat(report.byOutcome).isEqualTo(
            mapOf(MigrationOutcome.MIGRATED to 1_201, MigrationOutcome.BLOCKED_STATUS_MISSING to 1),
        )
        assertThat(report.blocked).containsExactly(inReview)
        assertThat(report.failed).isEmpty()
        assertThat(open).allMatch { versionOf(it) == v2.definitionVersionId }
        assertThat(versionOf(inReview)).isEqualTo(model.definitionVersionId)
        assertThat(versionOf(closed)).isEqualTo(model.definitionVersionId)
        assertConsistent(open.first())
        assertConsistent(inReview)
        assertConsistent(closed)
    }

    @Test fun `job blocks tickets mapped to an end status and migrates the others`() {
        val v2 = simpleV2()
        val open = List(3) { fixtures.newWorkItem().also { runtime.start(it, model) } }
        val inProgress =
            List(2) {
                fixtures.newWorkItem().also { t ->
                    runtime.start(t, model)
                    runtime.fire(t, key("start_work"), 1, ctx)
                }
            }
        val before = inProgress.map { runtime.state(it) }
        val report = job.run(model.definitionVersionId, v2, mapOf(StatusKey("in_progress") to StatusKey("done")), batchSize = 2)
        assertThat(report.total).isEqualTo(5)
        assertThat(report.byOutcome).isEqualTo(
            mapOf(MigrationOutcome.MIGRATED to 3, MigrationOutcome.BLOCKED_END_STATUS to 2),
        )
        assertThat(report.blocked).containsExactlyInAnyOrderElementsOf(inProgress)
        assertThat(report.failed).isEmpty()
        assertThat(open).allMatch { versionOf(it) == v2.definitionVersionId }
        assertThat(inProgress.map { runtime.state(it) }).isEqualTo(before)
        (open + inProgress).forEach { assertConsistent(it) }
    }

    @Test fun `job terminates when blocked tickets stay on the old version`() {
        val v2 = simpleV2()
        repeat(5) { fixtures.newWorkItem().also { moveToReview(it) } }
        val report =
            assertTimeoutPreemptively(
                Duration.ofSeconds(30),
                ThrowingSupplier { job.run(model.definitionVersionId, v2, emptyMap(), batchSize = 2) },
            )
        assertThat(report.total).isEqualTo(5)
        assertThat(report.blocked).hasSize(5)
        assertConsistent(id)
    }

    private fun timed(): WorkflowModel = WorkflowTestModels.withTimer(WorkflowTestModels.simple()).also { register(it) }

    @Test fun `a ticket of a timer workflow has an engine instance in both variants`() {
        val timed = timed()
        assertThat(runtime.start(id, timed).processInstanceId).isNotNull()
        assertConsistent(id)
    }

    @Test fun `timer transitions are not offered and cannot be fired by a user`() {
        val timed = timed()
        runtime.start(id, timed)
        runtime.fire(id, key("ask"), 1, ctx)
        assertThat(runtime.availableTransitions(id, ctx).map { it.key.value }).containsExactly("answer")
        val e = refused { runtime.fire(id, key("auto_close"), 2, ctx) }
        assertThat(e.reason).isEqualTo(TransitionNotAllowedException.Reason.TIMER_ONLY)
        assertConsistent(id)
    }

    @Test fun `leaving the status by hand cancels its timer`() {
        val timed = timed()
        val pid = runtime.start(id, timed).processInstanceId!!
        runtime.fire(id, key("ask"), 1, ctx)
        runtime.fire(id, key("answer"), 2, ctx)
        assertThat(managementService.createTimerJobQuery().processInstanceId(pid).count()).isEqualTo(0L)
        assertConsistent(id)
    }

    @Test fun `migrate with a timer workflow blocks when the mapping points to an end status`() {
        val timed = timed()
        val next = timed.copy(version = 5, definitionVersionId = UUID.randomUUID()).also { register(it) }
        runtime.start(id, timed)
        val waiting = runtime.fire(id, key("ask"), 1, ctx)
        val toDone = mapOf(StatusKey("waiting") to StatusKey("done"), StatusKey("open") to StatusKey("done"))
        assertThat(runtime.migrate(id, next, toDone)).isEqualTo(MigrationOutcome.BLOCKED_END_STATUS)
        assertThat(runtime.state(id)).isEqualTo(waiting)
        assertConsistent(id)
        val simple = fixtures.newWorkItem()
        val open = runtime.start(simple, model)
        val modelWithTimer = WorkflowTestModels.withTimer(model).also { register(it) }
        assertThat(runtime.migrate(simple, modelWithTimer, toDone)).isEqualTo(MigrationOutcome.BLOCKED_END_STATUS)
        assertThat(runtime.state(simple)).isEqualTo(open)
        assertConsistent(simple)
    }

    @Test fun `a fired timer is a transition - status, revision and instance follow`() {
        val timed = timed()
        val pid = runtime.start(id, timed).processInstanceId!!
        runtime.fire(id, TransitionKey("ask"), 1, ctx)
        val job = managementService.createTimerJobQuery().processInstanceId(pid).singleResult()
        assertThat(Duration.between(Instant.now(), job.duedate.toInstant()).toHours()).isBetween(47L, 48L)
        managementService.moveTimerToExecutableJob(job.id)
        managementService.executeJob(job.id)
        val s = runtime.state(id)!!
        assertThat(s.status.key.value).isEqualTo("done")
        assertThat(s.revision).isEqualTo(3L)
        assertThat(s.processInstanceId).isNull()
        assertThat(runtimeService.createProcessInstanceQuery().processInstanceId(pid).count()).isEqualTo(0)
        assertConsistent(id)
    }

    @Test fun `a fired timer updates the agile status key`() {
        val timed = timed()
        data.agileRow(id, "a")
        val pid = runtime.start(id, timed).processInstanceId!!
        runtime.fire(id, TransitionKey("ask"), 1, ctx)
        assertThat(agileStatusKey(id)).isEqualTo("waiting")
        val job = managementService.createTimerJobQuery().processInstanceId(pid).singleResult()
        managementService.moveTimerToExecutableJob(job.id)
        managementService.executeJob(job.id)
        val s = runtime.state(id)!!
        assertThat(s.status.key.value).isEqualTo("done")
        assertThat(agileStatusKey(id)).isEqualTo("done")
    }

    private fun agileStatusKey(workItemId: UUID): String? =
        jdbc
            .sql("SELECT status_key FROM work_item_agile WHERE work_item_id = :id")
            .param("id", workItemId)
            .query { rs, _ -> rs.getString(1) }
            .list()
            .single()
}
