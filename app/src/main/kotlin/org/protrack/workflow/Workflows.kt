package org.protrack.workflow

import org.protrack.common.Actor
import org.protrack.project.Role
import java.util.UUID

data class StatusDraft(
    val key: StatusKey,
    val name: String,
    val category: StatusCategory,
    val isEnd: Boolean,
)

/** Übergang ohne Timer; Fristen gibt es hier erst mit S4-1. */
data class TransitionDraft(
    val key: TransitionKey,
    val name: String,
    val from: StatusKey,
    val to: StatusKey,
    val condition: String? = null,
)

/**
 * Vollständiger neuer Stand einer Definition; die Reihenfolge der Listen bleibt erhalten. [key] ist beim Anlegen Pflicht und danach
 * unveränderlich: Beim Speichern ist er null oder der bisherige.
 */
data class WorkflowDraft(
    val key: String?,
    val name: String,
    val initial: StatusKey,
    val statuses: List<StatusDraft>,
    val transitions: List<TransitionDraft>,
)

/**
 * Workflow-Definition mit ihrer neuesten [version]; [projectId] null = global. [model] trägt die heutigen Namen und Kategorien der
 * Status und ist null, wenn das BPMN dieser Version fehlt oder unlesbar ist. [inUse]: gebunden oder von einem Ticket benutzt, auch
 * einem unsichtbaren; null = nicht ermittelt, weil es im Projektpfad andere Projekte verriete.
 */
data class Workflow(
    val id: UUID,
    val key: String,
    val name: String,
    val projectId: UUID?,
    val isFixed: Boolean,
    val version: Int,
    val model: WorkflowModel?,
    val inUse: Boolean?,
    val revision: Long,
)

enum class BindingSource { PROJECT, GLOBAL, DEFAULT }

/**
 * Definition, die für den Typ gilt, und woher. [otherTickets]: offene Tickets dieses Typs im Projekt, die auf einer anderen
 * Definition oder einer älteren Version laufen, auch unsichtbare; null = nicht ermittelt.
 */
data class EffectiveBinding(
    val typeId: UUID,
    val definitionId: UUID,
    val source: BindingSource,
    val otherTickets: Long?,
)

/** Status einer Definition; [current]: Er gehört zu ihrer neuesten Version. Ist diese unlesbar, gilt jeder als aktuell. */
data class WorkflowStatus(
    val id: UUID,
    val definitionId: UUID,
    val key: StatusKey,
    val name: String,
    val category: StatusCategory,
    val isEnd: Boolean,
    val current: Boolean,
)

/**
 * Workflow-Definitionen und ihre Bindung an Typen (Spec S1-3, 6.1, 6.2, 6.6). `projectId` ist der Geltungsbereich: null für globale
 * Definitionen und Bindungen, sonst das Projekt. Eine Definition außerhalb des genannten Bereichs ist `workflow.notFound` 404.
 *
 * Schreibende Methoden prüfen die Rechte des Handelnden: global das Admin-Kennzeichen, im Projekt „Workflow deployen“; das
 * Admin-Kennzeichen reicht dort nicht. Sonst `auth.forbidden` 403, ohne „ansehen“ `project.notFound` 404. Agenten sind
 * ausgeschlossen. Bei Lesemethoden ohne Handelnden prüft der Aufrufer.
 */
interface Workflows {
    /** Alle globalen Definitionen, sortiert nach Schlüssel. */
    fun global(): List<Workflow>

    /**
     * Alle globalen Definitionen und die des Projekts, sortiert nach Schlüssel. [Workflow.inUse] steht nur mit [withUsage] und nur an
     * denen des Projekts.
     */
    fun usableIn(
        projectId: UUID,
        withUsage: Boolean,
    ): List<Workflow>

    /**
     * Eine im Bereich nutzbare Definition, im Projekt also auch eine globale; sonst `workflow.notFound` 404. [Workflow.inUse] steht nur
     * mit [withUsage] und nur, wenn die Definition zu genau diesem Bereich gehört.
     */
    fun find(
        projectId: UUID?,
        id: UUID,
        withUsage: Boolean,
    ): Workflow

    /**
     * Legt eine Definition mit Version 1 an. `workflow.keyInvalid` 400 (Muster wie bei Typen), `workflow.nameInvalid` 400,
     * `workflow.modelInvalid` 400 mit allen Verstößen; `workflow.keyTaken` 409 bei gleichem Schlüssel im selben Bereich, einer
     * Projektdefinition mit einer globalen und einer globalen mit irgendeiner Projektdefinition.
     */
    fun create(
        actor: Actor,
        projectId: UUID?,
        draft: WorkflowDraft,
    ): Workflow

    /**
     * Speichert eine neue Version; laufende Tickets bleiben auf ihrer. Name und Kategorie eines Status gelten sofort für alle Tickets.
     * Ohne Unterschied zur neuesten Version entsteht keine; ohne jeden Unterschied bleibt auch die Revision. Fehler wie bei [create],
     * dazu `workflow.revisionConflict` 412 und `workflow.endStatusChanged` 409, wenn ein Status, auch ein früherer, die Eigenschaft
     * „End-Status“ wechselt.
     */
    fun save(
        actor: Actor,
        projectId: UUID?,
        id: UUID,
        expectedRevision: Long,
        draft: WorkflowDraft,
    ): Workflow

    /** `workflow.fixed` 409 bei der Vorgabe, `workflow.inUse` 409, solange sie gebunden ist oder ein Ticket sie nutzt. */
    fun delete(
        actor: Actor,
        projectId: UUID?,
        id: UUID,
    )

    /**
     * Was für jeden im Bereich nutzbaren Typ gilt, sortiert nach dessen Schlüssel: Projekt, sonst global, sonst die Vorgabe.
     * [EffectiveBinding.otherTickets] steht nur mit [withUsage] und nur im Projekt.
     */
    fun bindings(
        projectId: UUID?,
        withUsage: Boolean,
    ): List<EffectiveBinding>

    /**
     * Bindet den Typ im Bereich an die Definition und ersetzt eine bestehende Bindung; gilt für neue Tickets. `type.notFound` 404
     * (`WorkItemException`), `workflow.notFound` 404, `workflow.scopeInvalid` 409 bei einer globalen Bindung an eine Projektdefinition,
     * `workflow.modelInvalid` 400, wenn ihre neueste Version unlesbar ist (Messdaten).
     */
    fun bind(
        actor: Actor,
        projectId: UUID?,
        typeId: UUID,
        definitionId: UUID,
    )

    /** Löst die Bindung genau dieses Bereichs; `type.notFound` 404, ohne Bindung `workflow.notFound` 404. */
    fun unbind(
        actor: Actor,
        projectId: UUID?,
        typeId: UUID,
    )

    /**
     * Alle Status aller im Projekt nutzbaren Definitionen, auch frühere. Tickets laufen nur auf solchen Definitionen, und eine benutzte
     * lässt sich nicht löschen; damit sind auch die Status aller Tickets dabei. Sortiert nach Schlüssel der Definition, darin erst die
     * Status der neuesten Version in deren Reihenfolge, dann frühere nach Schlüssel. `project.notFound` 404 ohne „ansehen“.
     */
    fun statuses(
        actor: Actor,
        projectId: UUID,
    ): List<WorkflowStatus>

    /** Wie [statuses], aber für alle globalen Definitionen. */
    fun globalStatuses(): List<WorkflowStatus>

    /** Alle Rollen, die eine Bedingung in `hasRole` nennen darf, sortiert nach Name. */
    fun conditionRoles(): List<Role>

    /**
     * Neueste Version der Definition, die für den Typ im Projekt gilt; sperrt die Definition `FOR SHARE`. Nur in einer Transaktion, die
     * den Typ schon mindestens `FOR SHARE` hält: Nur dann bleibt die Bindung bis zu ihrem Ende stehen (Spec 7.3).
     */
    fun modelFor(
        projectId: UUID,
        typeId: UUID,
    ): WorkflowModel

    /**
     * Definition wie bei [modelFor], aber ohne Sperre und damit nur zum Anzeigen; ohne Angabe zur Nutzung. null, wenn sie zwischen
     * zwei Anweisungen gelöscht wurde.
     */
    fun currentFor(
        projectId: UUID,
        typeId: UUID,
    ): Workflow?
}
