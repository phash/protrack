package org.protrack.project.http

import org.protrack.project.AgentLimit
import org.protrack.project.AgentLimitMode
import org.protrack.project.PermissionAction
import org.protrack.project.PermissionScheme
import org.protrack.project.ProjectException
import java.util.UUID

data class RenameRequest(
    val name: String,
)

/** Aktionen als [PermissionAction.key]. */
data class GrantsRequest(
    val actions: List<String>,
)

/** Rechteschema in der API: Aktionen als [PermissionAction.key], Agentengrenze als [AgentLimitMode.key]. */
data class PermissionSchemeResponse(
    val id: UUID,
    val key: String,
    val name: String,
    val agentLimitDefault: String,
    val grants: Map<UUID, List<String>>,
) {
    companion object {
        fun of(s: PermissionScheme) =
            PermissionSchemeResponse(
                s.id,
                s.key,
                s.name,
                s.agentLimitDefault.key,
                s.grants.mapValues { (_, actions) -> actionKeys(actions)!! },
            )
    }
}

/** Agentengrenze in der API; [actions] null heißt alle Aktionen wie im Token. */
data class AgentLimitBody(
    val mode: String,
    val actions: List<String>? = null,
) {
    fun toLimit() = AgentLimit(mode(mode), actions?.let(::actions))

    companion object {
        fun of(l: AgentLimit) = AgentLimitBody(l.mode.key, actionKeys(l.actions))
    }
}

/** Sortiert in der Reihenfolge von [PermissionAction]. */
internal fun actionKeys(actions: Set<PermissionAction>?): List<String>? = actions?.sortedBy { it.ordinal }?.map { it.key }

/** Unbekannte Aktionen weist die API ab: 400 `request.invalid`. */
internal fun actions(keys: List<String>): Set<PermissionAction> =
    keys
        .map { PermissionAction.fromKey(it) ?: throw invalidRequest() }
        .toSet()

/** Unbekannte Modi weist die API ab: 400 `request.invalid`. */
internal fun mode(key: String): AgentLimitMode = AgentLimitMode.fromKey(key) ?: throw invalidRequest()

/** Leere oder nur aus Leerzeichen bestehende Namen weist die API ab: 400 `request.invalid` (wie in `identity.http`). */
internal fun requireText(value: String): String {
    if (value.isBlank()) throw invalidRequest()
    return value.trim()
}

private fun invalidRequest() = ProjectException("request.invalid", 400)
