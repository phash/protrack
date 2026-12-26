package org.protrack.project.http

import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType
import org.protrack.project.PermissionAction

private const val DEFAULT_DAYS = 30

object NewTokenBody : BodySchema("NewToken", "Entweder `allProjects: true` oder `projectIds`.") {
    val name = required("name", BodyType.TEXT)
    val allProjects =
        withDefault(
            "allProjects",
            BodyType.FLAG,
            false,
            nullable = true,
            description = "Alle Projekte, in denen der Mensch Mitglied ist, auch künftige.",
        )
    val projectIds = optional("projectIds", BodyType.listOf(BodyType.ID))
    val actions =
        withDefault(
            "actions",
            BodyType.listOf(BodyType.oneOf(PermissionAction.entries.associateBy { it.key })),
            listOf(PermissionAction.VIEW),
            shown = listOf(PermissionAction.VIEW.key),
            nullable = true,
            description =
                "`view` ist immer dabei. Für Tokens gesperrt, 400 `token.actionBlocked`: " +
                    PermissionAction.entries.filter { it.agentBlocked }.joinToString { "`${it.key}`" } + ".",
        )
    val validDays = withDefault("validDays", BodyType.INT, DEFAULT_DAYS, nullable = true)
}
