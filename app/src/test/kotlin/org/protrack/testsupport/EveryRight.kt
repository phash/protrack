package org.protrack.testsupport

import org.protrack.common.Actor
import org.protrack.project.PermissionAction
import org.protrack.project.Project
import org.protrack.project.ProjectAccess
import org.protrack.project.ProjectActions
import java.util.UUID

/** Gibt jedem Handelnden jedes Recht; so zeigt ein Test, dass eine Stelle Agenten von sich aus abweist. */
object EveryRight : ProjectAccess {
    override fun visibleProjects(actor: Actor): List<Project> = emptyList()

    override fun effectiveActions(actor: Actor): List<ProjectActions> = emptyList()

    override fun can(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ) = true

    override fun clearedLevels(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ): Set<UUID> = emptySet()

    override fun refusal(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
        levelId: UUID?,
    ): RuntimeException? = null

    override fun levelsVisibleTo(
        userId: UUID,
        projectId: UUID,
    ): Set<UUID> = emptySet()

    override fun roleKeys(
        userId: UUID,
        projectId: UUID,
    ): Set<String> = emptySet()
}
