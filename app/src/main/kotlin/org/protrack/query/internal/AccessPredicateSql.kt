package org.protrack.query.internal

/**
 * Wortlaut der Bedingung aus dem Plan, Abschnitt „Rechteprüfung in SQL", Wortlaut A (Nachtrag, E-G3-4). Den Alias prüft
 * [org.protrack.query.AccessPredicate]. Die Bedingungen auf die äußere Zeile stehen nur im WHERE, nicht im JOIN … ON; so kann
 * PostgreSQL das EXISTS in einen Semi-Join umwandeln und die erlaubte Menge einmal je Abfrage statt je Zeile berechnen.
 */
internal object AccessPredicateSql {
    fun workItem(itemAlias: String): String =
        """
        EXISTS (
          SELECT 1
          FROM v_identity_group_member_v1 gm
          JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
          JOIN v_project_security_level_v1 sl ON sl.rank <= rg.clearance_rank
          WHERE gm.user_id = :userId
            AND rg.action = :action
            AND rg.project_id = $itemAlias.project_id
            AND sl.id = $itemAlias.security_level_id
        )
        """.trimIndent()
}
