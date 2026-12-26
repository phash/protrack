package org.protrack.workitem.http

import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType
import org.protrack.common.http.JsonBody
import org.protrack.workitem.FieldType
import org.protrack.workitem.MigrationRequest
import org.protrack.workitem.OnImpossible

/** Was Probelauf und Lauf gemeinsam haben. */
sealed class MigrationFields(
    name: String,
) : BodySchema(name) {
    val target = required("target", FIELD_TYPE)
    val createMissingOptions =
        required("createMissingOptions", BodyType.FLAG, "Legt beim Wechsel von Text zu Auswahl fehlende Auswahlwerte an.")

    fun request(body: JsonBody) = MigrationRequest(body[target], body[createMissingOptions])
}

object MigrationDryRunBody : MigrationFields("FieldMigrationDryRun")

object MigrationRunBody : MigrationFields("FieldMigrationRun") {
    private val COUNT = mapOf("minimum" to 0)

    val onImpossible =
        required(
            "onImpossible",
            BodyType.oneOf(OnImpossible.entries.associateBy { it.name.lowercase() }),
            "Nicht umwandelbare Werte: den Lauf abbrechen oder sie leeren.",
        )
    val expectedImpossible =
        required("expectedImpossible", BodyType.LONG.map(COUNT) { n -> n.takeIf { it >= 0 } }, "`impossible` aus dem Probelauf.")
    val expectedClearedDefaults =
        required("expectedClearedDefaults", BodyType.INT.map(COUNT) { n -> n.takeIf { it >= 0 } }, "`clearedDefaults` aus dem Probelauf.")
}
