package org.protrack.workitem.http

import org.protrack.workitem.Capability
import org.protrack.workitem.Change
import org.protrack.workitem.Field
import org.protrack.workitem.FieldBinding
import org.protrack.workitem.FieldChange
import org.protrack.workitem.FieldDraft
import org.protrack.workitem.FieldType
import org.protrack.workitem.OptionDraft
import org.protrack.workitem.TypeChange
import org.protrack.workitem.TypeDraft
import org.protrack.workitem.WorkItemException
import org.protrack.workitem.WorkItemType
import org.protrack.workitem.internal.FieldValues
import org.protrack.workitem.internal.idOf
import org.protrack.workitem.internal.isStorable
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import tools.jackson.databind.JsonNode
import java.util.UUID

private const val MAX_PARENT_TYPES = 100
private val TYPE_FIELDS = setOf("name", "icon", "capabilities", "parentTypeIds", "mayBeRoot")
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
    if (ifMatch == null) throw WorkItemException("request.ifMatchMissing", 428)
    val quoted = ifMatch.length > 2 && ifMatch.startsWith('"') && ifMatch.endsWith('"')
    return ifMatch.takeIf { quoted }?.let { numberOf(it.substring(1, it.length - 1)) } ?: throw invalidRequest()
}

internal fun etag(revision: Long) = "\"$revision\""

internal fun invalidRequest() = WorkItemException("request.invalid", 400)

/**
 * Typ in der API: Fähigkeiten als [Capability.key] in der Reihenfolge von [Capability], Eltern-Typen in fester Reihenfolge.
 * [inUse] null heißt unbekannt: Der Aufrufer darf nicht erfahren, ob Tickets den Typ nutzen, denn er sieht sie vielleicht nicht.
 */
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
    val inUse: Boolean?,
) {
    companion object {
        /** Mit der wahren Nutzung; nur für Aufrufer, die [t] verwalten dürfen. */
        fun of(t: WorkItemType) = of(t, t.inUse)

        /** Für einen Aufrufer im Projekt; die Nutzung eines globalen Typs verriete auch Tickets anderer Projekte. */
        fun inProject(
            t: WorkItemType,
            canManage: Boolean,
        ) = of(t, t.inUse.takeIf { canManage && t.projectId != null })

        private fun of(
            t: WorkItemType,
            inUse: Boolean?,
        ) = WorkItemTypeResponse(
            t.id,
            t.key,
            t.name,
            t.icon,
            t.projectId,
            t.isFixed,
            t.mayBeRoot,
            t.capabilities.sorted().map { it.key },
            t.parentTypeIds.sortedBy { "$it" },
            inUse,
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

/**
 * Freies Feld in der API: Datentyp als [FieldType.key], Prüfung mit den gesetzten Grenzen, Auswahlwerte nach Position. `inUse` null
 * heißt unbekannt wie bei [WorkItemTypeResponse]; wer die Nutzung erfahren darf, entscheidet der Aufruf von `Fields`.
 */
data class FieldResponse(
    val id: UUID,
    val key: String,
    val name: String,
    val dataType: String,
    val projectId: UUID?,
    val validation: JsonNode,
    val options: List<Option>,
    val inUse: Boolean?,
    val revision: Long,
) {
    data class Option(
        val id: UUID,
        val name: String,
        val position: Int,
        val archived: Boolean,
        val inUse: Boolean?,
    )

    companion object {
        fun of(f: Field) =
            FieldResponse(
                f.id,
                f.key,
                f.name,
                f.dataType.key,
                f.projectId,
                FieldValues.writeValidation(f.validation),
                f.options.map { Option(it.id, it.name, it.position, it.archived, it.inUse) },
                f.inUse,
                f.revision,
            )
    }
}

/** Bindung in der API; [projectId] null = gilt in allen Projekten. */
data class FieldBindingResponse(
    val typeId: UUID,
    val fieldId: UUID,
    val projectId: UUID?,
    val required: Boolean,
    val defaultValue: JsonNode?,
    val position: Int,
) {
    companion object {
        fun of(b: FieldBinding) = FieldBindingResponse(b.typeId, b.fieldId, b.projectId, b.required, b.defaultValue, b.position)
    }
}

internal fun fieldAnswer(
    field: Field,
    status: HttpStatus = HttpStatus.OK,
): ResponseEntity<FieldResponse> = ResponseEntity.status(status).eTag(etag(field.revision)).body(FieldResponse.of(field))

internal fun fieldDraft(node: JsonNode): FieldDraft {
    val body = JsonBody(node, setOf("key", "name", "dataType", "validation"))
    return FieldDraft(
        key = body.text("key"),
        name = body.text("name"),
        dataType = FieldType.fromKey(body.text("dataType")) ?: throw invalidRequest(),
        validation = body.json("validation"),
    )
}

/** Die Prüfung muss dastehen, sonst fiele sie weg, wenn ein Aufrufer nur den Namen schickt. */
internal fun fieldChange(node: JsonNode): FieldChange {
    val body = JsonBody(node, setOf("name", "validation"))
    return FieldChange(body.text("name"), body.present("validation", body::json))
}

/** `archived` ist Pflicht, sonst höbe ein Aufrufer, der es weglässt, die Archivierung auf. */
internal fun optionDrafts(node: JsonNode): List<OptionDraft> =
    JsonBody(node, setOf("options")).objects("options", setOf("id", "name", "archived")).map {
        OptionDraft(it.optionalUuid("id"), it.text("name"), it.boolean("archived"))
    }

/** Pflichtangabe, Standardwert und Position einer Bindung. */
internal fun bindingBody(node: JsonNode): Triple<Boolean, JsonNode?, Int> {
    val body = JsonBody(node, setOf("required", "defaultValue", "position"))
    return Triple(
        body.boolean("required"),
        body.present("defaultValue", body::json),
        body.optionalInt("position") ?: throw invalidRequest(),
    )
}
