package org.protrack.query.internal

import org.protrack.common.ActorKind
import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType
import org.protrack.common.http.BodyUnion
import org.protrack.query.QueryField
import org.protrack.query.QueryLimits
import org.protrack.query.QueryOp
import org.protrack.query.QuerySortField

/**
 * Aufbau einer Abfrage. [QueryParser] nimmt die Namen aller Felder von hier, liest die Werte aber selbst, denn seine Fehler nennen Stelle und
 * Art; `QueryParserTest` prüft, dass er annimmt, was hier steht.
 */
object SearchBody : BodySchema("Search") {
    val where = optional("where", BodyType.JSON.map(mapOf(OBJECT to SearchNode)) { it }, "Fehlt sie, treffen alle sichtbaren Tickets zu.")
    val sort = optional("sort", BodyType.listOf(BodyType.objectOf(SortBody)).map(mapOf("maxItems" to QueryLimits.SORTS)) { it })
    val limit =
        withDefault(
            "limit",
            BodyType.INT.map(mapOf("minimum" to 1, "maximum" to QueryLimits.PAGE)) { it },
            QueryLimits.DEFAULT_PAGE,
            nullable = true,
            description = "Treffer je Seite.",
        )
    val after = optional("after", BodyType.TEXT, "`next` der vorigen Seite, bei sonst gleicher Abfrage.")
    val count = withDefault("count", BodyType.FLAG, false, nullable = true, description = "Zahl aller Treffer mitliefern.")
}

/** Knoten im Baum der Bedingungen. */
object SearchNode : BodyUnion(
    "SearchNode",
    "Höchstens ${QueryLimits.DEPTH} Ebenen und ${QueryLimits.CONDITIONS} Bedingungen, davon höchstens ${QueryLimits.COSTLY_CONDITIONS} " +
        "mit `text` oder `changed`.",
    { listOf(ConditionBody, AndBody, OrBody, NotBody) },
)

private val NODE = BodyType.JSON.map(mapOf(BodySchema.OBJECT to SearchNode)) { it }
private val NODES = BodyType.listOf(NODE).map(mapOf("minItems" to 1)) { it }

object AndBody : BodySchema("SearchAnd") {
    val and = required("and", NODES)
}

object OrBody : BodySchema("SearchOr") {
    val or = required("or", NODES)
}

object NotBody : BodySchema("SearchNot") {
    val not = required("not", NODE)
}

object ConditionBody : BodySchema("SearchCondition") {
    val field =
        required(
            "field",
            BodyType.TEXT,
            QueryField.Fixed.entries.joinToString { "`${it.key}`" } + " oder `custom:<Feld-ID>`. Vergleiche und Auswahl je Feld nennt " +
                "`GET /api/v1/work-items/query-fields`.",
        )
    val op = required("op", BodyType.oneOf(QueryOp.entries.associateBy { it.key }))
    val value =
        optional(
            "value",
            BodyType.JSON.map(
                mapOf(
                    "anyOf" to
                        listOf(
                            SINGLE,
                            mapOf("type" to "array", "items" to SINGLE, "maxItems" to QueryLimits.LIST),
                            mapOf(OBJECT to ChangeBody),
                        ),
                ),
            ) { it },
            "Form nach Datentyp des Felds; eine Liste nur bei " +
                QueryOp.entries.filter { it.takesList }.joinToString { "`${it.key}`" } +
                ", nichts bei `empty` und `notEmpty`.",
        )
}

private val SINGLE: Map<String, Any> =
    mapOf("anyOf" to listOf(mapOf("type" to listOf("string", "number", "boolean")), mapOf(BodySchema.OBJECT to TodayBody)))

object TodayBody : BodySchema("SearchToday", "Heute in der Zeitzone des Projekts, verschoben um so viele Tage.") {
    val today =
        required(
            "today",
            BodyType.INT.map(mapOf("minimum" to -QueryLimits.TODAY_DAYS, "maximum" to QueryLimits.TODAY_DAYS)) { it },
        )
}

private val INSTANT = BodyType.TEXT.map(mapOf("format" to "date-time")) { it }

object ChangeBody : BodySchema("SearchChange", "Wert zu `changed`; alle Angaben gelten für denselben Eintrag der Historie.") {
    val by = optional("by", BodyType.oneOf(ActorKind.entries.associateBy { it.key }))
    val principal = optional("principal", BodyType.TEXT, "ID eines Kontos oder `me`.")
    val token = optional("token", BodyType.ID, "Aus `GET /api/v1/work-items/query-people?kind=agent`.")
    val from = optional("from", INSTANT)
    val to = optional("to", INSTANT, "Gehört nicht mehr zum Zeitraum.")
}

object SortBody : BodySchema("SearchSort") {
    val field = required("field", BodyType.oneOf(QuerySortField.entries.associateBy { it.key }))
    val direction =
        optional(
            "direction",
            BodyType.oneOf(listOf("asc", "desc").associateWith { it }),
            "Vorgabe `asc`, bei `relevance` nur `desc`.",
        )
}
