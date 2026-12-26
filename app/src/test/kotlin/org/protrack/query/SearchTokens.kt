package org.protrack.query

import org.protrack.common.Actor
import org.protrack.project.AgentLimitMode
import org.protrack.project.PermissionAction
import org.protrack.testsupport.TestData
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.UUID
import kotlin.random.Random

/**
 * Tokens der Nutzer von [world] mit zufälligem Zuschnitt, Aktionen, Sperren und Ende, dazu zufällige Agentengrenzen. Was ein Token sieht,
 * steht hier noch einmal, so einfach wie möglich (Spec S1-7 4.2, 4.4); was sein Mensch sieht, sagt [SearchWorld].
 */
class SearchTokens(
    private val world: SearchWorld,
    private val data: TestData,
    private val jdbc: JdbcClient,
    seed: Long,
) {
    class Token(
        val id: UUID,
        val user: UUID,
        /** null = alle Projekte. */
        val scope: Set<UUID>?,
        val actions: Set<PermissionAction>,
        val ending: String?,
    ) {
        val actor = Actor.agent(user, id)

        override fun toString() = "Token(scope=${scope?.size}, $actions, $ending)"
    }

    private val r = Random(seed)
    private val limits = mutableMapOf<UUID, AgentLimitMode?>()
    private var blocks = emptySet<Pair<UUID, UUID>>()

    /** Der erste sieht so viel wie sein Mensch, wo die Grenze es erlaubt; den vier nächsten fehlt je etwas Bestimmtes. */
    val tokens: List<Token> =
        listOf(
            token(world.users[0], null, READ, null),
            token(world.users[0], emptySet(), READ, null),
            token(world.users[0], null, setOf(PermissionAction.EDIT), null),
            token(world.users[0], null, READ, "revoked"),
            token(world.users[0], null, READ, "expired"),
        ) +
            List(6) { i ->
                val scope =
                    world.projects
                        .filter { r.nextInt(3) > 0 }
                        .map { it.id }
                        .toSet()
                val actions = if (r.nextBoolean()) READ else PermissionAction.entries.filterNot { it.agentBlocked }.toSet()
                token(world.users[i % 5], scope.takeIf { r.nextInt(3) > 0 }, actions, null)
            }

    init {
        shuffle()
    }

    private fun token(
        user: UUID,
        scope: Set<UUID>?,
        actions: Set<PermissionAction>,
        ending: String?,
    ): Token {
        val id = data.token(user, scope, actions)
        when (ending) {
            "revoked" -> "revoked_at = now()"
            "expired" -> "created_at = now() - interval '2 hours', expires_at = now() - interval '1 second'"
            else -> null
        }?.let { jdbc.sql("UPDATE access_token SET $it WHERE id = :id").param("id", id).update() }
        return Token(id, user, scope, actions, ending)
    }

    /** Neue Agentengrenzen und Sperren. */
    fun shuffle() {
        jdbc.sql("DELETE FROM project_agent_limit").update()
        jdbc.sql("DELETE FROM project_token_block").update()
        for (project in world.projects) {
            val mode = listOf(null, AgentLimitMode.OFF, AgentLimitMode.READ, AgentLimitMode.READ_WRITE, AgentLimitMode.READ_WRITE).random(r)
            limits[project.id] = mode
            // „Ansehen“ gilt auch, wenn die Liste es nicht nennt.
            mode?.let { data.agentLimit(project.id, it, setOf(PermissionAction.EDIT).takeIf { _ -> it == AgentLimitMode.READ_WRITE }) }
        }
        blocks =
            world.projects
                .flatMap { p -> tokens.map { p.id to it.id } }
                .filter { r.nextInt(5) == 0 }
                .toSet()
        for ((project, token) in blocks) {
            jdbc
                .sql("INSERT INTO project_token_block (project_id, token_id) VALUES (:project, :token)")
                .param("project", project)
                .param("token", token)
                .update()
        }
    }

    /** Woran [token] am Projekt scheitert, in der Reihenfolge aus Spec 4.4; null, wenn er es ansehen darf. */
    fun refusal(
        token: Token,
        project: WorldProject,
    ): String? =
        when {
            token.ending != null -> "token.invalid"
            !world.sees(token.user, project) -> "project.notFound"
            token.scope != null && project.id !in token.scope -> "view token"
            limits[project.id] in setOf(null, AgentLimitMode.OFF) || project.id to token.id in blocks -> "view project"
            PermissionAction.VIEW !in token.actions -> "view token"
            else -> null
        }

    private companion object {
        val READ = setOf(PermissionAction.VIEW)
    }
}
