package org.protrack.workflow.http

import org.protrack.common.http.BodyField
import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType
import org.protrack.workflow.KEY_PATTERN
import org.protrack.workflow.StatusCategory
import org.protrack.workflow.StatusKey
import org.protrack.workflow.TransitionKey

/** Aufzählungen stehen in der API klein geschrieben, wie in der Datenbank. */
internal val Enum<*>.apiKey get() = name.lowercase()

/** Das Muster der Schlüssel prüfen nur ihre Klassen. */
private val PATTERN = mapOf("pattern" to KEY_PATTERN.pattern)
private val STATUS_KEY = BodyType.TEXT.map(PATTERN, ::StatusKey)
private val TRANSITION_KEY = BodyType.TEXT.map(PATTERN, ::TransitionKey)

object StatusBody : BodySchema("WorkflowStatusDraft") {
    val key = required("key", STATUS_KEY)
    val name = required("name", BodyType.TEXT)
    val category = required("category", BodyType.oneOf(StatusCategory.entries.associateBy { it.apiKey }))
    val isEnd = required("isEnd", BodyType.FLAG)
}

object TransitionBody : BodySchema("WorkflowTransitionDraft") {
    val key = required("key", TRANSITION_KEY)
    val name = required("name", BodyType.TEXT)
    val from = required("from", STATUS_KEY)
    val to = required("to", STATUS_KEY)

    /** Muss dastehen, sonst fiele eine Bedingung still weg, wenn ein Aufrufer sie vergisst. */
    val condition = nullable("condition", BodyType.TEXT, "`null` heißt ohne Bedingung.")
}

object WorkflowModelBody : BodySchema("WorkflowModelDraft") {
    val initial = required("initial", STATUS_KEY, "Schlüssel des Startstatus.")
    val statuses = required("statuses", BodyType.listOf(BodyType.objectOf(StatusBody)))
    val transitions = required("transitions", BodyType.listOf(BodyType.objectOf(TransitionBody)))
}

/** Vollständiger neuer Stand. */
sealed class WorkflowFields(
    schemaName: String,
) : BodySchema(schemaName) {
    abstract val key: BodyField<out String?>
    val name = required("name", BodyType.TEXT)
    val model = required("model", BodyType.objectOf(WorkflowModelBody))
}

object NewWorkflowBody : WorkflowFields("NewWorkflow") {
    override val key = required("key", BodyType.TEXT)
}

object WorkflowChangeBody : WorkflowFields("WorkflowChange") {
    override val key = optional("key", BodyType.TEXT, "Unveränderlich; wer ihn nennt, nennt den bisherigen.")
}

object WorkflowBindingBody : BodySchema("WorkflowBinding") {
    val definitionId = required("definitionId", BodyType.ID)
}

object TransitionCallBody : BodySchema("TransitionCall") {
    val transition = required("transition", TRANSITION_KEY, "`key` eines Übergangs aus `GET …/workflow`.")
}

object ReopenBody : BodySchema("ReopenCall") {
    val targetStatus =
        optional("targetStatus", STATUS_KEY, "`key` aus `reopenTargets`. Fehlt er, gilt der letzte Status vor dem Abschluss.")
}
