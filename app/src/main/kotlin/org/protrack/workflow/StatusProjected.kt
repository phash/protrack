package org.protrack.workflow

import java.util.UUID

/**
 * Veröffentlicht vom StatusProjector nach jedem erfolgreichen Anlegen oder Ändern von `work_item_workflow`, synchron in
 * derselben Transaktion. Andere Module führen damit ihre Kopie von `status_key` nach (ADR 0008).
 */
data class StatusProjected(
    val workItemId: UUID,
    val statusKey: StatusKey,
)
