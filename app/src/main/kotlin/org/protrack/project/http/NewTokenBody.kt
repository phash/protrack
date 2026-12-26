package org.protrack.project.http

import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType
import org.protrack.project.PermissionAction
import org.protrack.project.TokenLimits

private const val DEFAULT_DAYS = 30

object NewTokenBody : BodySchema("NewToken", "Entweder `allProjects: true` oder `projectIds`.") {
    val name = required("name", BodyType.TEXT, "1 bis ${TokenLimits.NAME} Zeichen, ohne Leerraum am Rand gezählt.")
    val allProjects =
        withDefault(
            "allProjects",
            BodyType.FLAG,
            false,
            nullable = true,
            description = "Alle Projekte, in denen der Mensch Mitglied ist, auch künftige.",
        )
    val projectIds =
        optional("projectIds", BodyType.listOf(BodyType.ID).limited("minItems" to 1, "maxItems" to TokenLimits.PROJECTS))
    val actions =
        withDefault(
            "actions",
            BodyType.listOf(ACTION),
            listOf(PermissionAction.VIEW),
            shown = listOf(PermissionAction.VIEW.key),
            nullable = true,
            description = "`view` ist immer dabei. Für Tokens gesperrt, 400 `token.actionBlocked`: $BLOCKED_ACTIONS.",
        )
    val validDays =
        withDefault(
            "validDays",
            BodyType.INT.limited("minimum" to 1, "maximum" to TokenLimits.DAYS),
            DEFAULT_DAYS,
            nullable = true,
        )
}
