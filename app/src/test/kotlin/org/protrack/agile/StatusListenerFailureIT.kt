package org.protrack.agile

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workflow.StatusProjected
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.WorkflowFixtures
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowRuntime
import org.protrack.workflow.WorkflowTestModels
import org.protrack.workflow.expression.MapConditionContext
import org.protrack.workflow.internal.BpmnGenerator
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.event.EventListener
import org.springframework.test.context.TestPropertySource
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Wirft beim nächsten [StatusProjected], solange [armed] gesetzt ist. */
class FailingStatusListener {
    val armed = AtomicBoolean(false)

    @EventListener
    fun on(event: StatusProjected) {
        if (armed.get()) throw IllegalStateException("listener failed for ${event.workItemId}")
    }
}

/**
 * Ein werfender Listener für [StatusProjected] rollt den Statuswechsel zurück (ADR 0008).
 * Eigene Klasse mit eigener [TestConfiguration]: Der werfende Listener existiert nur im Spring-Kontext dieser Klasse
 * und wirft nur, solange der Test ihn scharf schaltet; andere Testklassen sehen ihn nicht.
 */
@TestPropertySource(properties = ["protrack.workflow.runtime=b", "flowable.async-executor-activate=false"])
class StatusListenerFailureIT : PostgresTestBase() {
    @TestConfiguration
    class FailingListenerConfig {
        @Bean fun failingStatusListener() = FailingStatusListener()
    }

    @Autowired lateinit var failing: FailingStatusListener

    @Autowired lateinit var runtime: WorkflowRuntime

    @Autowired lateinit var registry: WorkflowModelRegistry

    @AfterEach
    fun disarm() = failing.armed.set(false)

    private fun workflowRow(workItemId: UUID): Pair<String, Long> =
        jdbc
            .sql(
                "SELECT s.key, wiw.revision FROM work_item_workflow wiw JOIN workflow_status s ON s.id = wiw.status_id " +
                    "WHERE wiw.work_item_id = :id",
            ).param("id", workItemId)
            .query { rs, _ -> rs.getString(1) to rs.getLong(2) }
            .single()

    private fun agileStatusKey(workItemId: UUID): String? =
        jdbc
            .sql("SELECT status_key FROM work_item_agile WHERE work_item_id = :id")
            .param("id", workItemId)
            .query { rs, _ -> rs.getString(1) }
            .list()
            .single()

    @Test fun `a failing status listener rolls back the transition`() {
        val model = WorkflowTestModels.simple().also { registry.register(it, BpmnGenerator.toBpmnXml(it)) }
        val id = WorkflowFixtures(jdbc).newWorkItem()
        data.agileRow(id, "a")
        runtime.start(id, model)
        assertThat(workflowRow(id)).isEqualTo("open" to 1L)
        assertThat(agileStatusKey(id)).isEqualTo("open")

        failing.armed.set(true)
        val e =
            assertThrows<IllegalStateException> {
                runtime.fire(id, TransitionKey("start_work"), 1, MapConditionContext(mapOf("estimate_min" to 30L), setOf("reviewer")))
            }

        assertThat(e.message).isEqualTo("listener failed for $id")
        assertThat(workflowRow(id)).isEqualTo("open" to 1L)
        assertThat(agileStatusKey(id)).isEqualTo("open")
    }
}
