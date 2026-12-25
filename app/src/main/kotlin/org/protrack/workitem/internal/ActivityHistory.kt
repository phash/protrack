package org.protrack.workitem.internal

import org.protrack.common.Actor
import org.protrack.workitem.HistoryStatus
import org.protrack.workitem.WorkItemHistory
import org.springframework.stereotype.Component
import java.util.UUID

/** Öffnet [ActivityLog] für andere Module; die laufende Transaktion verlangt er. */
@Component
class ActivityHistory(
    private val activity: ActivityLog,
) : WorkItemHistory {
    override fun statusChanged(
        actor: Actor,
        workItemId: UUID,
        old: HistoryStatus,
        new: HistoryStatus,
    ) = activity.record(actor, workItemId, ActivityField.STATUS, old, new)
}
