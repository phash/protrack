package org.protrack.workitem.http

import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType

private const val FIELD_VALUES = "Werte freier Felder nach Feld-ID; die Form hängt am Datentyp des Felds. `null` leert."

object NewWorkItemBody : BodySchema("NewWorkItem") {
    val typeId = required("typeId", BodyType.ID)
    val title = required("title", BodyType.TEXT)
    val description = optional("description", BodyType.TEXT, "Markdown.")
    val parentNumber = optional("parentNumber", BodyType.LONG)
    val ownerId = optional("ownerId", BodyType.ID)
    val priority = optional("priority", BodyType.INT, "1 bis 5.")
    val fields =
        withDefault("fields", BodyType.VALUES, emptyMap(), description = "$FIELD_VALUES Ein fehlendes Feld bekommt seinen Standardwert.")
}

object WorkItemChangeBody : BodySchema("WorkItemChange", "Ein fehlendes Feld bleibt, wie es ist, `null` leert es.") {
    val title = changeable("title", BodyType.TEXT)
    val description = optional("description", BodyType.TEXT, "Markdown.")
    val ownerId = optional("ownerId", BodyType.ID)
    val priority = optional("priority", BodyType.INT, "1 bis 5.")
    val fields = withDefault("fields", BodyType.VALUES, emptyMap(), description = "$FIELD_VALUES Ein fehlendes Feld bleibt.")
}

object MoveBody : BodySchema("WorkItemMove") {
    val parentNumber = nullable("parentNumber", BodyType.LONG, "Nummer des neuen Elternteils; `null` hängt das Ticket nach oben.")
}

object LevelBody : BodySchema("WorkItemLevel") {
    val levelId = required("levelId", BodyType.ID, "`id` aus `GET /api/v1/projects/{key}/security-levels`.")
}

object CommentBody : BodySchema("CommentText") {
    val body = required("body", BodyType.TEXT, "Markdown.")
}
