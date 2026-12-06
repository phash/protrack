package org.protrack.query

import org.protrack.common.SqlFragment
import org.protrack.project.PermissionAction
import org.protrack.query.internal.AccessPredicateSql
import java.util.UUID

/** Rechteprüfung in SQL (Konzept 3.2, 9, 12): Die Bedingung steht in derselben Abfrage, die sortiert, paginiert oder zählt. */
object AccessPredicate {
    private val ALIAS = Regex("^[a-z][a-z0-9_]{0,15}$")

    /** SQL-Bedingung für eine Zeile von v_workitem_item_v1 mit dem Alias [itemAlias]. Parameter: userId, action. */
    fun workItem(
        itemAlias: String,
        userId: UUID,
        action: PermissionAction = PermissionAction.VIEW,
    ): SqlFragment {
        require(ALIAS.matches(itemAlias)) { "Invalid item alias: '$itemAlias'" }
        return SqlFragment(AccessPredicateSql.workItem(itemAlias), mapOf("userId" to userId, "action" to action.key))
    }
}
