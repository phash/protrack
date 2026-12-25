package org.protrack.workflow

import java.util.UUID

interface StatusProjector {
    /**
     * Einzige Schreibstelle für status_id und last_open_status_id. expectedRevision = null nur beim Anlegen. Liefert die neue Revision.
     *
     * last_open_status_id ist nur in einem End-Status gesetzt: Von offen nach Ende wird es der bisherige Status, von Ende nach Ende
     * bleibt es, jeder Wechsel in einen offenen Status leert es (Spec S1-3, 7.1).
     */
    fun project(
        workItemId: UUID,
        status: StatusDef,
        definitionVersionId: UUID,
        processInstanceId: String?,
        expectedRevision: Long?,
    ): Long
}
