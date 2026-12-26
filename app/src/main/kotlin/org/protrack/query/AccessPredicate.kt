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
     * userId, action. Für Agenten und das System trifft sie noch auf keine Zeile zu (Spec S1-7 4.2).
     */
    fun workItem(
        itemAlias: String,
        actor: Actor,
        action: PermissionAction = PermissionAction.VIEW,
    ): SqlFragment {
        require(ALIAS.matches(itemAlias)) { "Invalid item alias: '$itemAlias'" }
        if (actor.kind != ActorKind.HUMAN) return SqlFragment("FALSE", emptyMap())
        return SqlFragment(AccessPredicateSql.workItem(itemAlias), mapOf("userId" to actor.principalId, "action" to action.key))
    }
}
