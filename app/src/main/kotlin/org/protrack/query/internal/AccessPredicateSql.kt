package org.protrack.query.internal

/** Wortlaut der Bedingung aus dem Plan, Abschnitt „Rechteprüfung in SQL". Den Alias prüft [org.protrack.query.AccessPredicate]. */
internal object AccessPredicateSql {
    fun workItem(itemAlias: String): String =
        """
        EXISTS (
          SELECT 1
          FROM v_identity_group_member_v1 gm
          JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
          JOIN v_project_security_level_v1 sl ON sl.id = $itemAlias.security_level_id
          WHERE gm.user_id = :userId
            AND rg.project_id = $itemAlias.project_id
            AND rg.action = :action
            AND sl.rank <= rg.clearance_rank
        )
        """.trimIndent()
}
