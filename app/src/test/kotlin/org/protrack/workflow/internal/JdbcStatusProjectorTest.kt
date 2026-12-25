package org.protrack.workflow.internal

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.protrack.common.RevisionConflictException
import org.protrack.common.UuidV7
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workflow.StatusCategory
import org.protrack.workflow.StatusDef
import org.protrack.workflow.StatusKey
import org.protrack.workflow.StatusProjected
import org.protrack.workflow.StatusProjector
import org.protrack.workflow.WorkflowFixtures
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowState
import org.protrack.workflow.WorkflowTestModels
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.event.ApplicationEvents
import org.springframework.test.context.event.RecordApplicationEvents
import org.springframework.transaction.support.TransactionOperations
import java.util.UUID

@RecordApplicationEvents
class JdbcStatusProjectorTest : PostgresTestBase() {
    @Autowired private lateinit var events: ApplicationEvents

    @Autowired private lateinit var projector: StatusProjector

    @Autowired private lateinit var registry: WorkflowModelRegistry

    @Autowired private lateinit var store: WorkflowStateStore

    @Autowired private lateinit var tx: TransactionOperations

    private lateinit var model: WorkflowModel
    private lateinit var id: UUID

    @BeforeEach
    fun registerModelAndCreateWorkItem() {
        model = WorkflowTestModels.simple()
        registry.register(model, "<definitions/>")
        id = WorkflowFixtures(jdbc).newWorkItem()
    }

    private fun st(key: String) = model.status(StatusKey(key))!!

    @Test fun `first projection creates the row with revision 1`() {
        val rev = tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
        assertThat(rev).isEqualTo(1L)
        assertThat(store.read(id, false)).isEqualTo(WorkflowState(id, st("open"), model.definitionVersionId, null, 1))
    }

    @Test fun `first projection takes the project of the work item`() {
        tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
        val projects =
            jdbc
                .sql(
                    "SELECT wiw.project_id = w.project_id FROM work_item_workflow wiw JOIN work_item w ON w.id = wiw.work_item_id " +
                        "WHERE wiw.work_item_id = :id",
                ).param("id", id)
                .query(Boolean::class.java)
                .single()
        assertThat(projects).isTrue()
    }

    @Test fun `projection for a missing work item is refused`() {
        val missing = UuidV7.generate()
        val e =
            assertThrows<IllegalArgumentException> {
                tx.execute { projector.project(missing, st("open"), model.definitionVersionId, null, null) }
            }
        assertThat(e.message).isEqualTo("Work item $missing does not exist")
        assertThat(store.read(missing, false)).isNull()
    }

    @Test fun `projection with matching revision updates status, instance id and revision`() {
        tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
        val rev = tx.execute { projector.project(id, st("in_progress"), model.definitionVersionId, "pi-1", 1) }
        assertThat(rev).isEqualTo(2L)
        assertThat(store.read(id, false)).isEqualTo(WorkflowState(id, st("in_progress"), model.definitionVersionId, "pi-1", 2))
    }

    @Test fun `projection with stale revision fails and changes nothing`() {
        tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
        tx.execute { projector.project(id, st("in_progress"), model.definitionVersionId, null, 1) }
        val e =
            assertThrows<RevisionConflictException> {
                tx.execute { projector.project(id, st("done"), model.definitionVersionId, null, 1) }
            }
        assertThat(e.resource).isEqualTo("work_item_workflow")
        assertThat(e.id).isEqualTo(id)
        assertThat(e.expected).isEqualTo(1L)
        assertThat(
            store
                .read(id, false)!!
                .status.key.value,
        ).isEqualTo("in_progress")
    }

    @Test fun `creating a row twice fails with expected revision 0`() {
        tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
        val e =
            assertThrows<RevisionConflictException> {
                tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
            }
        assertThat(e.expected).isEqualTo(0L)
    }

    /** Zwei End-Status, damit auch der Wechsel von Ende nach Ende vorkommt. */
    @Test fun `the last open status lives as long as the ticket is closed`() {
        val rejected = StatusDef(UUID.randomUUID(), StatusKey("rejected"), StatusCategory.DONE, isEnd = true)
        model = WorkflowTestModels.simple().let { it.copy(statuses = it.statuses + rejected) }
        registry.register(model, "<definitions/>")
        var revision: Long? = null

        fun lastOpenAfter(key: String): UUID? {
            revision = tx.execute { projector.project(id, st(key), model.definitionVersionId, null, revision) }
            return lastOpen()
        }

        assertThat(lastOpenAfter("open")).isNull()
        assertThat(lastOpenAfter("in_progress")).isNull()
        assertThat(lastOpenAfter("done")).isEqualTo(st("in_progress").id)
        assertThat(lastOpenAfter("rejected")).isEqualTo(st("in_progress").id)
        assertThat(lastOpenAfter("review")).isNull()
        assertThat(lastOpenAfter("rejected")).isEqualTo(st("review").id)
        assertThat(lastOpenAfter("open")).isNull()
    }

    /** Messdaten: geschlossen, ohne dass je ein offener Status festgehalten wurde. */
    @Test fun `an end status never becomes the last open one`() {
        data.workflowRow(id, st("done").id, model.definitionVersionId)

        tx.execute { projector.project(id, st("done"), model.definitionVersionId, null, 1) }

        assertThat(lastOpen()).isNull()
    }

    private fun lastOpen(): UUID? =
        jdbc
            .sql("SELECT last_open_status_id FROM work_item_workflow WHERE work_item_id = :id AND last_open_status_id IS NOT NULL")
            .param("id", id)
            .query(UUID::class.java)
            .optional()
            .orElse(null)

    @Test fun `projection outside a transaction is refused`() {
        assertThrows<IllegalStateException> { projector.project(id, st("open"), model.definitionVersionId, null, null) }
        assertThat(store.read(id, false)).isNull()
    }

    @Test fun `status of another definition is refused`() {
        val other = WorkflowTestModels.simple()
        registry.register(other, "<definitions/>")
        assertThrows<IllegalArgumentException> {
            tx.execute { projector.project(id, other.status(StatusKey("open"))!!, model.definitionVersionId, null, null) }
        }
        assertThat(store.read(id, false)).isNull()
    }

    @Test fun `status with the right id but a wrong key is refused`() {
        data.agileRow(id, "a")
        val wrongKey = st("open").copy(key = StatusKey("in_progress"))
        assertThrows<IllegalArgumentException> {
            tx.execute { projector.project(id, wrongKey, model.definitionVersionId, null, null) }
        }
        assertThat(store.read(id, false)).isNull()
        assertThat(events.stream(StatusProjected::class.java)).isEmpty()
        assertThat(
            jdbc
                .sql("SELECT status_key FROM work_item_agile WHERE work_item_id = :id")
                .param("id", id)
                .query { rs, _ -> rs.getString(1) }
                .list()
                .single(),
        ).isNull()
    }

    @Test fun `projection never touches the schedule row`() {
        val fx = WorkflowFixtures(jdbc)
        fx.newScheduleRow(id)
        tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
        tx.execute { projector.project(id, st("in_progress"), model.definitionVersionId, null, 1) }
        assertThat(
            jdbc
                .sql("SELECT revision FROM work_item_schedule WHERE work_item_id = ?")
                .param(id)
                .query(Long::class.java)
                .single(),
        ).isEqualTo(1L)
    }
}
