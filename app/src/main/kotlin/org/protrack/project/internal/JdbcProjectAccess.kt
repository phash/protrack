package org.protrack.project.internal

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.project.PermissionAction
import org.protrack.project.Project
import org.protrack.project.ProjectAccess
import org.protrack.project.ProjectActions
import org.protrack.project.ProjectException
import org.protrack.project.RefusalCause
import org.protrack.project.TokenForbiddenException
import org.protrack.project.TokenInvalidException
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

    override fun effectiveActions(actor: Actor): List<ProjectActions> {
        val who = principalOf(actor) ?: return emptyList()
        val isAgent = actor.kind == ActorKind.AGENT
        // Eine Zeile der View je Aktion und Projekt; ohne sie bleibt die Aktion NULL und das Projekt trotzdem stehen.
        val token =
            """
            LEFT JOIN v_project_token_grant_v1 tg ON tg.token_id = :tokenId AND tg.user_id = :userId
                 AND tg.project_id = rg.project_id AND tg.action = rg.action
            """.trimIndent()
        val scope =
            """
            AND EXISTS (SELECT 1 FROM access_token t
                         WHERE t.id = :tokenId AND t.user_id = :userId AND ${inScope("rg.project_id")})
            """.trimIndent()
        return jdbc
            .sql(
                """
                SELECT ${JdbcProjects.COLUMNS}, a.actions
                  FROM project p
                  JOIN (
                      SELECT rg.project_id, string_agg(DISTINCT ${if (isAgent) "tg" else "rg"}.action, ',') AS actions
                        FROM v_identity_group_member_v1 gm
                        JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
                        ${if (isAgent) token else ""}
                       WHERE gm.user_id = :userId ${if (isAgent) scope else ""}
                       GROUP BY rg.project_id
                      HAVING bool_or(rg.action = :action)
                  ) a ON a.project_id = p.id
                 ORDER BY p.key
                """.trimIndent(),
            ).params(who.params)
            .param("action", PermissionAction.VIEW.key)
            .query { rs, _ ->
                val keys = rs.getString("actions").orEmpty().split(',')
                ProjectActions(JdbcProjects.project(rs), PermissionAction.entries.filterTo(linkedSetOf()) { it.key in keys })
            }.list()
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

    override fun refusal(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
        levelId: UUID?,
    ): RuntimeException? {
        if (actor.kind != ActorKind.AGENT) return null
        val token = tokenIn(actor, projectId, action)
        if (token == null || !token.isValid) return TokenInvalidException()
        val person = Principal(actor.principalId!!)
        if (levels(person, projectId, PermissionAction.VIEW).isEmpty()) return ProjectException("project.notFound", 404)
        if (!token.isInScope) return TokenForbiddenException(action, RefusalCause.TOKEN)
        if (!token.isAdmitted) return TokenForbiddenException(action, RefusalCause.PROJECT)
        // Die harte Sperre liegt nie am Menschen, auch wenn ihm das Recht ebenfalls fehlt.
        if (action.agentBlocked) return TokenForbiddenException(action, RefusalCause.TOKEN)
        val allowed = levels(person, projectId, action)
        val reason =
            when {
                if (levelId == null) allowed.isEmpty() else levelId !in allowed -> RefusalCause.USER
                !token.hasAction -> RefusalCause.TOKEN
                else -> RefusalCause.PROJECT
            }
        return TokenForbiddenException(action, reason)
    }

    private class TokenInProject(
        val isValid: Boolean,
        val isInScope: Boolean,
        /** Die Agentengrenze ist nicht „aus“, und das Projekt sperrt den Token nicht. */
        val isAdmitted: Boolean,
        val hasAction: Boolean,
    )

    /** Die Bestandteile von `v_project_token_grant_v1` einzeln; null, wenn es den Token dieses Menschen nicht gibt. */
    private fun tokenIn(
        actor: Actor,
        projectId: UUID,
        action: PermissionAction,
    ): TokenInProject? =
        jdbc
            .sql(
                """
                SELECT t.revoked_at IS NULL AND t.expires_at > statement_timestamp() AS is_valid,
                       ${inScope(":projectId")} AS is_in_scope,
                       EXISTS (SELECT 1 FROM project_agent_limit l WHERE l.project_id = :projectId AND l.mode <> 'off')
                           AND NOT EXISTS (SELECT 1 FROM project_token_block b WHERE b.project_id = :projectId AND b.token_id = t.id)
                           AS is_admitted,
                       EXISTS (SELECT 1 FROM access_token_action a WHERE a.token_id = t.id AND a.action = :action) AS has_action
                  FROM access_token t
                 WHERE t.id = :tokenId AND t.user_id = :userId
                """.trimIndent(),
            ).param("projectId", projectId)
            .param("action", action.key)
            .param("tokenId", actor.tokenId)
            .param("userId", actor.principalId)
            .query { rs, _ ->
                TokenInProject(
                    rs.getBoolean("is_valid"),
                    rs.getBoolean("is_in_scope"),
                    rs.getBoolean("is_admitted"),
                    rs.getBoolean("has_action"),
                )
            }.optional()
            .orElse(null)

    /** Bedingung an `access_token t`: Das Projekt gehört zum Zuschnitt. */
    private fun inScope(projectId: String) =
        "(t.all_projects OR EXISTS (SELECT 1 FROM access_token_project tp WHERE tp.token_id = t.id AND tp.project_id = $projectId))"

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
