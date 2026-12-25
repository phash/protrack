package org.protrack.workflow.internal

import org.protrack.workitem.WorkItemTypeDeleting
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/**
 * Entfernt die Bindungen eines Typs, bevor workitem ihn löscht (Spec S1-3, 7.2). Sperrt keine Definition: Der Typ ist schon
 * gesperrt, und Binden wie Lösen warten darauf (Spec 7.3).
 */
@Component
internal class WorkItemTypeDeletingListener(
    private val jdbc: JdbcClient,
) {
    @EventListener
    fun on(event: WorkItemTypeDeleting) {
        jdbc.sql("DELETE FROM workflow_binding WHERE type_id = :typeId").param("typeId", event.typeId).update()
    }
}
