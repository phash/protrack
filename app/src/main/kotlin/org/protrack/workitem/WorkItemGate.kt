package org.protrack.workitem

import org.protrack.common.Actor
import org.protrack.project.PermissionAction
import java.util.UUID

/** Was [WorkItemGate.require] bis zum Ende der Transaktion `FOR SHARE` sperrt; immer Typ vor Ticket. */
enum class GateLock {
    NONE,

    /** Umhängen, Stufenwechsel und Änderungen am Ticket, auch an freien Feldern, warten. */
    TICKET,

    /** Dazu ändern sich die Bindungen des Typs nicht (Gegenstück: [WorkItemTypes.lockForBinding]). */
    TYPE_AND_TICKET,
}

/** Zugang anderer Module zu einem Ticket, mit den Rechten eines Handelnden (Spec S1-3, 7.2). */
interface WorkItemGate {
    /**
     * Das Ticket, wenn der Auftraggeber es sieht und an ihm [action] darf. Ohne „ansehen“ im Projekt `project.notFound` 404, ein
     * unsichtbares Ticket wie ein fehlendes `workItem.notFound` 404, ohne [action] `auth.forbidden` 403 ([WorkItemException]).
     *
     * Mit Sperre wird vor dem Warten und danach noch einmal geprüft, und das Ergebnis ist der Stand danach. Nur in einer laufenden
     * Transaktion. Ob ein Agent [action] überhaupt darf ([PermissionAction.agentBlocked]), prüft der Aufrufer.
     */
    fun require(
        actor: Actor,
        projectId: UUID,
        number: Long,
        action: PermissionAction,
        lock: GateLock,
    ): WorkItem
}
