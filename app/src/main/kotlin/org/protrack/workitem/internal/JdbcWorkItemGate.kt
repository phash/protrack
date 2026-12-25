package org.protrack.workitem.internal

import org.protrack.common.Actor
import org.protrack.project.PermissionAction
import org.protrack.workitem.GateLock
import org.protrack.workitem.WorkItem
import org.protrack.workitem.WorkItemGate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** Sperrreihenfolge und zweite Prüfung wie in [JdbcWorkItems]. Der Typ eines Tickets ändert sich nie; er gilt also schon vor der Sperre. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class JdbcWorkItemGate(
    private val jdbc: JdbcClient,
    private val tickets: TicketAccess,
) : WorkItemGate {
    override fun require(
        actor: Actor,
        projectId: UUID,
        number: Long,
        action: PermissionAction,
        lock: GateLock,
    ): WorkItem {
        val item = tickets.permittedItem(actor, projectId, number, action)
        if (lock == GateLock.NONE) return item
        if (lock == GateLock.TYPE_AND_TICKET) share("SELECT id FROM work_item_type WHERE id = :id FOR SHARE", item.typeId)
        share("SELECT id FROM work_item WHERE id = :id FOR SHARE", item.id)
        return tickets.permittedItem(actor, projectId, number, action)
    }

    private fun share(
        sql: String,
        id: UUID,
    ) {
        jdbc
            .sql(sql)
            .param("id", id)
            .query(UUID::class.java)
            .single()
    }
}
