package org.protrack.project.http

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.protrack.common.Actor
import org.protrack.identity.Groups
import org.protrack.project.CurrentActor
import org.protrack.project.PermissionSchemes
import org.protrack.project.Project
import org.protrack.project.ProjectAccess
import org.protrack.project.Projects
import org.protrack.project.Roles
import org.protrack.project.SecuritySchemes
import org.protrack.testsupport.EveryRight
import java.util.UUID

class ProjectControllerTest {
    private val project = UUID.randomUUID().let { Project(it, "PT", "PT", "UTC", it, it, it) }
    private val projects = mock(Projects::class.java).also { `when`(it.findByKey("PT")).thenReturn(project) }
    private val current = mock(CurrentActor::class.java)
    private val access =
        object : ProjectAccess by EveryRight {
            override fun visibleProjects(actor: Actor) = listOf(project)
        }
    private val controller =
        ProjectController(
            projects,
            access,
            ProjectGuard(projects, access, current),
            current,
            mock(Roles::class.java),
            mock(PermissionSchemes::class.java),
            mock(SecuritySchemes::class.java),
            mock(Groups::class.java),
        )

    private fun flags(actor: Actor): Set<Pair<Boolean, Boolean>> {
        `when`(current.require()).thenReturn(actor)
        `when`(current.caller()).thenReturn(CurrentActor.Caller(actor, isAdmin = false))
        return (controller.list() + controller.get("PT")).map { it.canAdminister to it.canDeployWorkflows }.toSet()
    }

    /** Auch wenn die Rechteabfrage beides einmal hergäbe. */
    @Test
    fun `an agent is told that it neither administers nor deploys`() {
        val human = UUID.randomUUID()
        assertThat(flags(Actor.agent(human, UUID.randomUUID()))).containsExactly(false to false)
        assertThat(flags(Actor.human(human))).containsExactly(true to true)
    }
}
