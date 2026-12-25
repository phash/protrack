package org.protrack.workitem

import java.util.UUID

/** Fähigkeiten eines Typs (Konzept 4.2); [key] ist der Wert in `work_item_type.capabilities`. */
enum class Capability(
    val key: String,
) {
    SCHEDULABLE("schedulable"),
    MILESTONE("milestone"),
    CONTAINER("container"),
    ESTIMABLE("estimable"),
    SPRINTABLE("sprintable"),
    SUBITEM("subitem"),
    ;

    companion object {
        private val byKey = entries.associateBy { it.key }

        /** Fähigkeit zum Schlüssel oder null, wenn es keine gibt (Groß- und Kleinschreibung zählt). */
        fun fromKey(key: String): Capability? = byKey[key]
    }
}

/**
 * Typ eines Arbeitspakets (Spec S1-2a 7.1); [projectId] null = globaler Typ. [parentTypeIds] sind die erlaubten Eltern-Typen,
 * [inUse] sagt, ob irgendein Arbeitspaket den Typ nutzt, auch ein unsichtbares oder eines in einem anderen Projekt; wer den Typ
 * nicht verwaltet, darf den Wert nicht erfahren.
 */
data class WorkItemType(
    val id: UUID,
    val key: String,
    val name: String,
    val icon: String,
    val projectId: UUID?,
    val isFixed: Boolean,
    val mayBeRoot: Boolean,
    val capabilities: Set<Capability>,
    val parentTypeIds: Set<UUID>,
    val inUse: Boolean,
)

data class TypeDraft(
    val key: String,
    val name: String,
    val icon: String,
    val capabilities: Set<Capability>,
    val parentTypeIds: Set<UUID>,
    val mayBeRoot: Boolean,
)

/** Vollständiger neuer Stand; der Schlüssel ist nach dem Anlegen unveränderlich. */
data class TypeChange(
    val name: String,
    val icon: String,
    val capabilities: Set<Capability>,
    val parentTypeIds: Set<UUID>,
    val mayBeRoot: Boolean,
)

/**
 * Feste und freie Typen (Spec S1-2a 7.3). `projectId` ist der Geltungsbereich: null für globale Typen, sonst das Projekt. Ein
 * Typ außerhalb des genannten Bereichs ist `type.notFound` 404. Rechte prüft der Aufrufer.
 *
 * Anlegen und Ändern melden außerdem `type.nameInvalid` 400 (nach Entfernen des Leerraums am Rand 1 bis 100 Zeichen),
 * `request.invalid` 400 (U+0000 oder ein halbes Ersatzpaar im Namen), `type.iconUnknown` 400 (nicht in [ICONS]),
 * `type.capabilitiesConflict` 400 (`subitem` darf nicht oben stehen, `milestone` und `container` schließen sich aus) und
 * `type.parentInvalid` 400 (ein Projekttyp nennt globale Typen und Typen desselben Projekts als Eltern, ein globaler nur
 * globale).
 */
interface WorkItemTypes {
    /** Alle globalen Typen, sortiert nach Schlüssel. */
    fun global(): List<WorkItemType>

    /** Alle globalen Typen und die Typen des Projekts, sortiert nach Schlüssel. */
    fun usableIn(projectId: UUID): List<WorkItemType>

    /**
     * Legt einen freien Typ an. `type.keyInvalid` 400; `type.keyTaken` 409 bei gleichem Schlüssel im selben Bereich, eines
     * Projekttyps mit einem globalen Typ und eines globalen Typs mit irgendeinem Projekttyp.
     */
    fun create(
        projectId: UUID?,
        draft: TypeDraft,
    ): WorkItemType

    /**
     * Setzt alle änderbaren Werte. Bei einem festen Typ dürfen nur Name und Icon abweichen (`type.fixed` 409), bei einem
     * genutzten Typ nicht die Fähigkeiten (`type.inUse` 409). Bestehende Arbeitspakete bleiben unverändert.
     */
    fun update(
        projectId: UUID?,
        id: UUID,
        change: TypeChange,
    ): WorkItemType

    /**
     * `type.fixed`, `type.inUse` (ein Arbeitspaket nutzt ihn), `type.usedAsParent` (ein anderer Typ nennt ihn), je 409. Bindungen
     * freier Felder verschwinden mit ihm; andere Module lösen ihre Verweise auf [WorkItemTypeDeleting] hin.
     */
    fun delete(
        projectId: UUID?,
        id: UUID,
    )

    /**
     * Sperrt den Typ `FOR UPDATE`, für Module, die etwas an ihn binden: Danach entsteht bis zum Ende der Transaktion kein
     * Arbeitspaket dieses Typs, und er verschwindet nicht. Anders als bei [delete] genügt im Projekt auch ein globaler Typ. Nur in
     * einer laufenden Transaktion und vor jeder Sperre auf der gebundenen Seite.
     */
    fun lockForBinding(
        projectId: UUID?,
        typeId: UUID,
    ): WorkItemType

    companion object {
        /** Schlüssel der Icons, die die Oberfläche kennt; bei den festen Typen gleich dem Typschlüssel. */
        val ICONS: Set<String> =
            setOf(
                "epic",
                "story",
                "task",
                "bug",
                "subtask",
                "phase",
                "work_package",
                "milestone",
                "bolt",
                "calendar",
                "document",
                "flag",
                "gear",
                "lightbulb",
                "package",
                "question",
                "shield",
                "star",
                "test",
                "wrench",
            )
    }
}
