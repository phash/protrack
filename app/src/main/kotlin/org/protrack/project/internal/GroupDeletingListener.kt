package org.protrack.project.internal

import org.protrack.identity.GroupDeleting
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/**
 * Entfernt die Projektmitgliedschaften einer Gruppe, bevor identity sie löscht (Spec S1-1b 7.3). Synchron in der Transaktion
 * von `Groups.delete`: `project_member.group_id` verweist mit ON DELETE RESTRICT auf die Gruppe (Modulregel), und die
 * Sichtbarkeit endet mit demselben Commit; scheitert das Löschen, bleiben auch die Mitgliedschaften.
 */
@Component
internal class GroupDeletingListener(
    private val jdbc: JdbcClient,
) {
    @EventListener
    fun on(event: GroupDeleting) {
        jdbc.sql("DELETE FROM project_member WHERE group_id = :groupId").param("groupId", event.groupId).update()
    }
}
