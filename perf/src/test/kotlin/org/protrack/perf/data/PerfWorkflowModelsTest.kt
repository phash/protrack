package org.protrack.perf.data

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.protrack.perf.testsupport.PerfPostgres
import org.protrack.workflow.StatusKey
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.UUID

@Tag("integration")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PerfWorkflowModelsTest {
    private lateinit var jdbc: JdbcClient

    @BeforeAll
    fun generateOnce() {
        val db = PerfPostgres.freshDatabase("models")
        CopyDataGenerator().generate(DatasetProfile.CI_SMALL, db)
        jdbc = JdbcClient.create(db)
    }

    @Test
    fun `simple model mirrors the generated rows and needs no engine`() {
        val m = PerfWorkflowModels.simple(jdbc)
        assertThat(m.initial).isEqualTo(StatusKey("open"))
        assertThat(m.statuses.map { it.key.value to it.isEnd })
            .containsExactly("open" to false, "in_progress" to false, "in_review" to false, "done" to true)
        assertThat(m.transitions.map { Triple(it.key.value, it.from.value, it.to.value) }).containsExactlyInAnyOrder(
            Triple("start_work", "open", "in_progress"),
            Triple("back_to_open", "in_progress", "open"),
            Triple("request_review", "in_progress", "in_review"),
            Triple("rework", "in_review", "in_progress"),
            Triple("finish", "in_review", "done"),
        )
        assertThat(m.needsEngine).isFalse()
        assertThat(m.transitions).allMatch { it.condition == null && it.timerAfter == null }
        val ids =
            jdbc
                .sql("SELECT s.id FROM workflow_status s JOIN workflow_definition d ON d.id = s.definition_id WHERE d.key = 'perf_simple'")
                .query(UUID::class.java)
                .list()
        assertThat(m.statuses.map { it.id }).containsExactlyInAnyOrderElementsOf(ids)
    }

    @Test
    fun `migration version 2 adds blocked and keeps the status ids of version 1`() {
        val v1 = PerfWorkflowModels.migration(jdbc, 1, 1)
        val v2 = PerfWorkflowModels.migration(jdbc, 1, 2)
        assertThat(v2.definitionId).isEqualTo(v1.definitionId)
        assertThat(v2.definitionVersionId).isNotEqualTo(v1.definitionVersionId)
        assertThat(v2.statuses.map { it.key.value }).containsExactlyInAnyOrder("open", "in_progress", "in_review", "done", "blocked")
        assertThat(v2.statuses.filter { it.key.value != "blocked" }).containsExactlyInAnyOrderElementsOf(v1.statuses)
    }
}
