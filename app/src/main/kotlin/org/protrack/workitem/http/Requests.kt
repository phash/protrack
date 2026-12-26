package org.protrack.workitem.http

import org.protrack.common.http.BodyField
import org.protrack.common.http.JsonBody
import org.protrack.common.http.UnreadBody
import org.protrack.common.http.etag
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

/** Fehlt das Feld, bleibt der Wert. */
internal fun <T> JsonBody.change(field: BodyField<T>): Change<T> = if (has(field)) Change.Set(get(field)) else Change.Keep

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

internal fun typeDraft(unread: UnreadBody<NewTypeBody>): TypeDraft {
    val body = unread.read(NewTypeBody)
    return TypeDraft(
        key = body[NewTypeBody.key],
        name = body[NewTypeBody.name],
        icon = body[NewTypeBody.icon],
        capabilities = body[NewTypeBody.capabilities].toSet(),
        parentTypeIds = body[NewTypeBody.parentTypeIds].toSet(),
        mayBeRoot = body[NewTypeBody.mayBeRoot],
    )
}

internal fun typeChange(unread: UnreadBody<TypeChangeBody>): TypeChange {
    val body = unread.read(TypeChangeBody)
    return TypeChange(
        name = body[TypeChangeBody.name],
        icon = body[TypeChangeBody.icon],
        capabilities = body[TypeChangeBody.capabilities].toSet(),
        parentTypeIds = body[TypeChangeBody.parentTypeIds].toSet(),
        mayBeRoot = body[TypeChangeBody.mayBeRoot],
    )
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

internal fun fieldDraft(unread: UnreadBody<NewFieldBody>): FieldDraft {
    val body = unread.read(NewFieldBody)
    return FieldDraft(body[NewFieldBody.key], body[NewFieldBody.name], body[NewFieldBody.dataType], body[NewFieldBody.validation])
}

internal fun fieldChange(unread: UnreadBody<FieldChangeBody>): FieldChange {
    val body = unread.read(FieldChangeBody)
    return FieldChange(body[FieldChangeBody.name], body[FieldChangeBody.validation])
}

internal fun optionDrafts(unread: UnreadBody<OptionsBody>): List<OptionDraft> =
    unread.read(OptionsBody)[OptionsBody.options].map { OptionDraft(it[OptionBody.id], it[OptionBody.name], it[OptionBody.archived]) }

/** Pflichtangabe, Standardwert und Position einer Bindung. */
internal fun bindingBody(unread: UnreadBody<BindingBody>): Triple<Boolean, JsonNode?, Int> {
    val body = unread.read(BindingBody)
    return Triple(body[BindingBody.required], body[BindingBody.defaultValue], body[BindingBody.position])
}
