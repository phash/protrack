package org.protrack.workitem

import org.protrack.common.Actor
import java.util.UUID

/** Status, wie ihn die Historie festhält; mit [name] bleibt der Eintrag lesbar, wenn die Definition gelöscht ist. */
data class HistoryStatus(
    val id: UUID,
    val name: String,
)

/** Einträge anderer Module in die Historie eines Tickets; nur in der laufenden Transaktion der Änderung. */
interface WorkItemHistory {
    /** Eintrag `status`; alt und neu stehen als `{"id": …, "name": …}` darin. */
    fun statusChanged(
        actor: Actor,
        workItemId: UUID,
        old: HistoryStatus,
        new: HistoryStatus,
    )
}
