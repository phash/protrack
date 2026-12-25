package org.protrack.workflow

import org.protrack.workflow.StatusCategory.DONE
import org.protrack.workflow.StatusCategory.IN_PROGRESS
import org.protrack.workflow.StatusCategory.OPEN
import java.util.UUID

data class TemplateStatus(
    val key: StatusKey,
    val name: String,
    val category: StatusCategory,
    val isEnd: Boolean,
)

/** Ausgangspunkt für eine neue Definition; [key] ist fest, [name] steht in der Oberfläche. */
data class WorkflowTemplate(
    val key: String,
    val name: String,
    val initial: StatusKey,
    val statuses: List<TemplateStatus>,
    val transitions: List<TransitionDef>,
) {
    /** Version 1 einer neuen Definition; [statusId] liefert die ID je Status. */
    fun toModel(
        definitionId: UUID,
        definitionVersionId: UUID,
        statusId: (StatusKey) -> UUID,
    ): WorkflowModel =
        WorkflowModel(
            definitionId = definitionId,
            definitionVersionId = definitionVersionId,
            version = 1,
            initial = initial,
            statuses = statuses.map { StatusDef(statusId(it.key), it.key, it.category, it.isEnd, it.name) },
            transitions = transitions,
        )
}

/** Die vier Vorlagen aus Spec S1-3, 7.6. */
object WorkflowTemplates {
    private val simple =
        template(
            "simple",
            "Einfach",
            statuses =
                listOf(
                    status("open", "Offen", OPEN),
                    status("in_progress", "In Arbeit", IN_PROGRESS),
                    end("done", "Erledigt"),
                ),
            transitions =
                listOf(
                    transition("start_work", "Arbeit beginnen", "open", "in_progress"),
                    transition("finish", "Erledigen", "in_progress", "done"),
                    transition("stop_work", "Zurück zu Offen", "in_progress", "open"),
                ),
        )

    private val software =
        template(
            "software",
            "Software",
            statuses =
                listOf(
                    status("open", "Offen", OPEN),
                    status("in_progress", "In Arbeit", IN_PROGRESS),
                    status("review", "Review", IN_PROGRESS),
                    end("done", "Erledigt"),
                    end("discarded", "Verworfen"),
                ),
            transitions =
                listOf(
                    transition("start_work", "Arbeit beginnen", "open", "in_progress"),
                    transition("discard_open", "Verwerfen", "open", "discarded"),
                    transition("to_review", "Zum Review", "in_progress", "review"),
                    transition("stop_work", "Zurück zu Offen", "in_progress", "open"),
                    transition("discard_in_progress", "Verwerfen", "in_progress", "discarded"),
                    transition("finish", "Erledigen", "review", "done"),
                    transition("rework", "Nacharbeiten", "review", "in_progress"),
                    transition("discard_review", "Verwerfen", "review", "discarded"),
                ),
        )

    private val bug =
        template(
            "bug",
            "Bug",
            statuses =
                listOf(
                    status("new", "Neu", OPEN),
                    status("confirmed", "Bestätigt", OPEN),
                    status("in_progress", "In Arbeit", IN_PROGRESS),
                    status("review", "Review", IN_PROGRESS),
                    end("fixed", "Behoben"),
                    end("rejected", "Abgelehnt"),
                ),
            transitions =
                listOf(
                    transition("confirm", "Bestätigen", "new", "confirmed"),
                    transition("reject_new", "Ablehnen", "new", "rejected"),
                    transition("start_work", "Arbeit beginnen", "confirmed", "in_progress"),
                    transition("reject_confirmed", "Ablehnen", "confirmed", "rejected"),
                    transition("to_review", "Zum Review", "in_progress", "review"),
                    transition("stop_work", "Zurück zu Bestätigt", "in_progress", "confirmed"),
                    transition("reject_in_progress", "Ablehnen", "in_progress", "rejected"),
                    transition("fix", "Als behoben melden", "review", "fixed"),
                    transition("rework", "Nacharbeiten", "review", "in_progress"),
                    transition("reject_review", "Ablehnen", "review", "rejected"),
                ),
        )

    private val approval =
        template(
            "approval",
            "Freigabe",
            statuses =
                listOf(
                    status("draft", "Entwurf", OPEN),
                    status("in_review", "In Prüfung", IN_PROGRESS),
                    end("approved", "Freigegeben"),
                    end("rejected", "Abgelehnt"),
                ),
            transitions =
                listOf(
                    transition("submit", "Zur Prüfung geben", "draft", "in_review"),
                    transition("approve", "Freigeben", "in_review", "approved"),
                    transition("revise", "Zurück zum Entwurf", "in_review", "draft"),
                    transition("reject", "Ablehnen", "in_review", "rejected"),
                ),
        )

    val all: List<WorkflowTemplate> = listOf(simple, software, bug, approval)

    private fun template(
        key: String,
        name: String,
        statuses: List<TemplateStatus>,
        transitions: List<TransitionDef>,
    ) = WorkflowTemplate(key, name, statuses.first().key, statuses, transitions)

    private fun status(
        key: String,
        name: String,
        category: StatusCategory,
    ) = TemplateStatus(StatusKey(key), name, category, isEnd = false)

    private fun end(
        key: String,
        name: String,
    ) = TemplateStatus(StatusKey(key), name, DONE, isEnd = true)

    private fun transition(
        key: String,
        name: String,
        from: String,
        to: String,
    ) = TransitionDef(TransitionKey(key), StatusKey(from), StatusKey(to), name = name)
}
