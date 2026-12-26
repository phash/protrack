package org.protrack.query.internal

import org.protrack.common.idOf
import org.protrack.common.isEmptyText
import org.protrack.query.QueryDataType
import org.protrack.query.QueryException
import org.protrack.query.QueryField
import org.protrack.query.QueryFieldInfo
import org.protrack.query.QueryLimits
import org.protrack.query.QueryNode
import org.protrack.query.QueryOp
import org.protrack.query.QueryPerson
import org.protrack.query.QueryProblem
import org.protrack.query.QuerySort
import org.protrack.query.QuerySortField
import org.protrack.query.QueryValue
import org.protrack.query.WorkItemQuery
import org.protrack.workflow.StatusCategory
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID

private const val MAX_DIGITS = 15
private const val MAX_FRACTION_DIGITS = 6
private val DATE = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private val CATEGORIES = StatusCategory.entries.associateBy { it.name.lowercase() }

/** Zeitpunkte, die PostgreSQL sicher fasst: Jahre 1 bis 9999. */
private val FIRST_INSTANT = Instant.parse("0001-01-01T00:00:00Z")
private val END_INSTANT = Instant.parse("+10000-01-01T00:00:00Z")

/**
 * Geprüfte Abfrage. Nur [QueryRules] erzeugt sie: Der Konstruktor ist privat und der Übersetzer nimmt nichts anderes an. Die
 * Knoten darin entstehen neu; eine Liste, die der Aufrufer später ändert, wirkt nicht mehr.
 */
class CheckedQuery private constructor(
    val where: CheckedNode?,
    val sort: List<QuerySort>,
    val limit: Int,
    val after: String?,
    val count: Boolean,
) {
    companion object QueryRules {
        /**
         * Prüft [query] gegen die Felder, nach denen der Aufrufer filtern darf. Alle Grenzen gelten hier noch einmal, denn eine Abfrage
         * muss nicht aus [QueryParser] kommen. Fehler sind [QueryException] mit 400 und Pfad: `query.fieldUnknown` für jedes Feld, das
         * nicht in [fields] steht, `query.textEmpty`, `query.cursorInvalid`, sonst `query.invalid` mit der Art.
         */
        fun check(
            query: WorkItemQuery,
            fields: List<QueryFieldInfo>,
        ): CheckedQuery {
            val where = query.where?.let { TreeChecker(fields).node(it, "where", 1) }
            if (query.limit !in 1..QueryLimits.PAGE) throw invalid("limit", QueryProblem.OUT_OF_RANGE)
            if (query.after != null && query.after.length !in 1..QueryLimits.CURSOR) {
                throw QueryException("query.cursorInvalid", 400, "after")
            }
            return CheckedQuery(where, checkedSort(query.sort, where), query.limit, query.after, query.count)
        }
    }
}

sealed interface CheckedNode {
    data class And(
        val children: List<CheckedNode>,
    ) : CheckedNode

    data class Or(
        val children: List<CheckedNode>,
    ) : CheckedNode

    data class Not(
        val child: CheckedNode,
    ) : CheckedNode

    /** [path] ist die Stelle der Bedingung in der Anfrage (`where.and[2]`), für Fehler, die erst die Datenbank findet. */
    data class Condition(
        val field: QueryField,
        val dataType: QueryDataType,
        val op: QueryOp,
        val value: CheckedValue,
        val path: String,
    ) : CheckedNode
}

/** Wert in der Form des Datentyps. Listen sind nie leer und ohne Doppelte; ein Vergleich mit einem einzelnen Wert hat genau einen. */
sealed interface CheckedValue {
    /** Bei `empty` und `notEmpty`. */
    data object None : CheckedValue

    /** Projekt, Typ, Status, Ticket oder Auswahlwert. */
    data class Ids(
        val ids: List<UUID>,
    ) : CheckedValue

    data class People(
        val people: List<QueryPerson>,
    ) : CheckedValue

    data class Categories(
        val categories: List<StatusCategory>,
    ) : CheckedValue

    data class Integers(
        val numbers: List<Long>,
    ) : CheckedValue

    data class Numbers(
        val numbers: List<BigDecimal>,
    ) : CheckedValue

    data class Days(
        val days: List<QueryDay>,
    ) : CheckedValue

    data class Flag(
        val flag: Boolean,
    ) : CheckedValue

    /** Für `contains`, `eq` und die Volltextsuche; nie leer. */
    data class Text(
        val text: String,
    ) : CheckedValue

    /** Mindestens eine Angabe. */
    data class Change(
        val change: QueryValue.Change,
    ) : CheckedValue
}

/** Tag in einer Bedingung. */
sealed interface QueryDay {
    data class On(
        val date: LocalDate,
    ) : QueryDay

    /** Wie [QueryValue.Today]. */
    data class Today(
        val days: Int,
    ) : QueryDay
}

private class TreeChecker(
    fields: List<QueryFieldInfo>,
) {
    private val fields = fields.associateBy { it.field }
    private val bounds = TreeBounds()

    fun node(
        node: QueryNode,
        path: String,
        depth: Int,
    ): CheckedNode {
        bounds.checkDepth(depth, path)
        return when (node) {
            is QueryNode.And -> CheckedNode.And(children(node.children, "$path.and", depth))
            is QueryNode.Or -> CheckedNode.Or(children(node.children, "$path.or", depth))
            is QueryNode.Not -> CheckedNode.Not(node(node.child, "$path.not", depth + 1))
            is QueryNode.Condition -> condition(node, path)
        }
    }

    private fun children(
        children: List<QueryNode>,
        path: String,
        depth: Int,
    ): List<CheckedNode> {
        if (children.isEmpty()) throw invalid(path, QueryProblem.EMPTY)
        return children.mapIndexed { i, child -> node(child, "$path[$i]", depth + 1) }
    }

    /** Zuerst das Feld: Ein unsichtbares darf auch über Vergleich und Wert nichts verraten. */
    private fun condition(
        condition: QueryNode.Condition,
        path: String,
    ): CheckedNode {
        bounds.countCondition(path)
        val info = fields[condition.field] ?: throw fieldUnknown("$path.field")
        bounds.countCostly(info.field, path)
        if (condition.op !in info.ops) throw invalid("$path.op", QueryProblem.OPERATOR_NOT_ALLOWED)
        val value = checkedValue(info, condition.op, condition.value, "$path.value")
        return CheckedNode.Condition(info.field, info.dataType, condition.op, value, path)
    }
}

private fun checkedValue(
    info: QueryFieldInfo,
    op: QueryOp,
    value: QueryValue,
    path: String,
): CheckedValue {
    if (op == QueryOp.EMPTY || op == QueryOp.NOT_EMPTY) {
        if (value != QueryValue.None) throw invalid(path, QueryProblem.UNEXPECTED_VALUE)
        return CheckedValue.None
    }
    if (value == QueryValue.None) throw invalid(path, QueryProblem.MISSING)
    val items = items(op, value, path)
    return when (info.dataType) {
        QueryDataType.ID, QueryDataType.TICKET -> {
            CheckedValue.Ids(items.read { item, _ -> idOf(item) })
        }

        QueryDataType.SELECT, QueryDataType.MULTI_SELECT -> {
            val options = info.options.map { it.id }.toSet()
            CheckedValue.Ids(
                items.read { item, at -> idOf(item)?.also { if (it !in options) throw invalid(at, QueryProblem.UNKNOWN_OPTION) } },
            )
        }

        QueryDataType.USER -> {
            CheckedValue.People(items.read { item, _ -> (item as? QueryValue.Text)?.let { QueryPerson.parse(it.text) } })
        }

        QueryDataType.STATUS_CATEGORY -> {
            CheckedValue.Categories(items.read { item, _ -> (item as? QueryValue.Text)?.let { CATEGORIES[it.text] } })
        }

        QueryDataType.INTEGER -> {
            CheckedValue.Integers(items.read { item, _ -> (item as? QueryValue.Number)?.let { longOf(it.number) } })
        }

        QueryDataType.NUMBER -> {
            CheckedValue.Numbers(items.read { item, _ -> (item as? QueryValue.Number)?.let { normalized(it.number) } })
        }

        QueryDataType.DATE -> {
            CheckedValue.Days(items.read(::dayOf))
        }

        QueryDataType.BOOLEAN -> {
            CheckedValue.Flag(items.read { item, _ -> (item as? QueryValue.Flag)?.flag }.single())
        }

        QueryDataType.TEXT -> {
            CheckedValue.Text(items.read(::textOf).single().ifBlankText { throw invalid(path, QueryProblem.EMPTY) })
        }

        QueryDataType.SEARCH -> {
            CheckedValue.Text(items.read(::textOf).single().ifBlankText { throw QueryException("query.textEmpty", 400, path) })
        }

        QueryDataType.CHANGES -> {
            CheckedValue.Change(items.read { item, _ -> item as? QueryValue.Change }.single().also { checkChange(it, path) })
        }
    }
}

/** Wert mit seinem Pfad. */
private typealias Item = Pair<QueryValue, String>

private fun items(
    op: QueryOp,
    value: QueryValue,
    path: String,
): List<Item> {
    if (op.takesList != (value is QueryValue.Many)) throw invalid(path, QueryProblem.WRONG_TYPE)
    if (value !is QueryValue.Many) return listOf(value to path)
    if (value.items.isEmpty()) throw invalid(path, QueryProblem.EMPTY)
    if (value.items.size > QueryLimits.LIST) throw invalid(path, QueryProblem.TOO_MANY)
    return value.items.mapIndexed { i, item -> item to "$path[$i]" }
}

/** Liest jeden Wert mit [read]; null heißt, er passt nicht zum Datentyp. */
private fun <T : Any> List<Item>.read(read: (QueryValue, String) -> T?): List<T> =
    map { (item, path) -> read(item, path) ?: throw invalid(path, QueryProblem.INVALID_VALUE) }.distinct()

private fun idOf(value: QueryValue): UUID? = (value as? QueryValue.Text)?.let { idOf(it.text) }

private fun textOf(
    value: QueryValue,
    path: String,
): String? = (value as? QueryValue.Text)?.let { checkedText(it.text, path) }

private inline fun String.ifBlankText(refuse: () -> Nothing): String = if (isEmptyText(this)) refuse() else this

private fun dayOf(
    value: QueryValue,
    path: String,
): QueryDay? =
    when (value) {
        is QueryValue.Text -> {
            dateOf(value.text)?.let(QueryDay::On)
        }

        is QueryValue.Today -> {
            if (value.days !in -QueryLimits.TODAY_DAYS..QueryLimits.TODAY_DAYS) throw invalid(path, QueryProblem.OUT_OF_RANGE)
            QueryDay.Today(value.days)
        }

        else -> {
            null
        }
    }

/** Tag wie am Ticket: `JJJJ-MM-TT` ab dem Jahr 1. */
private fun dateOf(text: String): LocalDate? {
    if (!DATE.matches(text)) return null
    return try {
        LocalDate.parse(text).takeIf { it.year > 0 }
    } catch (e: DateTimeParseException) {
        null
    }
}

/** Ganzzahl ohne Nachkommastelle in der Schreibweise; `1.0` ist wie sonst in der API keine. */
private fun longOf(number: BigDecimal): Long? =
    number.takeIf { it.scale() == 0 && it.unscaledValue().bitLength() < Long.SIZE_BITS }?.longValueExact()

/**
 * Zahl wie am Ticket (`workitem.internal.normalized`): höchstens [MAX_DIGITS] Stellen, davon [MAX_FRACTION_DIGITS] nach dem Komma,
 * ohne Nullen am Ende. Die Größenordnung zählt zuerst: `1e999999999` ausgeschrieben hätte eine Milliarde Ziffern.
 */
private fun normalized(number: BigDecimal): BigDecimal? {
    if (number.signum() == 0) return BigDecimal.ZERO
    val integerDigits = number.precision().toLong() - number.scale()
    if (integerDigits > MAX_DIGITS || integerDigits <= -MAX_FRACTION_DIGITS) return null
    val stripped = number.stripTrailingZeros()
    val plain = if (stripped.scale() < 0) stripped.setScale(0) else stripped
    return plain.takeIf { it.precision() <= MAX_DIGITS && it.scale() <= MAX_FRACTION_DIGITS }
}

private fun checkChange(
    change: QueryValue.Change,
    path: String,
) {
    if (change == QueryValue.Change()) throw invalid(path, QueryProblem.EMPTY)
    if (change.from != null && !isStorable(change.from)) throw invalid("$path.from", QueryProblem.OUT_OF_RANGE)
    if (change.to != null && (!isStorable(change.to) || (change.from != null && change.to <= change.from))) {
        throw invalid("$path.to", QueryProblem.OUT_OF_RANGE)
    }
}

private fun isStorable(instant: Instant) = instant >= FIRST_INSTANT && instant < END_INSTANT

private fun checkedSort(
    sort: List<QuerySort>,
    where: CheckedNode?,
): List<QuerySort> {
    if (sort.size > QueryLimits.SORTS) throw invalid("sort", QueryProblem.TOO_MANY)
    sort.forEachIndexed { i, item ->
        if (sort.take(i).any { it.field == item.field }) throw invalid("sort[$i].field", QueryProblem.DUPLICATE_SORT)
        if (item.field == QuerySortField.RELEVANCE) {
            if (sort.size > 1 || where == null || !ranks(where)) throw invalid("sort[$i].field", QueryProblem.RELEVANCE_NOT_ALLOWED)
            if (!item.descending) throw invalid("sort[$i].direction", QueryProblem.RELEVANCE_NOT_ALLOWED)
        }
    }
    return sort.toList()
}

/** Ob genau eine Bedingung `text` vorkommt und sie nur unter `and` steht; sonst gäbe es Treffer ohne oder mit mehreren Rängen. */
private fun ranks(where: CheckedNode): Boolean = countTexts(where) == 1 && isTextRequired(where)

private fun countTexts(node: CheckedNode): Int =
    when (node) {
        is CheckedNode.And -> node.children.sumOf(::countTexts)
        is CheckedNode.Or -> node.children.sumOf(::countTexts)
        is CheckedNode.Not -> countTexts(node.child)
        is CheckedNode.Condition -> if (node.dataType == QueryDataType.SEARCH) 1 else 0
    }

private fun isTextRequired(node: CheckedNode): Boolean =
    when (node) {
        is CheckedNode.And -> node.children.any(::isTextRequired)
        is CheckedNode.Or, is CheckedNode.Not -> false
        is CheckedNode.Condition -> node.dataType == QueryDataType.SEARCH
    }
