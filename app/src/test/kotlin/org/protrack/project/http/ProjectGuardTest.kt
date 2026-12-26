package org.protrack.project.http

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

class ProjectGuardTest {
    private val project = UUID.randomUUID().let { Project(it, "PT", "PT", "UTC", it, it, it) }
    private val projects = mock(Projects::class.java).also { `when`(it.findByKey("PT")).thenReturn(project) }
    private val current = mock(CurrentActor::class.java)
    private val guard = ProjectGuard(projects, EveryRight, current)

    private fun acting(actor: Actor) = `when`(current.caller()).thenReturn(CurrentActor.Caller(actor, isAdmin = false))

    /** Auch wenn die Rechteabfrage „verwalten“ einmal hergäbe. */
    @Test
    fun `an agent reads but never administers`() {
        val human = UUID.randomUUID()
        acting(Actor.agent(human, UUID.randomUUID()))
        assertThat(guard.visible("PT").second).isFalse()
        val refused = catchThrowableOfType(ProjectException::class.java) { guard.administrable("PT") }
        assertThat(refused.key to refused.status).isEqualTo("auth.forbidden" to 403)

        acting(Actor.human(human))
        assertThat(guard.visible("PT").second).isTrue()
    }
}
