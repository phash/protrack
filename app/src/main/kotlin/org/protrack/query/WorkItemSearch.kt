package org.protrack.query

import org.protrack.common.Actor
import org.protrack.workflow.StatusCategory
import java.util.UUID

/** Konto in einer Antwort, auch ein gesperrtes: Tickets tragen es weiter. */
data class Person(
    val id: UUID,
    val displayName: String,
)

/** Zeile einer Trefferliste (Spec S1-5 6.4); [parent] null = kein Elternteil oder ein unsichtbares. */
data class SearchRow(
    val id: UUID,
    val projectKey: String,
    val number: Long,
    val title: String,
    val type: Type,
    val parent: Parent?,
    val status: Status,
    val priority: Int?,
    val owner: Person?,
) {
    data class Type(
        val id: UUID,
        val name: String,
    )

    /** Aus demselben Projekt wie das Ticket. */
    data class Parent(
        val id: UUID,
        val number: Long,
    )

    data class Status(
        val id: UUID,
        val name: String,
        val category: StatusCategory,
    )
}

/** Zahl aller Treffer, nicht nur dieser Seite; [more] heißt: Es sind mehr als [value]. */
data class SearchCount(
    val value: Int,
    val more: Boolean,
)

/** [next] ist der Cursor der nächsten Seite, null auf der letzten; [count] steht nur auf Wunsch. */
data class SearchPage(
    val rows: List<SearchRow>,
    val next: String?,
    val count: SearchCount?,
)

/**
 * Abfragen über Tickets (Spec S1-5). `projectId` ist der Geltungsbereich, null = alle Projekte, die der Handelnde ansehen darf. Die
 * Rechte stehen in derselben Anweisung wie Bedingung, Sortierung und Zahl; ein unsichtbares Ticket ändert keine Zeile, keine Zahl
 * und keine Reihenfolge. Auf die Dauer, und damit auf `query.tooSlow`, kann es wirken: Tickets zu hoher Stufe in einem sichtbaren
 * Projekt liest PostgreSQL mit, und häufige Wörter fremder Projekte vergrößern den Index des Volltexts.
 *
 * Fehler sind [QueryException]: `auth.forbidden` 403 für Agenten und das System (bis S1-7), `project.notFound` 404 ohne „ansehen“,
 * `query.tooSlow` 422 nach 5 Sekunden und `query.tooMany` 429, wenn eine Sekunde lang kein Platz frei wird. Kein Aufruf darf in einer
 * Transaktion stehen.
 */
interface WorkItemSearch {
    /** Eine Seite der Treffer. Dazu `query.invalid`, `query.fieldUnknown`, `query.textEmpty` und `query.cursorInvalid`, je 400 mit Pfad. */
    fun search(
        actor: Actor,
        projectId: UUID?,
        query: WorkItemQuery,
    ): SearchPage

    /**
     * Felder, nach denen sich im Bereich filtern lässt, mit Vergleichen und Auswahl: erst die festen, dann die freien nach Schlüssel.
     * Über alle Projekte nur globale freie Felder, aber Typen und Status aller sichtbaren Projekte.
     */
    fun fields(
        actor: Actor,
        projectId: UUID?,
    ): List<QueryFieldInfo>

    /**
     * Höchstens 50 Konten, die das Projekt ansehen dürfen, ohne `projectId` mindestens eines der sichtbaren Projekte; nach Name.
     * [text] kommt im Anzeigenamen vor, ohne Beachtung der Groß- und Kleinschreibung; über 200 Zeichen ist er `query.invalid` 400.
     */
    fun people(
        actor: Actor,
        projectId: UUID?,
        text: String?,
    ): List<Person>
}
