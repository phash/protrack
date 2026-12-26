package org.protrack.common.http

import org.protrack.common.idOf
import java.util.UUID

/**
 * Fehler in Pfad, Kopfzeilen oder Körper einer Anfrage, bevor ein Dienst sie sieht; [key] und [status] wie bei den Fehlern der Module.
 * [retryAfterSeconds] steht als `Retry-After` in der Antwort.
 */
class RequestException(
    val key: String,
    val status: Int,
    val retryAfterSeconds: Int? = null,
) : RuntimeException(key)

private val NUMBER = Regex("0|[1-9]\\d*")

private fun numberOf(raw: String): Long? = raw.takeIf(NUMBER::matches)?.toLongOrNull()

/**
 * Zahl aus Pfad oder Abfrage, nur Ziffern ohne führende Null. Spring läse als `Long` auch `0x1`, `+1` und `01`; dasselbe Ticket
 * hätte dann viele Pfade. Spring wandelt mit [valueOf] um; scheitert es, ist die Antwort 400 `request.invalid`. Ein leerer Wert
 * in der Abfrage gilt als nicht angegeben; im Pfad gibt es keinen.
 */
class PlainNumber private constructor(
    val value: Long,
) {
    companion object {
        @JvmStatic
        fun valueOf(raw: String): PlainNumber? =
            if (raw.isEmpty()) null else PlainNumber(requireNotNull(numberOf(raw)) { "not a plain number" })
    }
}

/** Seitengröße aus der Abfrage, geschrieben wie [PlainNumber]; leer gilt die Vorgabe. Den Bereich 1 bis [MAX] prüft der Dienst. */
class PageLimit(
    raw: String,
) {
    val value: Int = Math.toIntExact(requireNotNull(numberOf(raw)) { "not a plain number" })

    companion object {
        /** Einträge je Seite, für jede Liste. */
        const val MAX = 100
        const val DEFAULT = "50"
    }
}

/** ID aus Pfad oder Abfrage in der Form 8-4-4-4-12; `UUID.fromString` nähme auch `1-1-1-1-1`. Sonst wie [PlainNumber]. */
class PlainId private constructor(
    val value: UUID,
) {
    companion object {
        @JvmStatic
        fun valueOf(raw: String): PlainId? = if (raw.isEmpty()) null else PlainId(requireNotNull(idOf(raw)) { "not a plain id" })
    }
}

/** Revision aus `If-Match: "<revision>"`. Fehlt die Kopfzeile: 428; `*`, schwache oder mehrere Werte: 400. */
internal fun expectedRevision(ifMatch: String?): Long {
    if (ifMatch == null) throw RequestException("request.ifMatchMissing", 428)
    val quoted = ifMatch.length > 2 && ifMatch.startsWith('"') && ifMatch.endsWith('"')
    return ifMatch.takeIf { quoted }?.let { numberOf(it.substring(1, it.length - 1)) } ?: throw invalidRequest()
}

internal fun etag(revision: Long) = "\"$revision\""

internal fun invalidRequest() = RequestException("request.invalid", 400)
