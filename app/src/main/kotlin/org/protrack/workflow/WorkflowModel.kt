package org.protrack.workflow

import java.time.Duration
import java.util.UUID

internal val KEY_PATTERN = Regex("^[a-z][a-z0-9_]{0,39}$")

@JvmInline
value class StatusKey(
    val value: String,
) {
    init {
        require(KEY_PATTERN.matches(value)) { "Invalid status key: '$value'" }
    }
}

@JvmInline
value class TransitionKey(
    val value: String,
) {
    init {
        require(KEY_PATTERN.matches(value)) { "Invalid transition key: '$value'" }
    }
}

enum class StatusCategory { OPEN, IN_PROGRESS, DONE }

/**
 * [name] und [category] sind bei einem aus dem BPMN gelesenen Modell eine Momentaufnahme vom Speichern der Version. Die heutigen
 * Werte gehören zum Status und stehen in `workflow_status`; sie werden erst außerhalb von Leser und Registry darübergelegt.
 */
data class StatusDef(
    val id: UUID,
    val key: StatusKey,
    val category: StatusCategory,
    val isEnd: Boolean,
    val name: String = key.value,
)

data class TransitionDef(
    val key: TransitionKey,
    val from: StatusKey,
    val to: StatusKey,
    /** Source text for the expression checker. */
    val condition: String? = null,
    /** If set: interrupting timer boundary that fires without a user. */
    val timerAfter: Duration? = null,
    val name: String = key.value,
) {
    init {
        if (timerAfter != null) {
            require(timerAfter > Duration.ZERO) { "Transition ${key.value}: timerAfter must be positive" }
            require(condition == null) { "Transition ${key.value}: a timer transition must not have a condition" }
        }
    }
}

data class WorkflowModel(
    val definitionId: UUID,
    val definitionVersionId: UUID,
    val version: Int,
    val initial: StatusKey,
    val statuses: List<StatusDef>,
    val transitions: List<TransitionDef>,
) {
    init {
        val statusKeys = statuses.map { it.key }
        require(statusKeys.size == statusKeys.toSet().size) { "Status keys must be unique" }
        val transitionKeys = transitions.map { it.key }
        require(transitionKeys.size == transitionKeys.toSet().size) { "Transition keys must be unique" }
        val initialStatus = statuses.firstOrNull { it.key == initial }
        require(initialStatus != null) { "Initial status ${initial.value} is unknown" }
        require(!initialStatus.isEnd) { "Initial status ${initial.value} must not be an end status" }
        val known = statusKeys.toSet()
        for (t in transitions) {
            require(t.from in known) { "Transition ${t.key.value}: unknown from status ${t.from.value}" }
            require(t.to in known) { "Transition ${t.key.value}: unknown to status ${t.to.value}" }
        }
    }

    val needsEngine: Boolean get() = transitions.any { it.timerAfter != null }

    fun status(key: StatusKey): StatusDef? = statuses.firstOrNull { it.key == key }

    fun transitionsFrom(status: StatusKey): List<TransitionDef> = transitions.filter { it.from == status }
}
