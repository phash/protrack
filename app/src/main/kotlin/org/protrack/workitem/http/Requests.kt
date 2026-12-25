package org.protrack.workitem.http

import org.protrack.common.http.JsonBody
import org.protrack.common.http.etag
import org.protrack.common.http.invalidRequest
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
import org.protrack.workitem.WorkItemType
import org.protrack.workitem.internal.FieldValues
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import tools.jackson.databind.JsonNode
import java.util.UUID

private const val MAX_PARENT_TYPES = 100
private val TYPE_FIELDS = setOf("name", "icon", "capabilities", "parentTypeIds", "mayBeRoot")

/** Fehlt das Feld, bleibt der Wert; [read] entscheidet, ob es `null` sein darf. */
internal fun <T> JsonBody.change(
    name: String,
    read: (String) -> T,
): Change<T> = if (has(name)) Change.Set(read(name)) else Change.Keep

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
