package org.protrack.workitem.http

import org.protrack.common.http.BodyField
import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType
import org.protrack.workitem.Capability
import org.protrack.workitem.FieldType
import org.protrack.workitem.WorkItemTypes
import org.protrack.workitem.internal.DateValidation
import org.protrack.workitem.internal.NumberValidation
import org.protrack.workitem.internal.TextValidation

private const val MAX_PARENT_TYPES = 100

internal val FIELD_TYPE = BodyType.oneOf(FieldType.entries.associateBy { it.key })

/** Gelesen in `internal.FieldValues`, denn der Aufbau hängt am Datentyp. */
private val VALIDATION =
    BodyType.JSON.map(
        mapOf("anyOf" to listOf(TextValidation, NumberValidation, DateValidation).map { mapOf(BodySchema.OBJECT to it) }),
    ) { it }

/** Was an einem Typ änderbar ist; jede Änderung setzt den vollständigen neuen Stand. */
sealed class TypeFields(
    schemaName: String,
) : BodySchema(schemaName) {
    val name = required("name", BodyType.TEXT)
    val icon = required("icon", BodyType.TEXT, "Eines von " + WorkItemTypes.ICONS.joinToString { "`$it`" } + ".")
    val capabilities = required("capabilities", BodyType.listOf(BodyType.oneOf(Capability.entries.associateBy { it.key })))
    val parentTypeIds =
        required(
            "parentTypeIds",
            BodyType.listOf(BodyType.ID).map(mapOf("maxItems" to MAX_PARENT_TYPES)) { ids -> ids.takeIf { it.size <= MAX_PARENT_TYPES } },
        )
    val mayBeRoot = required("mayBeRoot", BodyType.FLAG)
}

object NewTypeBody : TypeFields("NewWorkItemType") {
    val key = required("key", BodyType.TEXT)
}

object TypeChangeBody : TypeFields("WorkItemTypeChange")

object NewFieldBody : BodySchema("NewField") {
    val key = required("key", BodyType.TEXT)
    val name = required("name", BodyType.TEXT)
    val dataType = required("dataType", FIELD_TYPE)
    val validation = optional("validation", VALIDATION, "Grenzen zum Datentyp; Ja/Nein, Auswahl und Benutzer haben keine.")
}

/** Die Prüfung muss dastehen, sonst fiele sie weg, wenn ein Aufrufer nur den Namen schickt. */
object FieldChangeBody : BodySchema("FieldChange") {
    val name = required("name", BodyType.TEXT)
    val validation = nullable("validation", VALIDATION, "Grenzen zum Datentyp; `null` heißt keine.")
}

/** `archived` ist Pflicht, sonst höbe ein Aufrufer, der es weglässt, die Archivierung auf. */
object OptionBody : BodySchema("FieldOption") {
    val id = optional("id", BodyType.ID, "Fehlt bei einem neuen Wert.")
    val name = required("name", BodyType.TEXT)
    val archived = required("archived", BodyType.FLAG)
}

object OptionsBody : BodySchema("FieldOptions", "Vollständige Liste in der gewünschten Reihenfolge; ein fehlender Wert wird gelöscht.") {
    val options = required("options", BodyType.listOf(BodyType.objectOf(OptionBody)))
}

object BindingBody : BodySchema("FieldBinding") {
    val required: BodyField<Boolean> = required("required", BodyType.FLAG)
    val defaultValue = nullable("defaultValue", BodyType.JSON, "Wert in der Form des Datentyps; `null` heißt keiner.")
    val position = required("position", BodyType.INT, "Ab 0.")
}
