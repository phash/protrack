package org.protrack.perf.load

import org.springframework.jdbc.core.simple.JdbcClient
import java.util.SplittableRandom
import java.util.UUID
import javax.sql.DataSource
import kotlin.math.floor

/**
 * Liest beim Start die Ziel-IDs und baut die virtuellen Benutzer. The first floor(virtualUsers · hotProjectShare) users of the
 * dataset work in the hot project (P000), where they must have a role; the others work in the first project of their membership
 * by project key, the hot project left out.
 */
class Workload(
    dataSource: DataSource,
    profile: LoadProfile,
    seed: Long,
) {
    private val jdbc = JdbcClient.create(dataSource)

    val hotProjectId: UUID =
        jdbc.sql("SELECT id FROM v_project_project_v1 WHERE key = 'P000'").query(UUID::class.java).optional().orElseThrow {
            IllegalStateException("hot project P000 not found; generate a dataset first")
        }

    val users: List<VirtualUser>

    private val items: Map<UUID, Array<UUID>>

    init {
        require(profile.virtualUsers >= 1) { "at least one virtual user is required, was ${profile.virtualUsers}" }
        val hotUsers = floor(profile.virtualUsers * profile.hotProjectShare).toInt()
        users =
            (0 until profile.virtualUsers).map { i ->
                val login = "user%05d".format(i)
                val userId =
                    jdbc
                        .sql(
                            "SELECT id FROM v_identity_user_v1 WHERE login = ?",
                        ).param(login)
                        .query(UUID::class.java)
                        .optional()
                        .orElseThrow {
                            IllegalStateException("user $login not found")
                        }
                val projects = projectsOf(userId)
                val projectId =
                    if (i < hotUsers) {
                        check(hotProjectId in projects) { "user $login has no role in the hot project" }
                        hotProjectId
                    } else {
                        projects.firstOrNull { it != hotProjectId } ?: error("user $login has no project besides the hot project")
                    }
                // split(): a stream of its own; SplittableRandom(seed + i) itself is the stream of the user's OperationPicker.
                VirtualUser(i, userId, projectId, SplittableRandom(seed + i).split())
            }
        items =
            users.map { it.projectId }.distinct().associateWith { project ->
                jdbc
                    .sql(
                        """
                        SELECT w.id
                          FROM v_workitem_item_v1 w
                          JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
                          JOIN workflow_definition_version v ON v.id = wf.definition_version_id
                          JOIN workflow_definition d ON d.id = v.definition_id
                         WHERE w.project_id = ? AND wf.status_category <> 'done' AND d.key NOT LIKE 'perf\_mig\_%'
                         ORDER BY w.number
                        """.trimIndent(),
                    ).param(project)
                    .query { rs, _ -> rs.getObject(1, UUID::class.java) }
                    .list()
                    .toTypedArray<UUID>()
                    .also { check(it.isNotEmpty()) { "project $project has no open work items outside the migration groups" } }
            }
    }

    /** Offenes Arbeitspaket aus dem Projekt des Benutzers, kein Mitglied einer Migrationsgruppe. */
    fun randomItem(user: VirtualUser): UUID {
        val candidates = items.getValue(user.projectId)
        return candidates[user.random.nextInt(candidates.size)]
    }

    /** Projects in which the user holds a role through a group, ordered by project key. */
    private fun projectsOf(userId: UUID): List<UUID> =
        jdbc
            .sql(
                """
                SELECT DISTINCT p.id, p.key
                  FROM v_identity_group_member_v1 gm
                  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
                  JOIN v_project_project_v1 p ON p.id = rg.project_id
                 WHERE gm.user_id = ?
                 ORDER BY p.key
                """.trimIndent(),
            ).param(userId)
            .query { rs, _ -> rs.getObject("id", UUID::class.java) }
            .list()
}
