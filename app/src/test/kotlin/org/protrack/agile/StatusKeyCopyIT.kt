package org.protrack.agile

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workflow.MigrationOutcome
import org.protrack.workflow.StatusKey
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.WorkflowFixtures
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowRuntime
import org.protrack.workflow.WorkflowTestModels
import org.protrack.workflow.expression.MapConditionContext
import org.protrack.workflow.internal.BpmnGenerator
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.support.TransactionOperations
import java.util.UUID

/** Kopie von `status_key` in `work_item_agile` (ADR 0008): folgt jedem Statuswechsel in derselben Transaktion. */
@TestPropertySource(properties = ["protrack.workflow.runtime=b", "flowable.async-executor-activate=false"])
class StatusKeyCopyIT : PostgresTestBase() {
    @Autowired lateinit var runtime: WorkflowRuntime

    @Autowired lateinit var registry: WorkflowModelRegistry

    @Autowired lateinit var tx: TransactionOperations

    private lateinit var fixtures: WorkflowFixtures
    private lateinit var model: WorkflowModel
    private lateinit var id: UUID
    private val ctx = MapConditionContext(mapOf("estimate_min" to 30L), setOf("reviewer"))

    private fun register(model: WorkflowModel) = registry.register(model, BpmnGenerator.toBpmnXml(model))

    @BeforeEach
    fun ticketWithAgileRowBeforeStart() {
        fixtures = WorkflowFixtures(jdbc)
        model = WorkflowTestModels.simple().also { register(it) }
        id = fixtures.newWorkItem()
        data.agileRow(id, "a")
    }

    private fun agileStatusKey(workItemId: UUID): String? =
        jdbc
            .sql("SELECT status_key FROM work_item_agile WHERE work_item_id = :id")
            .param("id", workItemId)
            .query { rs, _ -> rs.getString(1) }
            .list()
            .single()

    private fun agileRevision(workItemId: UUID): Long =
        jdbc
            .sql("SELECT revision FROM work_item_agile WHERE work_item_id = :id")
            .param("id", workItemId)
            .query(Long::class.java)
            .single()

    @Test fun `start writes the initial status key into an existing agile row`() {
        assertThat(agileStatusKey(id)).isNull()
        runtime.start(id, model)
        assertThat(agileStatusKey(id)).isEqualTo("open")
    }

    @Test fun `a transition updates the status key of the agile row in the same transaction`() {
        runtime.start(id, model)
        val seenInside =
            tx.execute {
                runtime.fire(id, TransitionKey("start_work"), 1, ctx)
                agileStatusKey(id)
            }
        assertThat(seenInside).isEqualTo("in_progress")
        assertThat(agileStatusKey(id)).isEqualTo("in_progress")
    }

    @Test fun `a rolled back transition leaves the agile status key unchanged`() {
        runtime.start(id, model)
        tx.execute { status ->
            runtime.fire(id, TransitionKey("start_work"), 1, ctx)
            status.setRollbackOnly()
        }
        assertThat(agileStatusKey(id)).isEqualTo("open")
        val s = runtime.state(id)!!
        assertThat(s.status.key.value).isEqualTo("open")
    }

    @Test fun `a projection without agile row writes no agile row`() {
        val other = fixtures.newWorkItem()
        runtime.start(other, model)
        runtime.fire(other, TransitionKey("start_work"), 1, ctx)
        val rows =
            jdbc
                .sql("SELECT count(*) FROM work_item_agile WHERE work_item_id = :id")
                .param("id", other)
                .query(Long::class.java)
                .single()
        assertThat(rows).isEqualTo(0L)
    }

    @Test fun `following the status key leaves the agile revision unchanged`() {
        val before = agileRevision(id)
        runtime.start(id, model)
        runtime.fire(id, TransitionKey("start_work"), 1, ctx)
        runtime.fire(id, TransitionKey("back"), 2, ctx)
        assertThat(agileStatusKey(id)).isEqualTo("open")
        assertThat(agileRevision(id)).isEqualTo(before)
    }

    @Test fun `a migrated ticket carries the target status key in its agile row`() {
        val v2 = WorkflowTestModels.simpleV2(model).also { register(it) }
        runtime.start(id, model)
        runtime.fire(id, TransitionKey("start_work"), 1, ctx)
        runtime.fire(id, TransitionKey("to_review"), 2, ctx)
        assertThat(agileStatusKey(id)).isEqualTo("review")
        val outcome = runtime.migrate(id, v2, mapOf(StatusKey("review") to StatusKey("in_progress")))
        assertThat(outcome).isEqualTo(MigrationOutcome.MIGRATED)
        assertThat(agileStatusKey(id)).isEqualTo("in_progress")
    }
}
