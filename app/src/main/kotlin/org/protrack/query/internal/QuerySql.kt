package org.protrack.query.internal

import org.protrack.common.Actor
import org.protrack.common.SqlFragment
import org.protrack.query.AccessPredicate
import org.protrack.query.QueryDataType
import org.protrack.query.QueryField
import org.protrack.query.QueryField.Fixed
import org.protrack.query.QueryOp
import org.protrack.query.QueryPerson
import org.protrack.query.QuerySortField
import org.protrack.query.QueryValue
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/** Projekte, in deren Zeitzone gerade [date] ist; [projectIds] null = das Projekt der Abfrage. */
internal class LocalToday(
    val date: LocalDate,
    val projectIds: List<UUID>?,
)

/** Ab hier zählt niemand weiter; die Antwort heißt dann „mehr als“. */
internal const val COUNT_LIMIT = 10_000

/** Bis zu so vielen Treffern steht eine Bedingung `text` als Liste von IDs in der Anweisung, siehe [QuerySql]. */
internal const val FEW_HITS = 5_000

/** Spalte, nach der eine Trefferliste sortiert. Jeder Wert steht so auch im Cursor. */
internal enum class SortColumn(
    val sql: String,
    val value: SortValue,
    val canBeEmpty: Boolean = false,
) {
    NUMBER("w.number", SortValue.INTEGER),
    TITLE("lower(w.title)", SortValue.TEXT),
    PRIORITY("w.priority", SortValue.INTEGER, canBeEmpty = true),
    STATUS_CATEGORY("CASE wf.status_category WHEN 'open' THEN 0 WHEN 'in_progress' THEN 1 ELSE 2 END", SortValue.INTEGER),
    RELEVANCE("w.rank", SortValue.RANK),
    PROJECT_KEY("pr.key", SortValue.TEXT),
}

/**
 * Übersetzt geprüfte Abfragen in SQL (Spec S1-5 6.3) für den Handelnden [caller] im Geltungsbereich [projectId], null = alle
 * sichtbaren Projekte; nur dann, und dann immer, nennt [visibleProjects] sie. Feld, Vergleich und Sortierung wählen feste Stücke
 * aus; jeder Wert und jede Feld-ID ist ein Parameter.
 *
 * [fewHits] liest zu einer Bedingung `text`, genannt mit ihrem Pfad, die IDs ihrer Treffer; null = mehr als [FEW_HITS]. PostgreSQL kennt
 * ein neues oder importiertes Projekt erst nach dem nächsten ANALYZE und erwartet darin bis dahin eine Zeile. Darum steht eine Suche nur so
 * in der Anweisung, dass kein Plan sie je Ticket wiederholt: wenige Treffer als fertige Liste, viele als Unterabfrage, die einmal läuft.
 *
 * Alle Stücke meinen `w` = `v_workitem_item_v1` und `wf` = `v_workflow_item_v2` desselben Tickets.
 */
internal class QuerySql(
    private val caller: Actor,
    private val projectId: UUID?,
    private val visibleProjects: List<UUID>?,
    private val today: () -> List<LocalToday>,
    private val fewHits: (path: String, hits: SqlFragment) -> List<UUID>?,
) {
    init {
        require((projectId == null) == (visibleProjects != null)) { "Visible projects belong to queries across projects, and only there" }
    }

    /**
     * Bedingung für WHERE: der Geltungsbereich, der Baum und die Rechte, mit AND verbunden. Die Rechte lassen sich nicht weglassen;
     * der Baum steht als Ganzes in Klammern, kein `or` und kein `not` darin erreicht sie. Sie stehen am Ende, weil PostgreSQL nur
     * acht Tabellen zusammen umordnet (`join_collapse_limit`): Stünden sie vor dem Baum, läse es zu wenigen Treffern alle Tickets.
     *
     * Die Liste der sichtbaren Projekte ersetzt die Rechte nicht. Sie lässt PostgreSQL über den Index nur diese Projekte lesen; aus den
     * Rechten allein kennt es die Projekte beim Planen nicht.
     */
    fun condition(query: CheckedQuery): SqlFragment = Statement().run { fragment(where(query)) }

    /** Sortierung bis zur eindeutigen Reihenfolge; ihre Werte stehen in [page] als `s0`, `s1`, … */
    fun columns(query: CheckedQuery): List<SortColumn> = order(query).map { it.first }

    /** Eine Zeile mehr als [CheckedQuery.limit], damit der Aufrufer sieht, ob es weitergeht. `query.cursorInvalid` 400. */
    fun page(query: CheckedQuery): SqlFragment {
        val order = order(query)
        val after = SearchCursor.decode(query, projectId, order.map { it.first })
        val ranked = order.any { it.first == SortColumn.RELEVANCE }
        return Statement(ranked).run {
            val tickets = if (ranked) rankedTickets(query.where!!) else TICKETS
            fragment(
                """
                WITH page AS MATERIALIZED (
                    SELECT w.id, w.number, w.title, w.type_id, w.parent_id, w.priority, w.owner_id, wf.status_id, wf.status_category,
                           pr.key AS project_key, ${order.withIndex().joinToString { (i, by) -> "${by.first.sql} AS s$i" }}
                      FROM $tickets
                      JOIN v_project_project_v1 pr ON pr.id = w.project_id
                     WHERE ${where(query)}
                       ${if (after == null) "" else "AND (${keyset(order, after)})"}
                     ORDER BY ${orderBy(order) { _, column -> column.sql }}
                     LIMIT ${bind(query.limit + 1)}
                )
                SELECT page.*, t.name AS type_name, s.name AS status_name, u.display_name AS owner_name,
                       p.id AS parent_visible_id, p.number AS parent_number
                  FROM page
                  JOIN v_workitem_type_v2 t ON t.id = page.type_id
                  JOIN v_workflow_status_v1 s ON s.id = page.status_id
                  LEFT JOIN v_identity_user_v1 u ON u.id = page.owner_id
                  LEFT JOIN LATERAL (
                      SELECT r.id, r.number FROM v_workitem_item_v1 r WHERE r.id = page.parent_id AND ${visible("r")}
                  ) p ON true
                 ORDER BY ${orderBy(order) { i, _ -> "page.s$i" }}
                """.trimIndent(),
            )
        }
    }

    /** Zahl der Treffer ohne Cursor, höchstens [COUNT_LIMIT] + 1. */
    fun count(query: CheckedQuery): SqlFragment =
        Statement().run {
            fragment(
                """
                SELECT count(*) FROM (
                    SELECT 1
                      FROM $TICKETS
                     WHERE ${where(query)}
                     LIMIT ${COUNT_LIMIT + 1}
                ) hits
                """.trimIndent(),
            )
        }

    /**
     * Prüft die Suchtexte: eine Zeile mit einem Wahrheitswert je Bedingung `text`, wahr = kein gesuchtes Wort. Dazu die Pfade der Texte
     * in derselben Reihenfolge; null ohne solche Bedingung. Ein leeres Dokument erfüllt genau die Suchen, bei denen eine Seite von
     * `or` nur ausschließt.
     */
    fun emptyTexts(query: CheckedQuery): Pair<SqlFragment, List<String>>? {
        val texts = query.where?.let(::texts).orEmpty()
        if (texts.isEmpty()) return null
        val sql =
            Statement().run {
                val checks = texts.map { tsQuery(it).let { q -> "(numnode($q) = 0 OR CAST('' AS tsvector) @@ $q)" } }
                SqlFragment("SELECT ${checks.joinToString()}", params)
            }
        return sql to texts.map { "${it.path}.value" }
    }

    /**
     * Tokens aus Einträgen der Historie an Tickets, die der Handelnde im Geltungsbereich sieht: `id`, `name` und `display_name` des
     * Menschen, höchstens [limit]. [text] kommt im Namen des Tokens vor. IN statt EXISTS: Die Historie wird einmal gelesen, nicht je Token.
     */
    fun agents(
        text: String,
        limit: Int,
    ): SqlFragment =
        Statement().run {
            fragment(
                """
                SELECT t.id, t.name, u.display_name
                  FROM v_project_token_v1 t
                  JOIN v_identity_user_v1 u ON u.id = t.user_id
                 WHERE strpos(lower(t.name), lower(${bind(text)})) > 0
                   AND t.id IN (
                         SELECT a.token_id
                           FROM v_workitem_activity_v1 a
                           JOIN v_workitem_item_v1 w ON w.id = a.work_item_id
                          WHERE a.actor_kind = 'agent' AND ${rights()}
                       )
                 ORDER BY lower(t.name), t.id
                 LIMIT $limit
                """.trimIndent(),
            )
        }

    private fun order(query: CheckedQuery): List<Pair<SortColumn, Boolean>> {
        val wanted =
            query.sort.map { (field, descending) ->
                when (field) {
                    QuerySortField.NUMBER -> SortColumn.NUMBER
                    QuerySortField.TITLE -> SortColumn.TITLE
                    QuerySortField.PRIORITY -> SortColumn.PRIORITY
                    QuerySortField.STATUS_CATEGORY -> SortColumn.STATUS_CATEGORY
                    QuerySortField.RELEVANCE -> SortColumn.RELEVANCE
                } to descending
            }
        val unique = if (projectId == null) listOf(SortColumn.PROJECT_KEY, SortColumn.NUMBER) else listOf(SortColumn.NUMBER)
        return wanted + (unique - wanted.map { it.first }.toSet()).map { it to false }
    }

    private fun orderBy(
        order: List<Pair<SortColumn, Boolean>>,
        name: (Int, SortColumn) -> String,
    ) = order.withIndex().joinToString { (i, by) ->
        val (column, descending) = by
        name(i, column) + (if (descending) " DESC" else " ASC") + if (column.canBeEmpty) " NULLS LAST" else ""
    }

    private fun texts(node: CheckedNode): List<CheckedNode.Condition> =
        when (node) {
            is CheckedNode.And -> node.children.flatMap(::texts)
            is CheckedNode.Or -> node.children.flatMap(::texts)
            is CheckedNode.Not -> texts(node.child)
            is CheckedNode.Condition -> if (node.dataType == QueryDataType.SEARCH) listOf(node) else emptyList()
        }

    /**
     * Eine Anweisung mit ihren Parametern. [ranked] heißt: FROM nennt nur die Treffer der einzigen Bedingung `text` mit ihrem Rang, und
     * die Bedingung selbst ist damit erfüllt.
     */
    private inner class Statement(
        private val ranked: Boolean = false,
    ) {
        private val access = AccessPredicate.workItem("w", caller)
        private val values = mutableMapOf<String, Any?>()
        val params: Map<String, Any?> get() = values

        fun fragment(sql: String) = SqlFragment(sql, access.params + values)

        /** Der einzige Weg eines Werts in die Anweisung. */
        fun bind(value: Any): String = "p${values.size}".let { name -> ":$name".also { values[name] = value } }

        fun visible(alias: String) = AccessPredicate.workItem(alias, caller).sql

        private val scope by lazy { bind(projectId ?: SqlArray("uuid", visibleProjects!!)) }

        /** [column] gehört zum Projekt der Abfrage oder zu den sichtbaren Projekten. */
        private fun inScope(column: String) = if (projectId == null) "$column = ANY($scope)" else "$column = $scope"

        /** Rechte an `w` allein, ohne Abfrage. */
        fun rights() = "${inScope("w.project_id")} AND ${access.sql}"

        fun where(query: CheckedQuery): String =
            listOfNotNull(
                inScope("w.project_id"),
                query.where?.let { "(${node(it)})" },
                access.sql,
            ).joinToString("\n   AND ")

        private fun node(node: CheckedNode): String =
            when (node) {
                is CheckedNode.And -> node.children.joinToString(" AND ") { "(${node(it)})" }
                is CheckedNode.Or -> node.children.joinToString(" OR ") { "(${node(it)})" }
                is CheckedNode.Not -> not(node(node.child))
                is CheckedNode.Condition -> condition(node)
            }

        /** Genaue Umkehr: Auch wo [sql] unbekannt (NULL) ist, trifft sie. */
        private fun not(sql: String) = "($sql) IS NOT TRUE"

        private fun condition(c: CheckedNode.Condition): String =
            when (val field = c.field) {
                Fixed.PROJECT -> compare("w.project_id", c)
                Fixed.TYPE -> compare("w.type_id", c)
                Fixed.STATUS -> compare("wf.status_id", c)
                Fixed.STATUS_CATEGORY -> compare("wf.status_category", c)
                Fixed.OWNER -> compare("w.owner_id", c)
                Fixed.REPORTER -> compare("w.reporter_id", c)
                Fixed.NUMBER -> compare("w.number", c)
                Fixed.PRIORITY -> compare("w.priority", c)
                Fixed.TITLE -> matchText("w.title", c)
                Fixed.PARENT -> parent(c)
                Fixed.TEXT -> if (ranked) "w.id IS NOT NULL" else inHits(c)
                Fixed.CHANGED -> changed((c.value as CheckedValue.Change).change)
                is QueryField.Custom -> custom(field, c)
            }

        private fun compare(
            column: String,
            c: CheckedNode.Condition,
        ): String {
            val (type, values) =
                when (val value = c.value) {
                    is CheckedValue.None -> "" to emptyList()
                    is CheckedValue.Ids -> "uuid" to value.ids
                    is CheckedValue.People -> "uuid" to accounts(value)
                    is CheckedValue.Categories -> "text" to value.categories.map { it.name.lowercase() }
                    is CheckedValue.Integers -> "bigint" to value.numbers
                    else -> unexpected(c)
                }
            return when (c.op) {
                QueryOp.EQ -> "$column = ${bind(values.single())}"
                QueryOp.NE -> "$column IS DISTINCT FROM ${bind(values.single())}"
                QueryOp.IN -> "$column = ANY(${bind(SqlArray(type, values))})"
                QueryOp.NOT_IN -> not("$column = ANY(${bind(SqlArray(type, values))})")
                QueryOp.EMPTY -> "$column IS NULL"
                QueryOp.NOT_EMPTY -> "$column IS NOT NULL"
                else -> "$column ${range(c)} ${bind(values.single())}"
            }
        }

        private fun range(c: CheckedNode.Condition) =
            when (c.op) {
                QueryOp.LT -> "<"
                QueryOp.LE -> "<="
                QueryOp.GT -> ">"
                QueryOp.GE -> ">="
                else -> unexpected(c)
            }

        private fun accounts(value: CheckedValue.People) = value.people.map(::account)

        private fun account(person: QueryPerson) =
            when (person) {
                QueryPerson.Me -> checkNotNull(caller.principalId) { "The system is refused before it searches" }
                is QueryPerson.Id -> person.id
            }

        /** `strpos` statt LIKE: `%` und `_` sind gewöhnliche Zeichen. */
        private fun matchText(
            column: String,
            c: CheckedNode.Condition,
        ): String {
            val text = bind((c.value as CheckedValue.Text).text)
            return when (c.op) {
                QueryOp.EQ -> "lower($column) = lower($text)"
                QueryOp.CONTAINS -> "strpos(lower($column), lower($text)) > 0"
                else -> unexpected(c)
            }
        }

        /**
         * Ein Elternteil zählt nur, wenn der Aufrufer es sieht, sonst verriete `notEmpty` ein verborgenes Ticket. `path` besteht aus
         * Nummern und ist nur im Projekt eindeutig, darum vergleicht `under` auch das Projekt.
         */
        private fun parent(c: CheckedNode.Condition): String {
            fun root(
                column: String,
                condition: String,
            ) = "SELECT r.$column FROM v_workitem_item_v1 r WHERE r.id = $condition AND ${visible("r")}"

            fun id() = bind((c.value as CheckedValue.Ids).ids.single())
            return when (c.op) {
                QueryOp.EQ -> {
                    "w.parent_id = (${root("id", id())})"
                }

                QueryOp.UNDER -> {
                    val id = id()
                    "w.project_id = (${root("project_id", id)}) AND w.path <@ (${root("path", id)}) AND w.id <> $id"
                }

                QueryOp.EMPTY -> {
                    "NOT EXISTS (${root("id", "w.parent_id")})"
                }

                QueryOp.NOT_EMPTY -> {
                    "EXISTS (${root("id", "w.parent_id")})"
                }

                else -> {
                    unexpected(c)
                }
            }
        }

        fun tsQuery(c: CheckedNode.Condition) =
            "websearch_to_tsquery('protrack_german', ${bind(searchText((c.value as CheckedValue.Text).text))})"

        /**
         * IDs der Tickets, in denen eine Quelle den Text trifft, dazu das Ticket zu einer Eingabe wie `KEY-12`; mit [ranked] auch der
         * Rang jeder Quelle. Schon hier zählen nur Projekte der Abfrage, sonst hinge die Dauer an fremden Tickets. Tickets zu hoher
         * Stufe stehen noch darin; erst die Rechte an `w` entscheiden.
         */
        private fun hits(
            c: CheckedNode.Condition,
            ranked: Boolean,
        ): String {
            val query = tsQuery(c)

            fun source(view: String) =
                "SELECT s.work_item_id${if (ranked) ", round(CAST(ts_rank(s.document, $query) AS numeric), 6) AS rank" else ""} " +
                    "FROM $view s WHERE ${inScope("s.project_id")} AND s.document @@ $query"
            val sources = mutableListOf(source("v_workitem_search_v1"), source("v_workitem_comment_search_v1"))
            TICKET.matchEntire((c.value as CheckedValue.Text).text.trim())?.destructured?.let { (key, number) ->
                sources += "SELECT r.id${if (ranked) ", $TICKET_RANK" else ""} FROM v_workitem_item_v1 r " +
                    "JOIN v_project_project_v1 rp ON rp.id = r.project_id " +
                    "WHERE ${inScope("r.project_id")} AND rp.key = ${bind(key.uppercase())} AND r.number = ${bind(number.toLong())}"
            }
            return sources.joinToString(" UNION ALL ")
        }

        /**
         * Tickets der Treffer. ARRAY liest die Treffer genau einmal, und wegen der Umhüllung durch unnest erwartet PostgreSQL immer wenige:
         * Es sucht dann in einer Hash-Tabelle statt in der ganzen Liste. IS TRUE verhindert den Umbau in einen Join.
         */
        private fun inHits(c: CheckedNode.Condition): String {
            val few = fewHits(c.path, Statement().run { fewHitsSql(c) })
            return if (few == null) {
                "(w.id IN (SELECT unnest(ARRAY(${hits(c, ranked = false)})))) IS TRUE"
            } else {
                "w.id = ANY(${bind(SqlArray("uuid", few))})"
            }
        }

        /** MATERIALIZED, damit PostgreSQL trotz LIMIT mit allen Treffern plant und nicht den ganzen Volltext absucht. */
        private fun fewHitsSql(c: CheckedNode.Condition) =
            SqlFragment(
                "WITH hits AS MATERIALIZED (${hits(c, ranked = false)}) SELECT work_item_id FROM hits LIMIT ${FEW_HITS + 1}",
                params,
            )

        /**
         * Wie [TICKETS], aber nur die Treffer der einzigen Bedingung `text`, je Ticket einmal und mit Rang. LEFT JOIN und OFFSET 0 legen
         * die Richtung fest: von den Treffern über die ID zum Ticket. Sonst könnte PostgreSQL die Treffer je Ticket durchsuchen.
         */
        fun rankedTickets(where: CheckedNode): String {
            val hits = hits(texts(where).single(), ranked = true)
            return """
                (SELECT i.*, s.status_id, s.status_category, hit.rank
                   FROM (SELECT h.work_item_id, max(h.rank) AS rank FROM ($hits) h GROUP BY h.work_item_id) hit
                   LEFT JOIN v_workitem_item_v1 i ON i.id = hit.work_item_id
                   LEFT JOIN v_workflow_item_v2 s ON s.work_item_id = i.id
                 OFFSET 0) w
                CROSS JOIN LATERAL (SELECT w.status_id, w.status_category) wf
                """.trimIndent()
        }

        private fun changed(change: QueryValue.Change): String {
            val conditions =
                listOfNotNull(
                    "a.work_item_id = w.id",
                    change.by?.let { "a.actor_kind = ${bind(it.key)}" },
                    change.principal?.let { "a.principal_id = ${bind(account(it))}" },
                    change.token?.let { "a.token_id = ${bind(it)}" },
                    change.from?.let { "a.created_at >= ${bind(it.atOffset(ZoneOffset.UTC))}" },
                    change.to?.let { "a.created_at < ${bind(it.atOffset(ZoneOffset.UTC))}" },
                )
            return "EXISTS (SELECT 1 FROM v_workitem_activity_v1 a WHERE ${conditions.joinToString(" AND ")})"
        }

        /** Ein Wert zählt nur, solange das Feld am Typ des Tickets gebunden ist; alte Werte bleiben gespeichert, gelten aber als leer. */
        private fun custom(
            field: QueryField.Custom,
            c: CheckedNode.Condition,
        ): String {
            val bound =
                "EXISTS (SELECT 1 FROM v_workitem_field_binding_v1 b WHERE b.type_id = w.type_id AND b.field_id = ${bind(field.id)} " +
                    "AND (b.project_id IS NULL OR b.project_id = w.project_id))"

            fun given(condition: String) = "$condition AND $bound"
            return when (c.op) {
                QueryOp.EMPTY -> not(given(filled(field)))
                QueryOp.NOT_EMPTY -> given(filled(field))
                QueryOp.NE, QueryOp.NOT_IN, QueryOp.HAS_NONE -> not(given("(${positive(field, c)})"))
                else -> given("(${positive(field, c)})")
            }
        }

        private fun json(field: QueryField.Custom) = "w.custom -> ${bind("${field.id}")}"

        private fun filled(field: QueryField.Custom) = "w.custom ?? ${bind("${field.id}")}"

        /** [c] ohne die Umkehr von `ne`, `notIn` und `hasNone`. */
        private fun positive(
            field: QueryField.Custom,
            c: CheckedNode.Condition,
        ): String =
            when (val value = c.value) {
                is CheckedValue.Text -> {
                    matchText("${json(field)} #>> '{}'", c)
                }

                is CheckedValue.Flag -> {
                    equalsAny(field, listOf("${value.flag}"))
                }

                is CheckedValue.People -> {
                    equalsAny(field, accounts(value).map { "\"$it\"" })
                }

                is CheckedValue.Ids -> {
                    val ids = value.ids.map { "\"$it\"" }
                    when {
                        c.dataType != QueryDataType.MULTI_SELECT -> equalsAny(field, ids)
                        c.op == QueryOp.HAS_ALL -> contains(field, "[${ids.joinToString(",")}]")
                        ids.size == 1 -> contains(field, "[${ids.single()}]")
                        else -> "${filled(field)} AND (${json(field)}) ??| ${bind(SqlArray("text", value.ids.map { "$it" }))}"
                    }
                }

                is CheckedValue.Numbers -> {
                    if (c.op in RANGES) {
                        // Als jsonb verglichen: Kein gespeicherter Wert lässt eine Umwandlung scheitern.
                        val stored = json(field)
                        val wanted = bind(value.numbers.single().toPlainString())
                        "jsonb_typeof($stored) = 'number' AND ($stored) ${range(c)} CAST($wanted AS jsonb)"
                    } else {
                        equalsAny(field, value.numbers.map { it.toPlainString() })
                    }
                }

                is CheckedValue.Days -> {
                    days(value.days) { dates ->
                        if (c.op in RANGES) {
                            "(${json(field)} #>> '{}') COLLATE \"C\" ${range(c)} ${bind("${dates.single()}")}"
                        } else {
                            equalsAny(field, dates.map { "\"$it\"" })
                        }
                    }
                }

                else -> {
                    unexpected(c)
                }
            }

        /** Ein einzelner Wert liest den GIN-Index genau, mehrere nur die Tickets mit dem Feld. */
        private fun equalsAny(
            field: QueryField.Custom,
            values: List<String>,
        ): String =
            if (values.size == 1) {
                contains(field, values.single())
            } else {
                "${filled(field)} AND (${json(field)}) = ANY(${bind(SqlArray("jsonb", values))})"
            }

        /** [value] ist JSON aus geprüften Zahlen, Tagen, IDs und Wahrheitswerten; keiner braucht Maskierung. */
        private fun contains(
            field: QueryField.Custom,
            value: String,
        ) = "w.custom @> CAST(${bind("{\"${field.id}\":$value}")} AS jsonb)"

        /** `today` ist je Projekt ein anderer Tag; die Projekte mit demselben Tag teilen sich eine Bedingung. */
        private fun days(
            days: List<QueryDay>,
            compare: (List<LocalDate>) -> String,
        ): String {
            fun dates(today: LocalDate?) =
                days.map {
                    when (it) {
                        is QueryDay.On -> it.date
                        is QueryDay.Today -> today!!.plusDays(it.days.toLong())
                    }
                }
            if (days.none { it is QueryDay.Today }) return compare(dates(null))
            val parts =
                today().map { local ->
                    val projects = local.projectIds?.let { "w.project_id = ANY(${bind(SqlArray("uuid", it))}) AND " }.orEmpty()
                    "($projects(${compare(dates(local.date))}))"
                }
            return if (parts.isEmpty()) "FALSE" else parts.joinToString(" OR ", "(", ")")
        }

        /** Zeilen hinter [after]. Leere Werte stehen in beiden Richtungen am Ende. */
        fun keyset(
            order: List<Pair<SortColumn, Boolean>>,
            after: List<Any?>,
        ): String {
            val names = after.map { value -> value?.let(::bind) }
            val steps =
                order.indices.mapNotNull { i ->
                    val (column, descending) = order[i]
                    val name = names[i] ?: return@mapNotNull null
                    val same =
                        (0 until i).map { j ->
                            order[j].first.sql + (names[j]?.let { " = $it" } ?: " IS NULL")
                        }
                    val next = "${column.sql} ${if (descending) "<" else ">"} $name"
                    val behind = if (column.canBeEmpty) "($next OR ${column.sql} IS NULL)" else next
                    (same + behind).joinToString(" AND ", "(", ")")
                }
            return steps.joinToString(" OR ")
        }

        private fun unexpected(c: CheckedNode.Condition): Nothing = error("${c.field.key} ${c.op} ${c.value::class.simpleName}")
    }

    private companion object {
        /** Ohne Bedingung auf das Projekt von `wf`: Mit ihr könnte PostgreSQL je Ticket das ganze Projekt lesen statt einer Zeile. */
        const val TICKETS = "v_workitem_item_v1 w JOIN v_workflow_item_v2 wf ON wf.work_item_id = w.id"
        val RANGES = setOf(QueryOp.LT, QueryOp.LE, QueryOp.GT, QueryOp.GE)

        /** Eingabe wie `KEY-12`; längere Nummern gibt es nicht. */
        val TICKET = Regex("([A-Za-z][A-Za-z0-9]{1,9})-([0-9]{1,18})")

        /** Über jedem `ts_rank`; der ist höchstens 1. */
        const val TICKET_RANK = "1000.000000"
    }
}
