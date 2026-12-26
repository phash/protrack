package org.protrack.testsupport

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.internal.JdbcProjectAccess
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.util.UUID

/**
 * Gibt Agenten in den Diensten die Rechte ihres Auftraggebers, bis es Tokens gibt (Spec S1-7, Aufgabe 2). Nur für Klassen, die prüfen, was
 * ein Agent hinterlässt; dass er heute nichts darf, prüft `AgentRightsIT` ohne diese Konfiguration.
 */
@TestConfiguration(proxyBeanMethods = false)
class AgentsActConfig {
    @Bean
    @Primary
    fun agentsAct(real: JdbcProjectAccess): ProjectAccess =
        object : ProjectAccess by real {
            override fun visibleProjects(actor: Actor) = real.visibleProjects(actor.asHuman())

            override fun can(
                actor: Actor,
                projectId: UUID,
                action: PermissionAction,
            ) = real.can(actor.asHuman(), projectId, action)

            override fun clearedLevels(
                actor: Actor,
                projectId: UUID,
                action: PermissionAction,
            ) = real.clearedLevels(actor.asHuman(), projectId, action)
        }

    private fun Actor.asHuman() = if (kind == ActorKind.AGENT) Actor.human(principalId!!) else this
}
