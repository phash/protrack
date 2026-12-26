package org.protrack.project.http

import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType
import org.protrack.project.AgentLimitMode
import org.protrack.project.PermissionAction

private val MODE = BodyType.oneOf(AgentLimitMode.entries.associateBy { it.key })

/** Aktion als [PermissionAction.key]. */
internal val ACTION = BodyType.oneOf(PermissionAction.entries.associateBy { it.key })

/** Aktionen der harten Sperre, als Aufzählung für Beschreibungen. */
internal val BLOCKED_ACTIONS = PermissionAction.entries.filter { it.agentBlocked }.joinToString { "`${it.key}`" }

/** Eigenes Schema und keine Klasse: Ein übergangener Schreibfehler in [actions] ließe jede Aktion zu. */
object AgentLimitBody : BodySchema("AgentLimitChange") {
    val mode = required("mode", MODE)
    val actions =
        optional(
            "actions",
            BodyType.listOf(ACTION),
            "Nur bei `read_write`. `null` heißt alle Aktionen, die der Token hat; dasselbe gilt, wenn das Feld fehlt. Eine leere Liste " +
                "ist dort 400 `agentLimit.actionsEmpty`. Immer gesperrt, 400 `agentLimit.actionBlocked`: $BLOCKED_ACTIONS.",
        )
}

/** Eigenes Schema: Nach einem Schreibfehler in [agentLimitDefault] bliebe eine zu weite Vorgabe unbemerkt stehen. */
object PermissionSchemeChangeBody : BodySchema("PermissionSchemeChange") {
    val name = optional("name", BodyType.TEXT)
    val agentLimitDefault = optional("agentLimitDefault", MODE, "Agentengrenze, mit der neue Projekte beginnen.")
}
