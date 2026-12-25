package org.protrack.workitem

import java.util.UUID

/**
 * Ereignis: das Ticket [workItemId] ist angelegt. [WorkItems.create] veröffentlicht es synchron in seiner Transaktion, unter allen
 * Sperren des Anlegens; der Typ ist also schon `FOR SHARE` gesperrt. Zuhörer legen darin ihre Teilzeilen an. Scheitert einer, rollt
 * das Anlegen zurück.
 *
 * Reihenfolge: `workflow` startet den Ablauf mit `@Order(1000)`. Wer eine Teilzeile anlegt, die `StatusProjected` pflegt, hört mit
 * einem kleineren Wert, sonst bleibt seine Kopie des Status leer (Spec S1-3, 7.2).
 */
data class WorkItemCreated(
    val workItemId: UUID,
    val projectId: UUID,
    val typeId: UUID,
)
