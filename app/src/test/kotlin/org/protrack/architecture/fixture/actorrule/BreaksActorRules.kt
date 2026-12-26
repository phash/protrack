package org.protrack.architecture.fixture.actorrule

import org.protrack.common.Actor
import org.protrack.identity.CurrentAccount
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import java.util.UUID

class MakesActors {
    fun human(id: UUID) = Actor.human(id)

    fun agents(ids: List<UUID>) = ids.map { Actor.agent(it, it) }

    fun byReference(ids: List<UUID>) = ids.map(Actor::human)
}

class ReadsTheLogin(
    private val currentAccount: CurrentAccount,
) {
    fun id() = currentAccount.require().id
}

interface AsksWithAnAccountId {
    fun mayDo(
        userId: UUID,
        projectId: UUID,
        action: PermissionAction,
    ): Boolean
}

interface AsksWithAnActor {
    fun mayDo(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ): Boolean
}

class AsksAboutAThirdAccount(
    private val access: ProjectAccess,
) {
    fun roles(
        userId: UUID,
        projectId: UUID,
    ) = access.roleKeys(userId, projectId)
}
