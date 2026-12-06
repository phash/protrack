package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration
import java.util.UUID

class WorkflowModelTest {
    @Test
    fun `status key accepts lower snake case up to 40 characters`() {
        assertThat(StatusKey("in_progress").value).isEqualTo("in_progress")
        val longest = "a" + "b".repeat(39)
        assertThat(StatusKey(longest).value).hasSize(40)
    }

    @Test
    fun `status key and transition key reject anything outside the pattern`() {
        val invalid = listOf("", "Open", "1open", "in-progress", "in progress", "öffnen", "a" + "b".repeat(40))
        for (raw in invalid) {
            assertThrows<IllegalArgumentException>("StatusKey($raw)") { StatusKey(raw) }
            assertThrows<IllegalArgumentException>("TransitionKey($raw)") { TransitionKey(raw) }
        }
    }

    @Test
    fun `model finds status and outgoing transitions in declaration order`() {
        val model = WorkflowTestModels.simple()

        assertThat(model.status(StatusKey("review"))!!.category).isEqualTo(StatusCategory.IN_PROGRESS)
        assertThat(model.status(StatusKey("missing"))).isNull()
        assertThat(model.transitionsFrom(StatusKey("in_progress")).map { it.key.value })
            .containsExactly("to_review", "back")
        assertThat(model.transitionsFrom(StatusKey("done"))).isEmpty()
    }

    @Test
    fun `needsEngine is true only if a transition has a timer`() {
        val v1 = WorkflowTestModels.simple()

        assertThat(v1.needsEngine).isFalse()
        assertThat(WorkflowTestModels.withTimer(v1).needsEngine).isTrue()
    }

    @Test
    fun `versions of one definition keep status ids`() {
        val v1 = WorkflowTestModels.simple()
        val v2 = WorkflowTestModels.simpleV2(v1)

        assertThat(v2.definitionId).isEqualTo(v1.definitionId)
        assertThat(v2.definitionVersionId).isNotEqualTo(v1.definitionVersionId)
        assertThat(v2.status(StatusKey("open"))!!.id).isEqualTo(v1.status(StatusKey("open"))!!.id)
        assertThat(v2.status(StatusKey("review"))).isNull()
    }

    @Test
    fun `an inconsistent model cannot be constructed`() {
        val m = WorkflowTestModels.simple()
        val open = StatusKey("open")
        val nowhere = StatusKey("nowhere")

        assertThrows<IllegalArgumentException>("initial unknown") { m.copy(initial = StatusKey("missing")) }
        assertThrows<IllegalArgumentException>("initial is end") { m.copy(initial = StatusKey("done")) }
        assertThrows<IllegalArgumentException>("transition to unknown") {
            m.copy(transitions = m.transitions + TransitionDef(TransitionKey("go_nowhere"), open, nowhere))
        }
        assertThrows<IllegalArgumentException>("transition from unknown") {
            m.copy(transitions = m.transitions + TransitionDef(TransitionKey("come_back"), nowhere, open))
        }
        assertThrows<IllegalArgumentException>("duplicate status key") {
            m.copy(statuses = m.statuses + StatusDef(UUID.randomUUID(), open, StatusCategory.OPEN, isEnd = false))
        }
        assertThrows<IllegalArgumentException>("duplicate transition key") {
            m.copy(transitions = m.transitions + TransitionDef(TransitionKey("back"), StatusKey("review"), open))
        }
        assertThrows<IllegalArgumentException>("zero timer") {
            TransitionDef(TransitionKey("auto"), open, StatusKey("done"), timerAfter = Duration.ZERO)
        }
        assertThrows<IllegalArgumentException>("timer with condition") {
            TransitionDef(
                TransitionKey("auto"),
                open,
                StatusKey("done"),
                condition = "field.priority > 1",
                timerAfter = Duration.ofHours(1),
            )
        }
    }
}
