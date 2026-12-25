package org.protrack.workitem.internal

import org.protrack.common.Actor
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.workitem.WorkItem
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Schreibt Stufe, Pfad und Elternteil für einen ganzen Teilbaum (Spec S1-2a 7.4). Läuft in der Transaktion des Aufrufers,
 * der den Baum des Projekts gesperrt, dann [lock] aufgerufen und danach Rechte, Typregeln und Revision geprüft hat.
 *
 * Jede Zeile wird genau einmal geändert, ihre Revision steigt um 1. Je Tiefe läuft eine Anweisung: bei restriktiverer Stufe
 * von oben nach unten, sonst von unten nach oben. So ist zu keinem Zeitpunkt ein Kind restriktiver als sein Elternteil
 * (Trigger `work_item_security_inheritance`).
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class SubtreeWriter(
    private val jdbc: JdbcClient,
    private val access: ProjectAccess,
    private val activity: ActivityLog,
) {
    private data class Node(
        val id: UUID,
        val depth: Int,
        val levelId: UUID,
        val ownerId: UUID?,
    )

    /** Sperrt [root] und alle Nachfahren, nach Pfad geordnet; wartet damit auf laufende Änderungen einzelner Tickets. */
    fun lock(root: WorkItem) {
        jdbc
            .sql(
                "SELECT id FROM work_item WHERE project_id = :projectId AND path <@ CAST(:path AS ltree) ORDER BY path FOR UPDATE",
            ).param("projectId", root.projectId)
            .param("path", root.path)
            .query(UUID::class.java)
            .list()
    }

    /** Zahl der Ebenen von [root] bis zum tiefsten Nachfahren, [root] eingeschlossen. */
    fun height(root: WorkItem): Int =
        jdbc
            .sql(
                """
                SELECT max(nlevel(path)) - nlevel(CAST(:path AS ltree)) + 1
                  FROM work_item WHERE project_id = :projectId AND path <@ CAST(:path AS ltree)
                """.trimIndent(),
            ).param("projectId", root.projectId)
            .param("path", root.path)
            .query(Int::class.java)
            .single()

    /** Setzt die Stufe des obersten Containers [root] und aller Nachfahren. */
    fun setLevel(
        actor: Actor,
        root: WorkItem,
        levelId: UUID,
    ) = write(actor, root, nodes(root), null, levelId, ActivityCause.CONTAINER_LEVEL)

    /** Hängt [root] unter [parent] (null: nach oben) und gibt dem Teilbaum die Stufe [levelId]. */
    fun move(
        actor: Actor,
        root: WorkItem,
        parent: WorkItem?,
        levelId: UUID,
    ) {
        val nodes = nodes(root)
        activity.record(actor, root.id, ActivityField.PARENT, root.parentId, parent?.id)
        val descendants = nodes.map { it.id } - root.id
        activity.recordSubtree(actor, descendants, root.id, ActivityCause.MOVE, ActivityField.PATH)
        write(actor, root, nodes, parent, levelId, ActivityCause.MOVE)
    }

    private fun write(
        actor: Actor,
        root: WorkItem,
        nodes: List<Node>,
        parent: WorkItem?,
        levelId: UUID,
        cause: ActivityCause,
    ) {
        nodes.filter { it.levelId != levelId }.groupBy { it.levelId }.forEach { (old, changed) ->
            activity.recordSubtree(actor, changed.map { it.id }, root.id, cause, ActivityField.SECURITY_LEVEL, old, levelId)
        }
        val blindOwners = if (levelId == root.securityLevelId) emptySet() else ownersWithoutSight(root.projectId, nodes, levelId)
        blindOwners.forEach { owner ->
            val owned = nodes.filter { it.ownerId == owner }.map { it.id }
            activity.recordSubtree(actor, owned, root.id, cause, ActivityField.OWNER, owner, null)
        }
        val byDepth = nodes.groupBy { it.depth }.toSortedMap().values
        val ordered = if (isStricter(levelId, root.securityLevelId)) byDepth else byDepth.reversed()
        ordered.forEach { update(root, it, parent, levelId, blindOwners) }
    }

    /** Eigene Anweisung nach [lock]: Nur sie sieht Verantwortliche, die während des Wartens gesetzt wurden. */
    private fun nodes(root: WorkItem): List<Node> =
        jdbc
            .sql(
                """
                SELECT id, nlevel(path) AS depth, security_level_id, owner_id
                  FROM work_item WHERE project_id = :projectId AND path <@ CAST(:path AS ltree) ORDER BY path
                """.trimIndent(),
            ).param("projectId", root.projectId)
            .param("path", root.path)
            .query { rs, _ ->
                Node(
                    rs.getObject("id", UUID::class.java),
                    rs.getInt("depth"),
                    rs.getObject("security_level_id", UUID::class.java),
                    rs.getObject("owner_id", UUID::class.java),
                )
            }.list()

    private fun ownersWithoutSight(
        projectId: UUID,
        nodes: List<Node>,
        levelId: UUID,
    ): Set<UUID> =
        nodes
            .mapNotNull { it.ownerId }
            .toSet()
            .filterTo(mutableSetOf()) { levelId !in access.clearedLevels(it, projectId, PermissionAction.VIEW) }

    private fun isStricter(
        levelId: UUID,
        thanLevelId: UUID,
    ): Boolean =
        jdbc
            .sql(
                """
                SELECT n.rank > o.rank FROM v_project_security_level_v1 n, v_project_security_level_v1 o
                 WHERE n.id = :levelId AND o.id = :thanLevelId
                """.trimIndent(),
            ).param("levelId", levelId)
            .param("thanLevelId", thanLevelId)
            .query(Boolean::class.java)
            .single()

    /** Ändert [nodes], alle gleich tief. Vom alten Pfad bleibt der Teil ab [root], davor steht der Pfad von [parent]. */
    private fun update(
        root: WorkItem,
        nodes: List<Node>,
        parent: WorkItem?,
        levelId: UUID,
        blindOwners: Set<UUID>,
    ) {
        jdbc
            .sql(
                """
                UPDATE work_item
                   SET security_level_id = :levelId,
                       parent_id = CASE WHEN id = :rootId THEN CAST(:parentId AS uuid) ELSE parent_id END,
                       path = CAST(:parentPath AS ltree) || subpath(path, nlevel(CAST(:rootPath AS ltree)) - 1),
                       owner_id = CASE WHEN owner_id = ANY (CAST(string_to_array(:blindOwners, ',') AS uuid[])) THEN NULL
                                       ELSE owner_id END,
                       revision = revision + 1
                 WHERE id = ANY (CAST(string_to_array(:ids, ',') AS uuid[]))
                """.trimIndent(),
            ).param("levelId", levelId)
            .param("rootId", root.id)
            .param("parentId", parent?.id)
            .param("parentPath", parent?.path.orEmpty())
            .param("rootPath", root.path)
            .param("blindOwners", blindOwners.joinToString(","))
            .param("ids", nodes.joinToString(",") { "${it.id}" })
            .update()
    }
}
