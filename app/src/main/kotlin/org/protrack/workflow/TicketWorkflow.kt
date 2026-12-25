package org.protrack.workflow

import org.protrack.common.Actor
import java.util.UUID

/** Übergang aus dem Status des Tickets; [available]: Der Handelnde darf ihn jetzt ausführen, Recht und Bedingung sind erfüllt. */
data class AvailableTransition(
    val key: TransitionKey,
    val name: String,
    val to: StatusDef,
    val available: Boolean,
)

/**
 * Ablauf eines Tickets. Aufbau und Namen der Übergänge stammen aus seiner [version], Name und Kategorie der Status sind die heutigen.
 * [revision] zählt nur den Ablauf, nicht das Ticket. [canReopen]: Das Ticket ist abgeschlossen und der Handelnde darf „Status ändern“.
 * [reopenTargets]: Was er dann als Ziel nennen darf, in der Reihenfolge der gebundenen Version ([TicketWorkflow.reopen]); sonst leer.
 */
data class TicketState(
    val status: StatusDef,
    val definitionId: UUID,
    val version: Int,
    val revision: Long,
    val transitions: List<AvailableTransition>,
    val canReopen: Boolean,
    val reopenTargets: List<StatusDef>,
)

/**
 * Status und Übergänge am Ticket (Spec S1-3, 6.3 bis 6.6). Fehler am Ticket sind `WorkItemException`: ohne „ansehen“ im Projekt
 * `project.notFound` 404, ein unsichtbares Ticket wie ein fehlendes `workItem.notFound` 404. Schreiben braucht „Status ändern“, sonst
 * `auth.forbidden` 403; das gilt auch, wenn Sicht oder Recht während des Wartens auf eine Sperre entfallen.
 *
 * Schreibende Methoden prüfen die Revision vor allem Weiteren (`workflow.stateConflict` 412) und schreiben genau einen Eintrag `status`
 * in die Historie. Ihre übrigen Fehler sind 409.
 */
interface TicketWorkflow {
    fun state(
        actor: Actor,
        projectId: UUID,
        number: Long,
    ): TicketState

    /**
     * Führt [transition] aus. `workflow.transitionUnknown` (nicht in der Version des Tickets oder nur durch eine Frist),
     * `workflow.transitionNotFromStatus`, `workflow.conditionNotMet`.
     */
    fun fire(
        actor: Actor,
        projectId: UUID,
        number: Long,
        expectedRevision: Long,
        transition: TransitionKey,
    ): TicketState

    /**
     * Öffnet ein abgeschlossenes Ticket in der neuesten Version der heute gebundenen Definition: in [target], sonst im letzten Status
     * vor dem Abschluss, zugeordnet über den Schlüssel. Fehlt dieser oder ist er dort ein End-Status, ist [target] nötig:
     * `workflow.targetStatusRequired`.
     *
     * [target] ist der letzte Status oder einer, der vom Startstatus aus über Übergänge erreichbar ist, deren Bedingungen alle gerade
     * für den Handelnden und das Ticket gelten; sonst umginge Schließen und Wiedereröffnen eine Bedingung. Fristen zählen nicht als
     * Weg. Jeder andere und jeder End-Status ist `workflow.targetStatusInvalid`. Ein offenes Ticket ist `workflow.notClosed`.
     */
    fun reopen(
        actor: Actor,
        projectId: UUID,
        number: Long,
        expectedRevision: Long,
        target: StatusKey?,
    ): TicketState
}
