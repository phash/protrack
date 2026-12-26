package org.protrack.workflow.http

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

class WorkflowScopeTest {
    private val project = UUID.randomUUID().let { Project(it, "PT", "PT", "UTC", it, it, it) }
    private val projects = mock(Projects::class.java).also { `when`(it.findByKey("PT")).thenReturn(project) }
    private val current = mock(CurrentActor::class.java)
    private val scope = WorkflowScope(projects, EveryRight, current)

    /** Auch wenn die Rechteabfrage das Recht einmal hergäbe. */
    @Test
    fun `an agent reads but never deploys`() {
        val human = UUID.randomUUID()
        `when`(current.require()).thenReturn(Actor.agent(human, UUID.randomUUID()))
        assertThat(scope.canDeploy(scope.visible("PT"))).isFalse()
        val refused = catchThrowableOfType(ProjectException::class.java) { scope.deployable("PT") }
        assertThat(refused.key to refused.status).isEqualTo("auth.forbidden" to 403)

        `when`(current.require()).thenReturn(Actor.human(human))
        assertThat(scope.canDeploy(scope.deployable("PT"))).isTrue()
    }
}
