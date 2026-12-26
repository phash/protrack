package org.protrack.query.internal

import org.protrack.common.ActorKind
import org.protrack.common.idOf
import org.protrack.common.isStorable
import org.protrack.query.QueryException
import org.protrack.query.QueryField
import org.protrack.query.QueryLimits
import org.protrack.query.QueryNode
import org.protrack.query.QueryOp
import org.protrack.query.QueryPerson
import org.protrack.query.QueryProblem
import org.protrack.query.QuerySort
import org.protrack.query.QuerySortField
import org.protrack.query.QueryValue
import org.protrack.query.WorkItemQuery
import tools.jackson.databind.JsonNode
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

private val BODY = setOf("where", "sort", "limit", "after", "count")
private val GROUPS = setOf("and", "or", "not")
private val CONDITION = setOf("field", "op", "value")
private val CHANGE = setOf("by", "principal", "token", "from", "to")
private val SORT = setOf("field", "direction")
private val ACTOR_KINDS = ActorKind.entries.associateBy { it.key }

/**
 * Liest den Körper einer Abfrage (Spec S1-5 5.1, 6.4). Er ist die Grenze zu fremden Eingaben: Tiefe, Zahl der Bedingungen und
 * Länge der Listen gelten schon beim Lesen, so dass auch ein sehr tiefer Körper nach [QueryLimits.DEPTH] Knoten endet. `null`
 * gilt wie überall in der API als nicht angegeben, Werte werden nicht umgewandelt.
 *
 * Kommazahlen müssen als `BigDecimal` gelesen sein (`application.yaml`); ein `double` hat womöglich schon Stellen verloren und
 * ist ungültig. Doppelte Felder weist der `JsonMapper` ab.
 */
object QueryParser {
    /** [QueryException] `query.invalid` mit Pfad und Art oder `query.fieldUnknown` mit Pfad, beide 400. */
    fun parse(body: JsonNode): WorkItemQuery {
        checkObject(body, BODY, "")
        return WorkItemQuery(
            where = body.given("where")?.let { TreeReader().node(it, "where", 1) },
            sort = body.given("sort")?.let(::sorts).orEmpty(),
            limit = body.given("limit")?.let { int(it, "limit") } ?: QueryLimits.DEFAULT_PAGE,
            after = body.given("after")?.let { storable(string(it, "after"), "after") },
            count = body.given("count")?.let { boolean(it, "count") } ?: false,
        )
    }

    private fun sorts(node: JsonNode): List<QuerySort> {
        checkArray(node, QueryLimits.SORTS, "sort")
        return node.mapIndexed { i, sort -> sort(sort, "sort[$i]") }
    }

    private fun sort(
        node: JsonNode,
        path: String,
    ): QuerySort {
        checkObject(node, SORT, path)
        val name = string(node.given("field") ?: throw invalid("$path.field", QueryProblem.MISSING), "$path.field")
        val field = QuerySortField.fromKey(name) ?: throw invalid("$path.field", QueryProblem.UNKNOWN_SORT)
        val direction = node.given("direction") ?: return QuerySort(field)
        return when (string(direction, "$path.direction")) {
            "asc" -> QuerySort(field, descending = false)
            "desc" -> QuerySort(field, descending = true)
            else -> throw invalid("$path.direction", QueryProblem.INVALID_VALUE)
        }
    }
}

/** Zählt beim Gang durch einen Baum Ebenen und Bedingungen; je Baum eine neue Instanz. */
internal class TreeBounds {
    private var conditions = 0
    private var costly = 0

    fun checkDepth(
        depth: Int,
        path: String,
    ) {
        if (depth > QueryLimits.DEPTH) throw invalid(path, QueryProblem.TOO_DEEP)
    }

    fun countCondition(path: String) {
        if (++conditions > QueryLimits.CONDITIONS) throw invalid(path, QueryProblem.TOO_MANY)
    }

    /** Zusätzlich zu [countCondition], sobald das Feld bekannt ist. */
    fun countCostly(
        field: QueryField,
        path: String,
    ) {
        val isCostly = field == QueryField.Fixed.TEXT || field == QueryField.Fixed.CHANGED
        if (isCostly && ++costly > QueryLimits.COSTLY_CONDITIONS) throw invalid(path, QueryProblem.TOO_MANY)
    }
}

private class TreeReader {
    private val bounds = TreeBounds()

    fun node(
        json: JsonNode,
        path: String,
        depth: Int,
    ): QueryNode {
        bounds.checkDepth(depth, path)
        if (!json.isObject) throw invalid(path, QueryProblem.WRONG_TYPE)
        if (json.has("field")) return condition(json, path)
        val kind = json.propertyNames().singleOrNull()?.takeIf { it in GROUPS } ?: throw invalid(path, QueryProblem.NOT_A_NODE)
        val content = json.get(kind)
        return when (kind) {
            "and" -> QueryNode.And(children(content, "$path.and", depth))
            "or" -> QueryNode.Or(children(content, "$path.or", depth))
            else -> QueryNode.Not(node(content, "$path.not", depth + 1))
        }
    }

    /** Jedes Kind enthält eine Bedingung oder ist ein Fehler; daher endet auch eine sehr lange Liste an der Zahl der Bedingungen. */
    private fun children(
        json: JsonNode,
        path: String,
        depth: Int,
    ): List<QueryNode> {
        if (!json.isArray) throw invalid(path, QueryProblem.WRONG_TYPE)
        if (json.isEmpty) throw invalid(path, QueryProblem.EMPTY)
        return json.mapIndexed { i, child -> node(child, "$path[$i]", depth + 1) }
    }

    private fun condition(
        json: JsonNode,
        path: String,
    ): QueryNode.Condition {
        bounds.countCondition(path)
        checkObject(json, CONDITION, path)
        val name = string(json.given("field") ?: throw invalid("$path.field", QueryProblem.MISSING), "$path.field")
        val field = QueryField.fromKey(name) ?: throw fieldUnknown("$path.field")
        bounds.countCostly(field, path)
        val opName = string(json.given("op") ?: throw invalid("$path.op", QueryProblem.MISSING), "$path.op")
        val op = QueryOp.fromKey(opName) ?: throw invalid("$path.op", QueryProblem.UNKNOWN_OPERATOR)
        val value = json.given("value") ?: return QueryNode.Condition(field, op)
        val valuePath = "$path.value"
        return QueryNode.Condition(
            field,
            op,
            when {
                field == QueryField.Fixed.CHANGED -> change(value, valuePath)
                value.isArray -> many(value, valuePath)
                else -> single(value, valuePath)
            },
        )
    }

    private fun many(
        json: JsonNode,
        path: String,
    ): QueryValue {
        checkArray(json, QueryLimits.LIST, path)
        return QueryValue.Many(json.mapIndexed { i, item -> single(item, "$path[$i]") })
    }

    private fun single(
        json: JsonNode,
        path: String,
    ): QueryValue =
        when {
            json.isString -> QueryValue.Text(text(json, path))
            json.isBoolean -> QueryValue.Flag(json.booleanValue())
            json.isObject -> today(json, path)
            else -> QueryValue.Number(exactNumber(json) ?: throw invalid(path, QueryProblem.WRONG_TYPE))
        }

    private fun today(
        json: JsonNode,
        path: String,
    ): QueryValue {
        if (json.propertyNames().singleOrNull() != "today") throw invalid(path, QueryProblem.UNKNOWN_PROPERTY)
        val days = json.given("today") ?: throw invalid("$path.today", QueryProblem.MISSING)
        return QueryValue.Today(int(days, "$path.today"))
    }

    private fun change(
        json: JsonNode,
        path: String,
    ): QueryValue {
        checkObject(json, CHANGE, path)

        fun <T : Any> part(
            name: String,
            read: (String) -> T?,
        ): T? =
            json.given(name)?.let {
                read(text(it, "$path.$name")) ?: throw invalid("$path.$name", QueryProblem.INVALID_VALUE)
            }
        return QueryValue.Change(
            by = part("by", ACTOR_KINDS::get),
            principal = part("principal", QueryPerson::parse),
            token = part("token", ::idOf),
            from = part("from", ::instantOf),
            to = part("to", ::instantOf),
        )
    }
}

internal fun invalid(
    path: String,
    problem: QueryProblem,
) = QueryException("query.invalid", 400, path, problem)

/** Gleich für einen unbekannten Namen, ein fehlendes und ein unsichtbares Feld. */
internal fun fieldUnknown(path: String) = QueryException("query.fieldUnknown", 400, path)

/** [text], wenn er höchstens [QueryLimits.TEXT] Zeichen hat und PostgreSQL ihn speichern kann. */
internal fun checkedText(
    text: String,
    path: String,
): String {
    if (text.codePointCount(0, text.length) > QueryLimits.TEXT) throw invalid(path, QueryProblem.TOO_LONG)
    return storable(text, path)
}

private fun storable(
    text: String,
    path: String,
): String = if (isStorable(text)) text else throw invalid(path, QueryProblem.INVALID_CHARACTERS)

/** `null` gilt als nicht angegeben. */
private fun JsonNode.given(name: String): JsonNode? = get(name)?.takeUnless { it.isNull }

private fun checkObject(
    json: JsonNode,
    names: Set<String>,
    path: String,
) {
    if (!json.isObject) throw invalid(path, QueryProblem.WRONG_TYPE)
    if (!names.containsAll(json.propertyNames())) throw invalid(path, QueryProblem.UNKNOWN_PROPERTY)
}

private fun checkArray(
    json: JsonNode,
    max: Int,
    path: String,
) {
    if (!json.isArray) throw invalid(path, QueryProblem.WRONG_TYPE)
    if (json.size() > max) throw invalid(path, QueryProblem.TOO_MANY)
}

private fun string(
    json: JsonNode,
    path: String,
): String = if (json.isString) json.stringValue() else throw invalid(path, QueryProblem.WRONG_TYPE)

private fun text(
    json: JsonNode,
    path: String,
): String = checkedText(string(json, path), path)

private fun boolean(
    json: JsonNode,
    path: String,
): Boolean = if (json.isBoolean) json.booleanValue() else throw invalid(path, QueryProblem.WRONG_TYPE)

private fun int(
    json: JsonNode,
    path: String,
): Int {
    if (!json.isIntegralNumber) throw invalid(path, QueryProblem.WRONG_TYPE)
    if (!json.canConvertToInt()) throw invalid(path, QueryProblem.OUT_OF_RANGE)
    return json.intValue()
}

private fun exactNumber(json: JsonNode): BigDecimal? = json.takeIf { it.isIntegralNumber || it.isBigDecimal }?.decimalValue()

private fun instantOf(text: String): Instant? =
    try {
        OffsetDateTime.parse(text).toInstant()
    } catch (e: DateTimeParseException) {
        null
    }
