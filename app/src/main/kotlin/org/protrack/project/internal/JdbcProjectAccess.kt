package org.protrack.project.internal

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.project.PermissionAction
import org.protrack.project.Project
import org.protrack.project.ProjectAccess
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Liest dieselben Views wie die Rechteprüfung in SQL (`query.internal.AccessPredicateSql`): Gruppen des Benutzers aus
 * `v_identity_group_member_v1`, Aktionen je Projekt aus `v_project_role_grant_v1` (Spec S1-1b 7.4). Für einen Agenten kommt die Bedingung
 * auf `v_project_token_grant_v1` hinzu (Spec S1-7 4.2); für Menschen bleibt der Wortlaut ohne Zusatz.
 */
@Repository
@Transactional(readOnly = true)
class JdbcProjectAccess(
    private val jdbc: JdbcClient,
) : ProjectAccess {
    override fun visibleProjects(actor: Actor): List<Project> {
        val who = principalOf(actor) ?: return emptyList()
        return jdbc
            .sql(
                """
                SELECT ${JdbcProjects.COLUMNS} FROM project p
                 WHERE EXISTS (
                     SELECT 1
                       FROM v_identity_group_member_v1 gm
                       JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
                      WHERE gm.user_id = :userId AND rg.action = :action AND rg.project_id = p.id${who.tokenAllows("p.id")}
                 )
                 ORDER BY p.key
                """.trimIndent(),
            ).params(who.params)
            .param("action", PermissionAction.VIEW.key)
            .query { rs, _ -> JdbcProjects.project(rs) }
            .list()
    }

    override fun can(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ): Boolean {
        val who = principalOf(actor) ?: return false
        return jdbc
            .sql(
                """
                SELECT EXISTS (
                    SELECT 1
                      FROM v_identity_group_member_v1 gm
                      JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
                     WHERE gm.user_id = :userId AND rg.action = :action AND rg.project_id = :projectId${who.tokenAllows(":projectId")}
                )
                """.trimIndent(),
            ).params(who.params)
            .param("action", action.key)
            .param("projectId", projectId)
            .query(Boolean::class.java)
            .single()
    }

    override fun clearedLevels(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ): Set<UUID> = principalOf(actor)?.let { levels(it, projectId, action) }.orEmpty()

    override fun levelsVisibleTo(
        userId: UUID,
        projectId: UUID,
    ): Set<UUID> = levels(Principal(userId), projectId, PermissionAction.VIEW)

    private fun levels(
        who: Principal,
        projectId: UUID,
        action: PermissionAction,
    ): Set<UUID> {
        val token = who.tokenAllows(":projectId")
        return jdbc
            .sql(
                """
                SELECT DISTINCT sl.id
                  FROM v_identity_group_member_v1 gm
                  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
                  JOIN v_project_security_level_v1 sl ON sl.rank <= rg.clearance_rank
                 WHERE gm.user_id = :userId AND rg.action = :action AND rg.project_id = :projectId AND sl.project_id = :projectId$token
                """.trimIndent(),
            ).params(who.params)
            .param("action", action.key)
            .param("projectId", projectId)
            .query { rs, _ -> rs.getObject("id", UUID::class.java) }
            .set()
    }

    override fun roleKeys(
        userId: UUID,
        projectId: UUID,
    ): Set<String> =
        jdbc
            .sql(
                """
                SELECT DISTINCT r.key
                  FROM v_identity_group_member_v1 gm
                  JOIN project_member pm ON pm.group_id = gm.group_id
                  JOIN role r ON r.id = pm.role_id
                 WHERE gm.user_id = :userId AND pm.project_id = :projectId
                """.trimIndent(),
            ).param("userId", userId)
            .param("projectId", projectId)
            .query(String::class.java)
            .list()
            .filterNotNull()
            .toSet()

    /** Das System hat keine Rechte. */
    private fun principalOf(actor: Actor): Principal? =
        when (actor.kind) {
            ActorKind.HUMAN -> Principal(actor.principalId!!)
            ActorKind.AGENT -> Principal(actor.principalId!!, actor.tokenId!!)
            ActorKind.SYSTEM -> null
        }

    /** Mensch, dessen Rechte zählen; mit [tokenId] handelt ein Agent in seinem Auftrag. */
    private class Principal(
        userId: UUID,
        private val tokenId: UUID? = null,
    ) {
        val params: Map<String, UUID> = listOfNotNull("userId" to userId, tokenId?.let { "tokenId" to it }).toMap()

        /** Zusatz ans Ende der Bedingung: Der Token darf `:action` im Projekt [projectId]. Für den Menschen selbst leer. */
        fun tokenAllows(projectId: String): String =
            if (tokenId == null) {
                ""
            } else {
                " AND EXISTS (SELECT 1 FROM v_project_token_grant_v1 tg WHERE tg.token_id = :tokenId AND tg.user_id = :userId " +
                    "AND tg.action = :action AND tg.project_id = $projectId)"
            }
    }
}
