package org.protrack.common.http

import org.protrack.common.idOf
import org.protrack.common.isStorable
import tools.jackson.databind.JsonNode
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

/** Seitengröße aus der Abfrage, geschrieben wie [PlainNumber]; leer gilt die Vorgabe. Den erlaubten Bereich prüft der Dienst. */
class PageLimit(
    raw: String,
) {
    val value: Int = Math.toIntExact(requireNotNull(numberOf(raw)) { "not a plain number" })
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

/**
 * Körper einer Anfrage als JSON-Objekt, das nur die Felder [fields] kennt. Anders als ein gebundenes Objekt unterscheidet er
 * ein fehlendes Feld von `null` und wandelt keine Werte um (`"5"` ist keine Zahl). Jede Abweichung, auch ein unbekanntes
 * Feld, ist 400 `request.invalid`. Doppelte Felder weist schon das Lesen ab (`fail-on-reading-dup-tree-key`).
 */
internal class JsonBody(
    private val node: JsonNode,
    fields: Set<String>,
) {
    init {
        if (!node.isObject || !fields.containsAll(node.propertyNames())) throw invalidRequest()
    }

    fun text(name: String): String = required(optionalText(name))

    fun optionalText(name: String): String? = value(name)?.let(::textOf)

    fun uuid(name: String): UUID = required(optionalUuid(name))

    fun optionalUuid(name: String): UUID? = value(name)?.let(::uuidOf)

    fun optionalLong(name: String): Long? =
        value(name)?.let {
            if (!it.isIntegralNumber || !it.canConvertToLong()) throw invalidRequest()
            it.longValue()
        }

    fun optionalInt(name: String): Int? =
        optionalLong(name)?.let {
            if (it !in Int.MIN_VALUE..Int.MAX_VALUE) throw invalidRequest()
            it.toInt()
        }

    fun boolean(name: String): Boolean {
        val value = required(value(name))
        if (!value.isBoolean) throw invalidRequest()
        return value.booleanValue()
    }

    fun texts(name: String): List<String> = elements(name).map(::textOf)

    fun uuids(name: String): List<UUID> = elements(name).map(::uuidOf)

    /** Beliebiges JSON, das der Dienst prüft; null, wenn das Feld fehlt oder `null` ist. */
    fun json(name: String): JsonNode? = value(name)

    /** Objekt, das nur die Felder [fields] kennt. */
    fun child(
        name: String,
        fields: Set<String>,
    ): JsonBody = JsonBody(required(value(name)), fields)

    /** Liste von Objekten, die nur die Felder [fields] kennen. */
    fun objects(
        name: String,
        fields: Set<String>,
    ): List<JsonBody> = elements(name).map { JsonBody(it, fields) }

    /**
     * Abbildung von ID auf Wert, leer, wenn das Feld fehlt. Ein `null` als Wert bleibt als JSON-`null` stehen; `null` statt der
     * Abbildung und zwei Schreibweisen derselben ID sind ungültig.
     */
    fun values(name: String): Map<UUID, JsonNode> {
        val values = node.get(name) ?: return emptyMap()
        if (!values.isObject) throw invalidRequest()
        val byId = values.properties().associate { (id, value) -> (idOf(id) ?: throw invalidRequest()) to value }
        if (byId.size != values.size()) throw invalidRequest()
        return byId
    }

    /** Das Feld muss dastehen, darf aber `null` sein. */
    fun <T> present(
        name: String,
        read: (String) -> T,
    ): T = if (has(name)) read(name) else throw invalidRequest()

    fun has(name: String): Boolean = node.has(name)

    private fun value(name: String): JsonNode? = node.get(name)?.takeUnless { it.isNull }

    private fun elements(name: String): List<JsonNode> {
        val value = required(value(name))
        if (!value.isArray) throw invalidRequest()
        return value.toList()
    }

    private fun <T : Any> required(value: T?): T = value ?: throw invalidRequest()

    private fun textOf(value: JsonNode): String {
        if (!value.isString) throw invalidRequest()
        val text = value.stringValue()
        if (!isStorable(text)) throw invalidRequest()
        return text
    }

    private fun uuidOf(value: JsonNode): UUID = idOf(textOf(value)) ?: throw invalidRequest()
}

/** Revision aus `If-Match: "<revision>"`. Fehlt die Kopfzeile: 428; `*`, schwache oder mehrere Werte: 400. */
internal fun expectedRevision(ifMatch: String?): Long {
    if (ifMatch == null) throw RequestException("request.ifMatchMissing", 428)
    val quoted = ifMatch.length > 2 && ifMatch.startsWith('"') && ifMatch.endsWith('"')
    return ifMatch.takeIf { quoted }?.let { numberOf(it.substring(1, it.length - 1)) } ?: throw invalidRequest()
}

internal fun etag(revision: Long) = "\"$revision\""

internal fun invalidRequest() = RequestException("request.invalid", 400)
