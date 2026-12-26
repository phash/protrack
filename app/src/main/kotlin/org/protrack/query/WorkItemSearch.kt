package org.protrack.query

import org.protrack.common.Actor
import org.protrack.workflow.StatusCategory
import java.util.UUID

/** Konto in einer Antwort, auch ein gesperrtes: Tickets tragen es weiter. */
data class Person(
    val id: UUID,
    val displayName: String,
)

/** Token in einer Auswahl; [principalName] ist der angezeigte Name des Menschen, in dessen Auftrag er handelt. */
data class AgentToken(
    val id: UUID,
    val name: String,
    val principalName: String,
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
 * Ein Agent findet, was sein Mensch sieht, nur in Projekten, in denen sein Token „ansehen“ darf (Spec S1-7 4.2); `me` meint den Menschen.
 * Alle Tokens eines Kontos teilen sich zwei Plätze neben den drei der Oberfläche. Fehlt ihm das Projekt, nennt
 * `project.ProjectAccess.refusal` die Ursache; läuft er während des Lesens ab, ist die Antwort `project.TokenInvalidException`.
 *
 * `onScope` bekommt bei einer Abfrage ohne Projekt alle Projekte, die der Handelnde lesen darf, sobald sie feststehen und bevor etwas aus
 * ihnen gelesen ist. Wer für einen Agenten fragt, hält darüber die Nutzung fest (`project.CurrentActor.entered`, Spec S1-7 4.9); sonst
 * könnte das Projekt den Token nicht sperren. Ohne Projekt und ohne `onScope` ist ein Agent deshalb eine `IllegalArgumentException`.
 *
 * Fehler sind [QueryException]: `auth.forbidden` 403 für das System, `project.notFound` 404 ohne „ansehen“, `query.tooSlow` 422 nach 5
 * Sekunden und `query.tooMany` 429, wenn eine Sekunde lang kein Platz frei wird. Kein Aufruf darf in einer Transaktion stehen.
 */
interface WorkItemSearch {
    /** Eine Seite der Treffer. Dazu `query.invalid`, `query.fieldUnknown`, `query.textEmpty` und `query.cursorInvalid`, je 400 mit Pfad. */
    fun search(
        actor: Actor,
        projectId: UUID?,
        query: WorkItemQuery,
        onScope: ((Set<UUID>) -> Unit)? = null,
    ): SearchPage

    /**
     * Felder, nach denen sich im Bereich filtern lässt, mit Vergleichen und Auswahl: erst die festen, dann die freien nach Schlüssel.
     * Über alle Projekte nur globale freie Felder, aber Typen und Status aller sichtbaren Projekte.
     */
    fun fields(
        actor: Actor,
        projectId: UUID?,
        onScope: ((Set<UUID>) -> Unit)? = null,
    ): List<QueryFieldInfo>

    /**
     * Höchstens 50 Konten, die das Projekt ansehen dürfen, ohne `projectId` mindestens eines der sichtbaren Projekte; nach Name.
     * [text] kommt im Anzeigenamen vor, ohne Beachtung der Groß- und Kleinschreibung; über 200 Zeichen ist er `query.invalid` 400.
     */
    fun people(
        actor: Actor,
        projectId: UUID?,
        text: String?,
        onScope: ((Set<UUID>) -> Unit)? = null,
    ): List<Person>

    /**
     * Höchstens 50 Tokens, die in der Historie eines Tickets stehen, das der Handelnde sieht, auch widerrufene; nach Name. Sie sind die
     * Auswahl zu `changed.token`. [text] wie bei [people], hier im Namen des Tokens.
     */
    fun agents(
        actor: Actor,
        projectId: UUID?,
        text: String?,
        onScope: ((Set<UUID>) -> Unit)? = null,
    ): List<AgentToken>
}
