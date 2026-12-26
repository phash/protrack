package org.protrack.architecture.fixture.actorrule

import org.protrack.common.Actor
import org.protrack.identity.Account
import org.protrack.identity.CurrentAccount
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.springframework.security.core.context.SecurityContextHolder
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

class ReadsTheAdminFlag {
    fun direct(account: Account) = account.isAdmin

    fun byReference(accounts: List<Account>) = accounts.map(Account::isAdmin)

    fun byDestructuring(account: Account): Boolean {
        val (_, _, _, _, flag) = account
        return flag
    }
}

class ReadsTheSecurityContext {
    fun name() = SecurityContextHolder.getContext().authentication?.name
}

class AsksInAnInternalMethod {
    internal fun mayDoInternally(
        userId: UUID,
        action: PermissionAction = PermissionAction.VIEW,
    ) = userId.toString() == action.key

    fun lambdas(actions: List<PermissionAction>) = actions.map { action: PermissionAction -> action.key }
}

/** Kleinschreibung und ein Name in Anführungszeichen dürfen die Suche im SQL nicht umgehen. */
const val LOWER_CASE_SQL = """select 1 from "v_identity_group_member_v1" gm"""
