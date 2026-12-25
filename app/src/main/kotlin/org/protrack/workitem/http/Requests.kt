package org.protrack.workitem.http

import org.protrack.workitem.Capability
import org.protrack.workitem.Change
import org.protrack.workitem.TypeChange
import org.protrack.workitem.TypeDraft
import org.protrack.workitem.WorkItemException
import org.protrack.workitem.WorkItemType
import tools.jackson.databind.JsonNode
import java.util.UUID

private const val UUID_LENGTH = 36
private const val MAX_PARENT_TYPES = 100
private val TYPE_FIELDS = setOf("name", "icon", "capabilities", "parentTypeIds", "mayBeRoot")
private val REVISION = Regex("\"(\\d+)\"")

/**
 * Körper einer Anfrage als JSON-Objekt, das nur die Felder [fields] kennt. Anders als ein gebundenes Objekt unterscheidet er
 * ein fehlendes Feld von `null` und wandelt keine Werte um (`"5"` ist keine Zahl). Jede Abweichung, auch ein unbekanntes
 * Feld, ist 400 `request.invalid`.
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

    /** Das Feld muss dastehen, darf aber `null` sein. */
    fun <T> present(
        name: String,
        read: (String) -> T,
    ): T = if (node.has(name)) read(name) else throw invalidRequest()

    /** Fehlt das Feld, bleibt der Wert; [read] entscheidet, ob es `null` sein darf. */
    fun <T> change(
        name: String,
        read: (String) -> T,
    ): Change<T> = if (node.has(name)) Change.Set(read(name)) else Change.Keep

    private fun value(name: String): JsonNode? = node.get(name)?.takeUnless { it.isNull }

    private fun elements(name: String): List<JsonNode> {
        val value = required(value(name))
        if (!value.isArray) throw invalidRequest()
        return value.toList()
    }

    private fun <T : Any> required(value: T?): T = value ?: throw invalidRequest()

    /** U+0000 und halbe Ersatzpaare speichert PostgreSQL nicht. */
    private fun textOf(value: JsonNode): String {
        if (!value.isString) throw invalidRequest()
        val text = value.stringValue()
        if (text.codePoints().anyMatch { it == 0 || it in Char.MIN_SURROGATE.code..Char.MAX_SURROGATE.code }) throw invalidRequest()
        return text
    }

    private fun uuidOf(value: JsonNode): UUID {
        val text = textOf(value)
        if (text.length != UUID_LENGTH) throw invalidRequest()
        return runCatching { UUID.fromString(text) }.getOrElse { throw invalidRequest() }
    }
}

/** Revision aus `If-Match: "<revision>"`. Fehlt die Kopfzeile: 428; `*`, schwache oder mehrere Werte: 400. */
internal fun expectedRevision(ifMatch: String?): Long {
    if (ifMatch == null) throw WorkItemException("request.ifMatchMissing", 428)
    return REVISION.matchEntire(ifMatch)?.let { it.groupValues[1].toLongOrNull() } ?: throw invalidRequest()
}

internal fun etag(revision: Long) = "\"$revision\""

internal fun invalidRequest() = WorkItemException("request.invalid", 400)

/** Typ in der API: Fähigkeiten als [Capability.key] in der Reihenfolge von [Capability], Eltern-Typen in fester Reihenfolge. */
data class WorkItemTypeResponse(
    val id: UUID,
    val key: String,
    val name: String,
    val icon: String,
    val projectId: UUID?,
    val isFixed: Boolean,
    val mayBeRoot: Boolean,
    val capabilities: List<String>,
    val parentTypeIds: List<UUID>,
    val inUse: Boolean,
) {
    companion object {
        fun of(t: WorkItemType) =
            WorkItemTypeResponse(
                t.id,
                t.key,
                t.name,
                t.icon,
                t.projectId,
                t.isFixed,
                t.mayBeRoot,
                t.capabilities.sorted().map { it.key },
                t.parentTypeIds.sortedBy { "$it" },
                t.inUse,
            )
    }
}

internal fun typeDraft(node: JsonNode): TypeDraft {
    val body = JsonBody(node, TYPE_FIELDS + "key")
    return TypeDraft(
        key = body.text("key"),
        name = body.text("name"),
        icon = body.text("icon"),
        capabilities = capabilities(body),
        parentTypeIds = parentTypeIds(body),
        mayBeRoot = body.boolean("mayBeRoot"),
    )
}

internal fun typeChange(node: JsonNode): TypeChange {
    val body = JsonBody(node, TYPE_FIELDS)
    return TypeChange(
        name = body.text("name"),
        icon = body.text("icon"),
        capabilities = capabilities(body),
        parentTypeIds = parentTypeIds(body),
        mayBeRoot = body.boolean("mayBeRoot"),
    )
}

private fun capabilities(body: JsonBody): Set<Capability> =
    body.texts("capabilities").map { Capability.fromKey(it) ?: throw invalidRequest() }.toSet()

private fun parentTypeIds(body: JsonBody): Set<UUID> {
    val ids = body.uuids("parentTypeIds")
    if (ids.size > MAX_PARENT_TYPES) throw invalidRequest()
    return ids.toSet()
}
