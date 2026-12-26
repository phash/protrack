package org.protrack.query

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.SqlFragment
import org.protrack.project.PermissionAction
import org.protrack.query.internal.AccessPredicateSql

/** Rechteprüfung in SQL (Konzept 3.2, 9, 12): Die Bedingung steht in derselben Abfrage, die sortiert, paginiert oder zählt. */
object AccessPredicate {
    private val ALIAS = Regex("^[a-z][a-z0-9_]{0,15}$")

    /**
     * SQL-Bedingung für eine Zeile von v_workitem_item_v1 mit dem Alias [itemAlias]: Der Handelnde hat [action] am Ticket. Parameter:
     * userId, action, bei einem Agenten auch tokenId. Für ihn muss zusätzlich sein Token die Aktion im Projekt dürfen (Spec S1-7 4.2); für das
     * System trifft sie auf keine Zeile zu.
     */
    fun workItem(
        itemAlias: String,
        actor: Actor,
        action: PermissionAction = PermissionAction.VIEW,
    ): SqlFragment {
        require(ALIAS.matches(itemAlias)) { "Invalid item alias: '$itemAlias'" }
        val rights = AccessPredicateSql.workItem(itemAlias)
        val params = mapOf("userId" to actor.principalId, "action" to action.key)
        return when (actor.kind) {
            ActorKind.HUMAN -> SqlFragment(rights, params)
            ActorKind.AGENT -> SqlFragment("($rights\nAND ${AccessPredicateSql.token(itemAlias)})", params + ("tokenId" to actor.tokenId))
            ActorKind.SYSTEM -> SqlFragment("FALSE", emptyMap())
        }
    }
}
