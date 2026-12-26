package org.protrack.platform

import org.protrack.common.Actor
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import tools.jackson.databind.JsonNode
import java.util.UUID

/**
 * Ein `POST` in einem Projekt, das der Handelnde ansehen darf. [path] ist der Pfad ab dem Projekt, mit Nummern statt der Schreibweise der
 * Anfrage; [headers] sind alle Kopfzeilen, gelesen werden daraus `Idempotency-Key` und `If-Match`.
 */
class PostRequest(
    val actor: Actor,
    val projectId: UUID,
    val path: String,
    val headers: HttpHeaders,
    val body: JsonNode,
)

/** Ergebnis eines Aufrufs; bei einer Wiederholung ([isReplay]) der heutige Stand mit dem damaligen [status]. */
class Outcome<T : Any>(
    val value: T,
    val status: HttpStatus,
    val isReplay: Boolean,
) {
    /** Die Antwort aus [build]; eine Wiederholung trägt zusätzlich `Idempotency-Replayed: true`. */
    fun <B : Any> answer(build: (T, HttpStatus) -> ResponseEntity<B>): ResponseEntity<B> {
        val answer = build(value, status)
        if (!isReplay) return answer
        return ResponseEntity
            .status(answer.statusCode)
            .headers(answer.headers)
            .header(Idempotency.REPLAYED_HEADER, "true")
            .body(answer.body)
    }
}

/**
 * Wiederholbare Aufrufe mit `Idempotency-Key` (Spec S1-7 4.5). Der Schlüssel gilt je Token, sonst je Konto, 24 Stunden ab dem Erfolg.
 *
 * Fehler sind `RequestException`: `request.idempotencyKeyRequired` 400 (ein Token ohne Schlüssel), `request.invalid` 400 (nicht genau ein Wert
 * aus 1 bis 200 druckbaren ASCII-Zeichen), `request.idempotencyKeyReused` 422 (derselbe Schlüssel für eine andere Anfrage) und
 * `request.idempotencyKeyInProgress` 409 mit `Retry-After: 1`, solange unter dem Schlüssel ein Aufruf läuft; gewartet wird nie.
 */
interface Idempotency {
    /**
     * Führt [perform] höchstens einmal je Schlüssel aus. Aufzurufen nach der Prüfung, ob der Handelnde das Projekt sieht, und vor jeder
     * anderen: Recht zur Aktion, Revision und Inhalt prüft erst [perform], sonst scheiterte die Wiederholung eines geglückten Aufrufs daran.
     *
     * - Ohne Schlüssel läuft [perform] wie ein gewöhnlicher Aufruf, ohne Transaktion von hier.
     * - Ein neuer Schlüssel steht in einer Transaktion mit allem, was [perform] schreibt. Nach der Rückkehr ist sie festgeschrieben; scheitert
     *   [perform], bleibt nichts, und der Schlüssel ist sofort wieder frei.
     * - Bei einer Wiederholung liest [reread] das Ergebnis mit den heutigen Rechten; seine Fehler gehen hinaus. [reference] macht aus dem
     *   Ergebnis den Verweis dafür, höchstens 36 Zeichen und nie Inhalte.
     */
    fun <T : Any> post(
        request: PostRequest,
        status: HttpStatus,
        perform: () -> T,
        reference: (T) -> String,
        reread: (String) -> T,
    ): Outcome<T>

    companion object {
        const val HEADER = "Idempotency-Key"
        const val REPLAYED_HEADER = "Idempotency-Replayed"

        /** Längster Schlüssel in Zeichen. */
        const val MAX_KEY = 200
    }
}
