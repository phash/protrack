package org.protrack.workflow

import java.util.UUID

interface StatusProjector {
    /** Einzige Schreibstelle für status_id. expectedRevision = null nur beim Anlegen. Liefert die neue Revision. */
    fun project(
        workItemId: UUID,
        status: StatusDef,
        definitionVersionId: UUID,
        processInstanceId: String?,
        expectedRevision: Long?,
    ): Long
}
