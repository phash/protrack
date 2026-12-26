package org.protrack.workitem.http

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.protrack.common.Actor
import org.protrack.project.CurrentActor
import org.protrack.project.Project
import org.protrack.project.ProjectException
import org.protrack.project.Projects
import org.protrack.testsupport.EveryRight
import java.util.UUID

class ProjectScopeTest {
    private val project = UUID.randomUUID().let { Project(it, "PT", "PT", "UTC", it, it, it) }
    private val projects = mock(Projects::class.java).also { `when`(it.findByKey("PT")).thenReturn(project) }
    private val current = mock(CurrentActor::class.java)
    private val scope = ProjectScope(projects, EveryRight, current)

    private fun acting(actor: Actor) = `when`(current.caller()).thenReturn(CurrentActor.Caller(actor, isAdmin = false))

    /** Auch wenn die Rechteabfrage „verwalten“ einmal hergäbe. */
    @Test
    fun `an agent reads but never administers`() {
        val human = UUID.randomUUID()
        acting(Actor.agent(human, UUID.randomUUID()))
        assertThat(scope.readableTypes("PT").second).isFalse()
        val refused = catchThrowableOfType(ProjectException::class.java) { scope.manageableTypes("PT") }
        assertThat(refused.key to refused.status).isEqualTo("auth.forbidden" to 403)

        acting(Actor.human(human))
        assertThat(scope.readableTypes("PT").second).isTrue()
    }
}
