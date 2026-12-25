package org.protrack.workitem

import tools.jackson.databind.JsonNode
import java.util.UUID

/** Auswahlwert eines Felds. [inUse]: Ein Ticket oder ein Standardwert nennt ihn; null wie bei [Field.inUse]. */
data class FieldOption(
    val id: UUID,
    val name: String,
    val position: Int,
    val archived: Boolean,
    val inUse: Boolean?,
)

/**
 * Freies Feld (Spec S1-2b 5); [projectId] null = globales Feld. [options] stehen nach Position, archivierte eingeschlossen. [inUse]
 * sagt, ob das Feld an einen Typ gebunden ist oder irgendein Ticket einen Wert dazu trägt, auch ein unsichtbares oder eines, an
 * dem das Feld nicht mehr gebunden ist. null = nicht ermittelt: Wer das Feld nicht verwaltet, darf den Wert nicht erfahren.
 */
data class Field(
    val id: UUID,
    val key: String,
    val name: String,
    val dataType: FieldType,
    val projectId: UUID?,
    val validation: FieldValidation,
    val options: List<FieldOption>,
    val inUse: Boolean?,
    val revision: Long,
)

/** Bindung eines Felds an einen Typ; [projectId] null = gilt in allen Projekten, sonst nur in diesem. */
data class FieldBinding(
    val typeId: UUID,
    val fieldId: UUID,
    val projectId: UUID?,
    val required: Boolean,
    val defaultValue: JsonNode?,
    val position: Int,
)

/** [validation] als JSON-Objekt mit den Grenzen zum Datentyp (`maxLength`; `min`, `max`; `earliest`, `latest`), null = keine. */
data class FieldDraft(
    val key: String,
    val name: String,
    val dataType: FieldType,
    val validation: JsonNode? = null,
)

/** Vollständiger neuer Stand; Schlüssel und Datentyp sind nach dem Anlegen unveränderlich. [validation] wie in [FieldDraft]. */
data class FieldChange(
    val name: String,
    val validation: JsonNode?,
)

/** Auswahlwert in der Liste für [Fields.setOptions]; [id] null = neu. */
data class OptionDraft(
    val id: UUID?,
    val name: String,
    val archived: Boolean = false,
)

/**
 * Freie Felder und ihre Bindung an Typen (Spec S1-2b 6.1). `projectId` ist der Geltungsbereich: null für globale Felder und
 * Bindungen, sonst das Projekt. Ein Feld außerhalb des genannten Bereichs ist `field.notFound` 404. Rechte prüft der Aufrufer.
 *
 * Namen haben nach Entfernen des Leerraums am Rand 1 bis 100 Zeichen, sonst `field.nameInvalid` 400 beim Feld und
 * `field.optionInvalid` 400 bei einem Auswahlwert. U+0000 und halbe Ersatzpaare sind `request.invalid` 400.
 */
interface Fields {
    /** Alle globalen Felder, sortiert nach Schlüssel. */
    fun global(): List<Field>

    /**
     * Alle globalen Felder und die Felder des Projekts, sortiert nach Schlüssel. Die Nutzung steht nur mit [withUsage] und nur an
     * den Feldern des Projekts: Bei globalen verriete sie Tickets anderer Projekte.
     */
    fun usableIn(
        projectId: UUID,
        withUsage: Boolean = true,
    ): List<Field>

    /** Ein Feld aus [global], im Projekt aus [usableIn], mit der Nutzung wie dort. */
    fun find(
        projectId: UUID?,
        id: UUID,
        withUsage: Boolean = true,
    ): Field

    /**
     * `field.keyInvalid` 400, `field.validationInvalid` 400; `field.keyTaken` 409 bei gleichem Schlüssel im selben Bereich, eines
     * Projektfelds mit einem globalen Feld und eines globalen Felds mit irgendeinem Projektfeld.
     */
    fun create(
        projectId: UUID?,
        draft: FieldDraft,
    ): Field

    /**
     * Setzt Name und Prüfung. `field.revisionConflict` 412, `field.validationInvalid` 400. Bestehende Werte bleiben auch bei einer
     * engeren Prüfung stehen. Ohne Unterschied bleibt die Revision.
     */
    fun update(
        projectId: UUID?,
        id: UUID,
        expectedRevision: Long,
        change: FieldChange,
    ): Field

    /** `field.inUse` 409, solange das Feld gebunden ist oder ein Ticket einen Wert dazu trägt. */
    fun delete(
        projectId: UUID?,
        id: UUID,
    )

    /**
     * Setzt die vollständige Liste der Auswahlwerte in dieser Reihenfolge; was fehlt, wird gelöscht. `field.revisionConflict` 412;
     * `field.optionInUse` 409, wenn ein Ticket oder ein Standardwert eine fehlende Auswahl nennt (stattdessen archivieren);
     * `field.limitReached` 409 über 200 Werten. `field.optionInvalid` 400: kein Auswahlfeld, unbekannte oder doppelte ID,
     * doppelter Name (Groß- und Kleinschreibung zählt, archivierte Werte zählen mit) oder ein neuer Name für einen bestehenden
     * Wert, der archiviert ist oder wird; auch Aufheben und Umbenennen gehen nur nacheinander.
     */
    fun setOptions(
        projectId: UUID?,
        id: UUID,
        expectedRevision: Long,
        options: List<OptionDraft>,
    ): Field

    /**
     * Bindungen des Typs, die im Bereich gelten: global nur die globalen, im Projekt auch die des Projekts. Sortiert nach
     * Position, dann nach Schlüssel des Felds. `type.notFound` 404 bei einem Typ, der dort nicht nutzbar ist.
     */
    fun bindings(
        projectId: UUID?,
        typeId: UUID,
    ): List<FieldBinding>

    /**
     * Bindet das Feld oder setzt die Werte einer bestehenden Bindung. Im globalen Bereich nur globale Felder an globale Typen. Im
     * Projekt alle dort nutzbaren Felder und Typen, außer wenn beide global sind: Das gälte überall und ist hier
     * `auth.forbidden` 403. `type.notFound` und `field.notFound` 404, `field.limitReached` 409 über 50 Feldern je Typ und
     * Projekt, `field.valueInvalid` 400 für [defaultValue], `request.invalid` 400 bei negativer Position.
     *
     * Der Standardwert muss bei jedem Aufruf zur Prüfung des Felds passen. Passt er später nicht mehr, füllt er beim Anlegen
     * nicht mehr ([WorkItems.create]). Ob ein Konto als Standardwert existiert oder Tickets sieht, wird hier nicht geprüft.
     */
    fun bind(
        projectId: UUID?,
        typeId: UUID,
        fieldId: UUID,
        required: Boolean,
        defaultValue: JsonNode?,
        position: Int,
    ): FieldBinding

    /**
     * Löst die Bindung; Werte in Tickets bleiben gespeichert, sind aber bis zum erneuten Binden nicht lesbar. Fehler wie bei
     * [bind]; ein Feld, das nicht gebunden ist, ist `field.notFound` 404.
     */
    fun unbind(
        projectId: UUID?,
        typeId: UUID,
        fieldId: UUID,
    )
}
