package org.protrack.workflow

import org.protrack.workflow.StatusCategory.DONE
import org.protrack.workflow.StatusCategory.IN_PROGRESS
import org.protrack.workflow.StatusCategory.OPEN
import java.time.Duration
import java.util.UUID

/** Shared workflow models for the tests of tasks 18 to 24. */
object WorkflowTestModels {
    fun simple(definitionId: UUID = UUID.randomUUID()): WorkflowModel =
        WorkflowModel(
            definitionId = definitionId,
            definitionVersionId = UUID.randomUUID(),
            version = 1,
            initial = StatusKey("open"),
            statuses =
                listOf(
                    status("open", OPEN),
                    status("in_progress", IN_PROGRESS),
                    status("review", IN_PROGRESS),
                    status("done", DONE, isEnd = true),
                ),
            transitions =
                listOf(
                    transition("start_work", "open", "in_progress"),
                    transition("discard", "open", "done"),
                    transition("to_review", "in_progress", "review", condition = "field.estimate_min > 0"),
                    transition("back", "in_progress", "open"),
                    transition("approve", "review", "done", condition = "hasRole('reviewer')"),
                    transition("rework", "review", "in_progress"),
                ),
        )

    fun simpleV2(v1: WorkflowModel): WorkflowModel {
        val removedStatus = StatusKey("review")
        val removedTransitions = setOf("to_review", "approve", "rework").map(::TransitionKey).toSet()
        return WorkflowModel(
            definitionId = v1.definitionId,
            definitionVersionId = UUID.randomUUID(),
            version = 2,
            initial = v1.initial,
            statuses = v1.statuses.filter { it.key != removedStatus },
            transitions =
                v1.transitions.filter { it.key !in removedTransitions } +
                    transition("finish", "in_progress", "done"),
        )
    }

    fun withTimer(v1: WorkflowModel): WorkflowModel =
        WorkflowModel(
            definitionId = v1.definitionId,
            definitionVersionId = UUID.randomUUID(),
            version = 3,
            initial = v1.initial,
            statuses = v1.statuses + status("waiting", IN_PROGRESS),
            transitions =
                v1.transitions +
                    listOf(
                        transition("ask", "open", "waiting"),
                        transition("answer", "waiting", "open"),
                        transition("auto_close", "waiting", "done", timerAfter = Duration.ofHours(48)),
                    ),
        )

    private fun status(
        key: String,
        category: StatusCategory,
        isEnd: Boolean = false,
    ) = StatusDef(UUID.randomUUID(), StatusKey(key), category, isEnd)

    private fun transition(
        key: String,
        from: String,
        to: String,
        condition: String? = null,
        timerAfter: Duration? = null,
    ) = TransitionDef(TransitionKey(key), StatusKey(from), StatusKey(to), condition, timerAfter)
}
