package org.protrack.workitem

import org.protrack.common.Actor
import tools.jackson.databind.JsonNode
import java.util.UUID

/**
 * [createMissingOptions] zählt nur beim Wechsel von Text zu Auswahl: Namen ohne Auswahlwert werden dann angelegt, aber nur, wenn
 * ein Ticket, das der Handelnde sieht, oder ein Standardwert sie nennt. Alle anderen gelten als nicht umwandelbar, denn die
 * Auswahl sieht jeder, der das Feld sieht.
 */
data class MigrationRequest(
    val target: FieldType,
    val createMissingOptions: Boolean = false,
)

/** Was mit Werten geschieht, die sich nicht umwandeln lassen. */
enum class OnImpossible {
    ABORT,
    CLEAR,
}

/**
 * Ergebnis eines Probelaufs oder Laufs (Spec S1-2b 7.5). [total], [convertible] und [impossible] zählen Werte in allen Tickets,
 * auch in unsichtbaren und in solchen, an denen das Feld nicht mehr gebunden ist.
 *
 * [examples] nennt höchstens 20 nicht umwandelbare Werte, nur aus Tickets, die der Handelnde sieht. [missingOptions] nennt
 * Namen ohne Auswahlwert, nur aus solchen Tickets und aus Standardwerten, sortiert und höchstens die ersten 200;
 * [otherMissingOptions] zählt die Namen, die nur in unsichtbaren Tickets stehen. [clearedDefaults] ist die Zahl der
 * Standardwerte, die sich nicht umwandeln lassen und geleert werden.
 */
data class MigrationReport(
    val total: Long,
    val convertible: Long,
    val impossible: Long,
    val examples: List<Example>,
    val missingOptions: List<String>,
    val otherMissingOptions: Int,
    val clearedDefaults: Int,
) {
    /** [value] steht in der Form des bisherigen Datentyps, bei einer Auswahl also als ID. */
    data class Example(
        val projectKey: String,
        val number: Long,
        val value: JsonNode,
    )
}

/**
 * Wechsel des Datentyps eines freien Felds (Spec S1-2b 7.4, 7.5). `projectId` null = globales Feld, sonst ein Feld dieses
 * Projekts; ein Feld außerhalb des genannten Bereichs ist `field.notFound` 404.
 *
 * Rechte: für ein globales Feld das Admin-Kennzeichen, für ein Projektfeld „Migration starten“ im Projekt (das Kennzeichen
 * genügt dort nicht), sonst `auth.forbidden` 403; ein Agent darf es nie. Wer das Projekt nicht sieht, erhält `project.notFound` 404.
 *
 * `fieldMigration.notAllowed` 400 bei einem Wechsel, den die Tabelle in 7.4 nicht nennt, `fieldMigration.tooLarge` 409 bei mehr
 * als 100 000 Tickets mit Wert, `fieldMigration.tooManyOptions` 409, wenn das Feld mit den anzulegenden mehr als 200
 * Auswahlwerte hätte.
 */
interface FieldMigrations {
    /** Ändert und sperrt nichts. */
    fun dryRun(
        actor: Actor,
        projectId: UUID?,
        fieldId: UUID,
        request: MigrationRequest,
    ): MigrationReport

    /**
     * Wechselt den Datentyp ganz oder gar nicht. `field.revisionConflict` 412; `fieldMigration.reportOutdated` 409, wenn jetzt
     * nicht genau [expectedImpossible] Werte unwandelbar und [expectedClearedDefaults] Standardwerte zu leeren sind;
     * `fieldMigration.impossibleValues` 409, wenn es unwandelbare Werte gibt und [onImpossible] sie nicht leert. Standardwerte leert
     * auch [OnImpossible.ABORT]. Dauert der Lauf länger als `protrack.field-migration-seconds`, Warten auf Sperren eingeschlossen, endet er
     * mit `fieldMigration.tooSlow` 422 und ändert nichts.
     *
     * Jedes Ticket, dessen Wert sich ändert, bekommt einen Eintrag der Historie und eine um 1 höhere Revision; ein Wert, der in
     * beiden Datentypen gleich aussieht (Text und Datum), ändert sein Ticket nicht. Die Prüfung des Felds entfällt, seine
     * Revision steigt immer um 1. Auswahlwerte bleiben beim Wechsel zwischen Auswahl und Mehrfachauswahl samt Archivierung
     * erhalten und werden beim Wechsel zu Text gelöscht. Ein Benutzer wird zu seinem Anzeigenamen, auch wenn der Handelnde ihn
     * sonst nicht sähe: Den Namen liest nur, wer das Ticket und damit schon die ID des Kontos sieht.
     */
    fun run(
        actor: Actor,
        projectId: UUID?,
        fieldId: UUID,
        expectedRevision: Long,
        request: MigrationRequest,
        onImpossible: OnImpossible,
        expectedImpossible: Long,
        expectedClearedDefaults: Int,
    ): MigrationReport
}
