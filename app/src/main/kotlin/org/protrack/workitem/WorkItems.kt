package org.protrack.workitem

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import tools.jackson.databind.JsonNode
import java.time.Instant
import java.util.UUID

/**
 * Ticket (Spec S1-2a 7.1). [description] ist der Markdown-Quelltext, [descriptionHtml] das daraus bereinigte HTML. [path]
 * besteht aus den Nummern der Vorfahren und der eigenen, [securityLevelId] ist die Projektstufe. [fields] sind die Werte
 * freier Felder nach Feld-ID, nur am Typ im Projekt gebundene und nur nicht leere (Spec S1-2b 6.2).
 */
data class WorkItem(
    val id: UUID,
    val projectId: UUID,
    val number: Long,
    val typeId: UUID,
    val title: String,
    val description: String?,
    val descriptionHtml: String?,
    val parentId: UUID?,
    val parentNumber: Long?,
    val path: String,
    val ownerId: UUID?,
    val reporterId: UUID?,
    val priority: Int?,
    val securityLevelId: UUID,
    val revision: Long,
    val fields: Map<UUID, JsonNode> = emptyMap(),
)

/**
 * Ticket in einer Liste. Eigener Typ ohne Beschreibung, denn mit leerer sähe „weggelassen“ aus wie „hat keine“ (Spec S1-7 4.6); sonst wie
 * [WorkItem].
 */
data class WorkItemSummary(
    val id: UUID,
    val projectId: UUID,
    val number: Long,
    val typeId: UUID,
    val title: String,
    val parentId: UUID?,
    val parentNumber: Long?,
    val path: String,
    val ownerId: UUID?,
    val reporterId: UUID?,
    val priority: Int?,
    val securityLevelId: UUID,
    val revision: Long,
    val fields: Map<UUID, JsonNode> = emptyMap(),
)

/**
 * [fields] bildet die ID eines freien Felds auf seinen Wert ab. Ein fehlendes Feld bekommt den Standardwert der Bindung, ein leerer
 * Wert (JSON-`null`, leerer Text, leere Liste) lässt das Feld leer.
 */
data class NewWorkItem(
    val typeId: UUID,
    val title: String,
    val description: String? = null,
    val parentNumber: Long? = null,
    val ownerId: UUID? = null,
    val priority: Int? = null,
    val fields: Map<UUID, JsonNode> = emptyMap(),
)

/** Änderung eines Felds: [Keep] lässt es, wie es ist, [Set] setzt es; `Set(null)` leert es. */
sealed interface Change<out T> {
    data object Keep : Change<Nothing>

    data class Set<T>(
        val value: T,
    ) : Change<T>
}

/** [fields] nennt nur die freien Felder, die sich ändern sollen; `null` leert, ein fehlendes Feld bleibt. */
data class WorkItemChange(
    val title: Change<String> = Change.Keep,
    val description: Change<String?> = Change.Keep,
    val ownerId: Change<UUID?> = Change.Keep,
    val priority: Change<Int?> = Change.Keep,
    val fields: Map<UUID, JsonNode?> = emptyMap(),
)

/**
 * Eintrag der Historie (Spec S1-2a 7.7): ein geändertes Feld oder eine Änderung an einem Kommentar. [oldValue] und [newValue]
 * sind Text, Zahl (Kommazahlen als `BigDecimal`), Wahrheitswert, Liste oder eine ID als Text, beim Feld `status` ein
 * Objekt mit `id` und `name` ([HistoryStatus]). Ein freies Feld heißt in [field]
 * `custom:<Feld-ID>`. [causeKind] ist `direct`, `container_level`, `move` oder `field_migration` (Wechsel des Datentyps eines
 * freien Felds, [FieldMigrations]); bei `container_level` und `move` nennt [causeWorkItemId] das Ticket, an dem die Änderung
 * ansetzte.
 *
 * Tickets, die der Lesende nicht sieht, fehlen ohne Hinweis, weil schon der Hinweis sie verriete. Beim Feld `parent` ist null
 * deshalb mehrdeutig: Das Ticket stand oben oder unter einem Elternteil, das der Lesende nicht sieht. Ebenso kann
 * [causeWorkItemId] bei `container_level` und `move` null sein.
 *
 * Ein Text über 1 000 Zeichen steht hier nur mit seinen ersten 1 000; dann ist [truncated] true. Gespeichert bleibt er ganz.
 */
data class ActivityEntry(
    val id: UUID,
    val createdAt: Instant,
    val actorKind: ActorKind,
    val principalId: UUID?,
    val tokenId: UUID?,
    val field: String,
    val oldValue: Any?,
    val newValue: Any?,
    val causeKind: String,
    val causeWorkItemId: UUID?,
    val commentId: UUID?,
    val truncated: Boolean,
)

/**
 * Tickets eines Projekts (Spec S1-2a 7.4, 7.5). Rechte gelten für den Auftraggeber des Handelnden, je Aktion bis zu seiner
 * Freigabestufe; das Admin-Kennzeichen zählt nicht. Ohne „ansehen“ im Projekt antwortet jeder Aufruf mit `project.notFound`
 * 404, ein unsichtbares Ticket wie ein fehlendes mit `workItem.notFound` 404. Ist das Ticket sichtbar, fehlt aber das Recht
 * für den Vorgang: `auth.forbidden` 403.
 *
 * Texte: `workItem.titleInvalid` 400 (nach Entfernen des Leerraums am Rand 1 bis 255 Zeichen), `workItem.descriptionTooLong`
 * 400 (über 100 000 Zeichen), `request.invalid` 400 (U+0000 oder ein halbes Ersatzpaar). `workItem.priorityInvalid` 400
 * (nicht 1 bis 5).
 *
 * Freie Felder (Spec S1-2b 6.2), beim Anlegen und Ändern: `field.unknown` 400 (unbekannt oder am Typ im Projekt nicht gebunden),
 * `field.valueInvalid` 400 (passt nicht zu Datentyp, Prüfung oder Auswahl, oder das Konto darf das Ticket nicht sehen; ein
 * unbekanntes Konto antwortet ebenso), `field.required` 400 (Pflichtfeld ohne Wert).
 */
interface WorkItems {
    /**
     * Legt ein Ticket mit der Stufe seines Elternteils an, ohne Elternteil mit der Vorgabestufe des Projekts. Braucht
     * „anlegen“ bis zu dieser Stufe. `type.notFound` 404 (nicht im Projekt nutzbar), `workItem.typeNotRoot` 409,
     * `workItem.typeNotAllowedHere` 409 (der Typ erlaubt den Typ des Elternteils nicht), `workItem.levelNotVisible` 409 (die
     * Vorgabestufe sieht der Anlegende nicht), `workItem.ownerCannotSee` 409, `workItem.tooDeep` 409 (tiefer als 50 Ebenen,
     * das oberste Ticket ist Ebene 1). Fehler an freien Feldern kommen zuletzt. Ein Standardwert, der nicht mehr gültig ist
     * (engere Prüfung, archivierte Auswahl, Konto ohne Sicht auf das Ticket), füllt nicht. Andere Module legen ihre Teile auf
     * [WorkItemCreated] hin in derselben Transaktion an.
     */
    fun create(
        actor: Actor,
        projectId: UUID,
        new: NewWorkItem,
    ): WorkItem

    fun find(
        actor: Actor,
        projectId: UUID,
        number: Long,
    ): WorkItem

    /**
     * Sichtbare Tickets ohne Elternteil mit einer Nummer über [afterNumber], aufsteigend; [limit] 1 bis 100, sonst
     * `request.invalid` 400.
     */
    fun roots(
        actor: Actor,
        projectId: UUID,
        afterNumber: Long?,
        limit: Int,
    ): List<WorkItemSummary>

    /** Sichtbare direkte Kinder mit einer Nummer über [afterNumber], aufsteigend; [limit] wie bei [roots]. */
    fun children(
        actor: Actor,
        projectId: UUID,
        number: Long,
        afterNumber: Long?,
        limit: Int,
    ): List<WorkItemSummary>

    /**
     * Ändert Felder; braucht „bearbeiten“. Passt [expectedRevision] nicht: `workItem.revisionConflict` 412. Werte, die gleich
     * bleiben, ändern nichts; ändert sich gar nichts, bleibt auch die Revision. `workItem.ownerCannotSee` 409, wenn der neue
     * Verantwortliche das Ticket nicht sehen darf. Pflicht und Prüfung freier Felder gelten nur für die Felder in
     * [WorkItemChange.fields]; das bisherige Konto und eine schon gewählte archivierte Auswahl bleiben gültig.
     */
    fun update(
        actor: Actor,
        projectId: UUID,
        number: Long,
        expectedRevision: Long,
        change: WorkItemChange,
    ): WorkItem

    /**
     * Hängt das Ticket mit seinem Teilbaum unter [newParentNumber], bei null nach oben. Der Teilbaum bekommt die Stufe des neuen
     * Elternteils, oben behält er seine. Braucht „bearbeiten“ am Ticket und am neuen Elternteil, bei anderer Stufe zusätzlich
     * „verwalten“. Ein neues Elternteil, das der Auftraggeber nicht sieht, antwortet wie ein fehlendes (`workItem.notFound`
     * 404). `workItem.revisionConflict` 412, `workItem.moveIntoSubtree` 409, `workItem.typeNotRoot` und
     * `workItem.typeNotAllowedHere` 409, `workItem.tooDeep` 409 (der tiefste Nachfahre läge unter Ebene 50). Verantwortliche, die
     * die neue Stufe nicht sehen, werden geleert. Die Revision jedes Tickets im Teilbaum steigt um 1; unter das bisherige
     * Elternteil gehängt ändert sich nichts.
     */
    fun move(
        actor: Actor,
        projectId: UUID,
        number: Long,
        expectedRevision: Long,
        newParentNumber: Long?,
    ): WorkItem

    /**
     * Setzt die Stufe eines obersten Containers und aller Nachfahren auf die Projektstufe zu [schemeLevelId]
     * (`SchemeLevel.id`). Braucht „verwalten“ im Projekt. `workItem.revisionConflict` 412, `workItem.levelNotRootContainer` 409
     * (hat ein Elternteil oder der Typ ist kein Container), `workItem.levelUnknown` 400 (nicht im Sichtbarkeitsschema des
     * Projekts), `workItem.levelNotVisible` 409. Verantwortliche und Revisionen wie bei [move]; die bisherige Stufe ändert
     * nichts.
     */
    fun setSecurityLevel(
        actor: Actor,
        projectId: UUID,
        number: Long,
        expectedRevision: Long,
        schemeLevelId: UUID,
    ): WorkItem

    /**
     * Historie des Tickets, neueste Einträge zuerst; braucht „ansehen“. [before] ist die ID des letzten Eintrags der vorigen
     * Seite; mit einer ID, die kein Eintrag dieses Tickets ist, bleibt die Liste leer. [limit] 1 bis 100, sonst
     * `request.invalid` 400. Einträge zu einem gelöschten Kommentar kommen ohne Texte. Eine ID eines Tickets, das der
     * Auftraggeber nicht sieht (früheres Elternteil, Auslöser), fehlt.
     */
    fun activity(
        actor: Actor,
        projectId: UUID,
        number: Long,
        before: UUID?,
        limit: Int,
    ): List<ActivityEntry>
}
