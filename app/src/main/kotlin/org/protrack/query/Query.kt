package org.protrack.query

import org.protrack.common.ActorKind
import org.protrack.common.idOf
import org.protrack.workflow.StatusCategory
import org.protrack.workitem.FieldType
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

/** Grenzen einer Abfrage (Spec S1-5 5.1, 5.2, 5.5). */
object QueryLimits {
    /** Knoten auf dem längsten Weg, die Bedingung am Ende mitgezählt. */
    const val DEPTH = 5
    const val CONDITIONS = 50

    /** Bedingungen `text` und `changed` zusammen; jede kostet die Datenbank eigenen Speicher. */
    const val COSTLY_CONDITIONS = 5
    const val LIST = 100

    /** In Zeichen wie `char_length` in PostgreSQL. */
    const val TEXT = 200
    const val SORTS = 3
    const val PAGE = 200
    const val DEFAULT_PAGE = 50
    const val TODAY_DAYS = 3_650

    /** Kein Cursor wird so lang: Der längste Sortierwert ist ein Titel mit 255 Zeichen. */
    const val CURSOR = 4_000
}

/**
 * Abfrage, wie der Aufrufer sie stellt. Sie ist nur gelesen: Ob Feld, Vergleich und Wert zusammenpassen, entscheidet
 * `internal.QueryRules`. [where] null = alle sichtbaren Tickets; [after] = Cursor der vorigen Seite; [count] = Zahl der Treffer ermitteln.
 */
data class WorkItemQuery(
    val where: QueryNode? = null,
    val sort: List<QuerySort> = emptyList(),
    val limit: Int = QueryLimits.DEFAULT_PAGE,
    val after: String? = null,
    val count: Boolean = false,
)

/** Knoten des Abfragebaums (Spec S1-5 5.1). */
sealed interface QueryNode {
    data class And(
        val children: List<QueryNode>,
    ) : QueryNode

    data class Or(
        val children: List<QueryNode>,
    ) : QueryNode

    data class Not(
        val child: QueryNode,
    ) : QueryNode

    data class Condition(
        val field: QueryField,
        val op: QueryOp,
        val value: QueryValue = QueryValue.None,
    ) : QueryNode
}

/** Vergleich; [key] ist der Name in JSON, [takesList] heißt: Der Wert ist eine Liste. */
enum class QueryOp(
    val key: String,
    val takesList: Boolean = false,
) {
    EQ("eq"),
    NE("ne"),
    IN("in", takesList = true),
    NOT_IN("notIn", takesList = true),
    LT("lt"),
    LE("le"),
    GT("gt"),
    GE("ge"),
    CONTAINS("contains"),
    UNDER("under"),
    MATCHES("matches"),
    HAS_ANY("hasAny", takesList = true),
    HAS_ALL("hasAll", takesList = true),
    HAS_NONE("hasNone", takesList = true),
    EMPTY("empty"),
    NOT_EMPTY("notEmpty"),
    ;

    companion object {
        private val byKey = entries.associateBy { it.key }

        fun fromKey(key: String): QueryOp? = byKey[key]
    }
}

/** Art der Werte eines Felds; [ops] sind ihre Vergleiche ohne `empty` und `notEmpty`. Die Typen freier Felder heißen wie [FieldType]. */
enum class QueryDataType(
    val key: String,
    val ops: Set<QueryOp>,
) {
    /** Projekt, Typ oder Status. */
    ID("id", setOf(QueryOp.EQ, QueryOp.NE, QueryOp.IN, QueryOp.NOT_IN)),
    TICKET("ticket", setOf(QueryOp.EQ, QueryOp.UNDER)),
    STATUS_CATEGORY("status_category", ID.ops),
    INTEGER("integer", setOf(QueryOp.EQ, QueryOp.NE, QueryOp.LT, QueryOp.LE, QueryOp.GT, QueryOp.GE, QueryOp.IN)),
    SEARCH("search", setOf(QueryOp.MATCHES)),
    CHANGES("changes", setOf(QueryOp.MATCHES)),
    TEXT("text", setOf(QueryOp.CONTAINS, QueryOp.EQ)),
    NUMBER("number", INTEGER.ops),
    DATE("date", INTEGER.ops),
    BOOLEAN("boolean", setOf(QueryOp.EQ, QueryOp.NE)),
    SELECT("select", ID.ops),
    MULTI_SELECT("multi_select", setOf(QueryOp.HAS_ANY, QueryOp.HAS_ALL, QueryOp.HAS_NONE)),
    USER("user", ID.ops),
    ;

    companion object {
        fun of(type: FieldType): QueryDataType =
            when (type) {
                FieldType.TEXT -> TEXT
                FieldType.NUMBER -> NUMBER
                FieldType.DATE -> DATE
                FieldType.BOOLEAN -> BOOLEAN
                FieldType.SELECT -> SELECT
                FieldType.MULTI_SELECT -> MULTI_SELECT
                FieldType.USER -> USER
            }
    }
}

/** Feld einer Bedingung; [key] ist sein Name in JSON. */
sealed interface QueryField {
    val key: String

    /** Festes Feld; [canBeEmpty] heißt: Es kennt auch `empty` und `notEmpty`. */
    enum class Fixed(
        override val key: String,
        val dataType: QueryDataType,
        val canBeEmpty: Boolean = false,
    ) : QueryField {
        PROJECT("project", QueryDataType.ID),
        TYPE("type", QueryDataType.ID),
        STATUS("status", QueryDataType.ID),
        STATUS_CATEGORY("statusCategory", QueryDataType.STATUS_CATEGORY),
        OWNER("owner", QueryDataType.USER, canBeEmpty = true),
        REPORTER("reporter", QueryDataType.USER),
        NUMBER("number", QueryDataType.INTEGER),
        PRIORITY("priority", QueryDataType.INTEGER, canBeEmpty = true),
        TITLE("title", QueryDataType.TEXT),
        PARENT("parent", QueryDataType.TICKET, canBeEmpty = true),
        TEXT("text", QueryDataType.SEARCH),
        CHANGED("changed", QueryDataType.CHANGES),
    }

    data class Custom(
        val id: UUID,
    ) : QueryField {
        override val key get() = "$CUSTOM_PREFIX$id"
    }

    companion object {
        private const val CUSTOM_PREFIX = "custom:"
        private val fixed = Fixed.entries.associateBy { it.key }

        /** Feld zum Namen in JSON oder null; ob es ein freies Feld gibt, ist damit nicht gesagt. */
        fun fromKey(key: String): QueryField? =
            fixed[key] ?: key.takeIf { it.startsWith(CUSTOM_PREFIX) }?.let { idOf(it.substring(CUSTOM_PREFIX.length)) }?.let(::Custom)
    }
}

/**
 * Auswahlwert zu einem Feld. [workflow] und [project] sind Namen und unterscheiden gleichnamige Status und Typen; [project] null =
 * global. [category] steht nur an einem Status, [archived] gibt es nur bei Auswahlfeldern.
 */
data class QueryOption(
    val id: UUID,
    val name: String,
    val archived: Boolean = false,
    val category: StatusCategory? = null,
    val workflow: String? = null,
    val project: String? = null,
)

/**
 * Feld, nach dem der Aufrufer filtern darf, mit seinen Vergleichen und Auswahlwerten. [name] steht nur an freien Feldern. Nur die
 * Fabriken erzeugen eines, damit [ops] immer zu [dataType] passt.
 */
class QueryFieldInfo private constructor(
    val field: QueryField,
    val name: String?,
    val dataType: QueryDataType,
    val ops: Set<QueryOp>,
    val options: List<QueryOption>,
) {
    companion object {
        private val EMPTINESS = setOf(QueryOp.EMPTY, QueryOp.NOT_EMPTY)

        /** Diese Vergleiche freier Felder nutzen keinen Index und brauchen eine auf ein Projekt eingeschränkte Menge (Konzept 4.3). */
        private val ONLY_IN_PROJECT = setOf(QueryOp.LT, QueryOp.LE, QueryOp.GT, QueryOp.GE, QueryOp.CONTAINS)

        /** [options] dienen bei Projekt, Typ und Status nur der Auswahl; geprüft wird nicht gegen sie, eine fremde ID trifft nichts. */
        fun fixed(
            field: QueryField.Fixed,
            options: List<QueryOption> = emptyList(),
        ) = QueryFieldInfo(field, null, field.dataType, field.dataType.ops + if (field.canBeEmpty) EMPTINESS else emptySet(), options)

        /**
         * Freies Feld. [inProject] heißt: Die Abfrage ist auf ein Projekt eingeschränkt; sonst fehlen Bereichsvergleiche und `contains`.
         * Bei Auswahlfeldern gelten nur Werte aus [options], auch archivierte, denn Tickets tragen sie noch.
         */
        fun custom(
            id: UUID,
            type: FieldType,
            inProject: Boolean,
            options: List<QueryOption> = emptyList(),
            name: String? = null,
        ): QueryFieldInfo {
            val dataType = QueryDataType.of(type)
            val ops = if (inProject) dataType.ops else dataType.ops - ONLY_IN_PROJECT
            return QueryFieldInfo(QueryField.Custom(id), name, dataType, ops + EMPTINESS, options)
        }
    }
}

/** Wert einer Bedingung in der Form, in der er in JSON steht; erst das Feld sagt, ob ein Text eine ID, ein Tag oder ein Text ist. */
sealed interface QueryValue {
    data object None : QueryValue

    data class Text(
        val text: String,
    ) : QueryValue

    /** Mit allen Stellen der Anfrage. */
    data class Number(
        val number: BigDecimal,
    ) : QueryValue

    data class Flag(
        val flag: Boolean,
    ) : QueryValue

    /** Heute plus [days] Tage in der Zeitzone des Projekts des Tickets. */
    data class Today(
        val days: Int,
    ) : QueryValue

    data class Many(
        val items: List<QueryValue>,
    ) : QueryValue

    /**
     * Angaben zu `changed` (Spec S1-5 5.3); alle genannten gelten für denselben Eintrag der Historie. [from] gehört zum Zeitraum, [to]
     * nicht.
     */
    data class Change(
        val by: ActorKind? = null,
        val principal: QueryPerson? = null,
        val token: UUID? = null,
        val from: Instant? = null,
        val to: Instant? = null,
    ) : QueryValue
}

/** Benutzer in einer Bedingung. */
sealed interface QueryPerson {
    /** Der Aufrufer, in JSON `me`; bei einem Agenten sein Auftraggeber (`Actor.principalId`). */
    data object Me : QueryPerson

    data class Id(
        val id: UUID,
    ) : QueryPerson

    companion object {
        fun parse(text: String): QueryPerson? = if (text == "me") Me else idOf(text)?.let(::Id)
    }
}

enum class QuerySortField(
    val key: String,
) {
    NUMBER("number"),
    TITLE("title"),
    PRIORITY("priority"),
    STATUS_CATEGORY("statusCategory"),

    /** Beste Treffer zuerst; nur absteigend, nur allein und nur mit genau einer Bedingung `text`, die nur unter `and` steht. */
    RELEVANCE("relevance"),
    ;

    companion object {
        private val byKey = entries.associateBy { it.key }

        fun fromKey(key: String): QuerySortField? = byKey[key]
    }
}

data class QuerySort(
    val field: QuerySortField,
    val descending: Boolean = field == QuerySortField.RELEVANCE,
)
