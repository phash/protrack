package org.protrack.query

import org.protrack.common.UuidV7
import org.protrack.project.PermissionAction
import org.protrack.query.QueryField.Fixed
import org.protrack.testsupport.TestData
import org.protrack.workflow.StatusCategory
import org.protrack.workitem.FieldType
import org.springframework.jdbc.core.simple.JdbcClient
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.random.Random

/** Drei Kalendertage zugleich: 25.12. in Pago Pago, 26.12. in Kiew, 27.12. auf Kiritimati. */
val WORLD_NOW: Instant = Instant.parse("2026-12-26T10:30:00Z")

class WorldProject(
    val id: UUID,
    val key: String,
    val zone: ZoneId,
    val levels: List<UUID>,
)

class WorldEntry(
    val by: String,
    val principal: UUID?,
    val token: UUID?,
    val at: Instant,
)

/** Ticket, wie es in der Datenbank steht; [custom] enthält auch Werte von Feldern, die am Typ nicht gebunden sind. */
class WorldTicket(
    val id: UUID,
    val project: WorldProject,
    val number: Long,
    val rank: Int,
    val type: UUID,
    val title: String,
    val description: String?,
    val parent: WorldTicket?,
    val status: UUID,
    val category: StatusCategory,
    val owner: UUID?,
    val reporter: UUID?,
    val priority: Int?,
    val custom: Map<UUID, Any>,
    val comments: List<String>,
    val entries: List<WorldEntry>,
) {
    /** Quellen des Volltexts, je als Liste kleingeschriebener Wörter. */
    val sources = (listOf("$title ${description.orEmpty()}") + comments).map(::wordsOf)

    override fun toString() = "${project.key}-$number"
}

class WorldField(
    val id: UUID,
    val type: FieldType,
    val project: WorldProject?,
    val options: List<UUID>,
    val types: Set<UUID>,
)

internal fun wordsOf(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

/**
 * Zufällige Datenlage für die Vergleiche mit dem Modell: drei Projekte mit drei Stufen in drei Zeitzonen, fünf Nutzer mit
 * verschiedener Sicht, je Datentyp ein globales freies Feld, dazu ein Projektfeld in P1. Derselbe [seed] ergibt dieselben Tickets,
 * Werte und Abfragen; nur die IDs sind jedes Mal neu.
 */
class SearchWorld(
    private val data: TestData,
    private val jdbc: JdbcClient,
    seed: Long,
    tickets: Int = 45,
) {
    private val r = Random(seed)
    private val tag = "w${worlds++}"
    val projects: List<WorldProject>
    val users: List<UUID>
    val fields: List<WorldField>
    val types: List<UUID>
    val statuses: List<Pair<UUID, StatusCategory>>
    val tokens: List<UUID>
    val tickets = mutableListOf<WorldTicket>()

    /** Nutzer -> Projekt -> höchster sichtbarer Rang. */
    private val clearance = mutableMapOf<UUID, MutableMap<UUID, Int>>()

    init {
        val roles = List(3) { data.role("$tag-r$it") }
        val scheme = data.permissionScheme(tag, roles.associateWith { setOf(PermissionAction.VIEW) })
        val security = data.securityScheme(tag, listOf("public", "internal", "secret"), mapOf(roles[1] to 1, roles[2] to 2)).id
        projects =
            listOf("Pacific/Pago_Pago", "Europe/Kiev", "Pacific/Kiritimati").mapIndexed { i, zone ->
                val project = data.project("P${i + 1}", scheme, security, zone)
                WorldProject(project.id, "P${i + 1}", ZoneId.of(zone), project.securityLevelIds)
            }

        fun user(vararg views: Pair<Int, Int>): UUID {
            val user = data.user("$tag-u${clearance.size}")
            clearance[user] = mutableMapOf()
            views.forEachIndexed { i, (project, rank) ->
                val group = data.group("$tag-g${clearance.size}-$i")
                data.groupMember(group, user)
                data.member(projects[project].id, roles[rank], group)
                clearance.getValue(user).merge(projects[project].id, rank, ::maxOf)
            }
            return user
        }
        users =
            listOf(
                user(0 to 2, 1 to 2, 2 to 2),
                user(0 to 0, 1 to 0),
                user(0 to 1),
                user(0 to 0, 0 to 2, 2 to 0),
                user(),
            )
        tokens = List(2) { data.token(users[0]) }
        types = listOf(data.type("$tag-a"), data.type("$tag-b"), data.type("$tag-c", projectId = projects[1].id))
        val global =
            FieldType.entries.map { type ->
                val id = data.field("$tag-${type.key.replace('_', '-')}", type.key)
                val bound = listOf(types[0]) + types.drop(1).filter { r.nextBoolean() }
                bound.forEach { data.binding(it, id, projects[1].id.takeIf { _ -> it == types[2] }) }
                WorldField(id, type, null, optionsOf(id, type), bound.toSet())
            }
        val own = data.field("$tag-own", "number", projects[0].id)
        data.binding(types[0], own, projects[0].id)
        fields = global + WorldField(own, FieldType.NUMBER, projects[0], emptyList(), setOf(types[0]))
        val states = StatusCategory.entries.map { data.workflowStatus(tag, it.name.lowercase(), it.name.lowercase()) }
        statuses = states.map { it.first }.zip(StatusCategory.entries)
        repeat(tickets) { addTicket(states.first().second) }
    }

    private fun optionsOf(
        field: UUID,
        type: FieldType,
    ) = if (type == FieldType.SELECT || type == FieldType.MULTI_SELECT) List(3) { data.option(field, "Wert $it", it) } else emptyList()

    fun addTicket(
        version: UUID,
        rank: Int? = null,
    ) {
        val parent = tickets.filter { rank == null || it.rank == rank }.randomOrNull(r)?.takeIf { r.nextInt(3) > 0 }
        val project = parent?.project ?: projects.random(r)
        val level = parent?.rank ?: rank ?: r.nextInt(3)
        val type = types.filter { it != types[2] || project == projects[1] }.random(r)
        val title = List(1 + r.nextInt(3)) { word() }.joinToString(" ")
        val description = if (r.nextInt(3) == 0) null else List(1 + r.nextInt(4)) { word() }.joinToString(" ")
        val id = data.workItem(project.id, type, project.levels[level], parent?.id, title, description)
        val (status, category) = statuses.random(r)
        data.workflowRow(id, status, version)
        val custom = fields.filter { (it.project ?: project) == project && r.nextInt(3) > 0 }.associate { it.id to valueOf(it) }
        val ticket =
            WorldTicket(
                id = id,
                project = project,
                number =
                    jdbc
                        .sql("SELECT number FROM work_item WHERE id = :id")
                        .param("id", id)
                        .query(Long::class.java)
                        .single(),
                rank = level,
                type = type,
                title = title,
                description = description,
                parent = parent,
                status = status,
                category = category,
                owner = users.randomOrNull(r)?.takeIf { r.nextInt(4) > 0 },
                reporter = users.random(r).takeIf { r.nextInt(6) > 0 },
                priority = (1 + r.nextInt(5)).takeIf { r.nextInt(3) > 0 },
                custom = custom,
                comments = List(r.nextInt(3)) { List(1 + r.nextInt(3)) { word() }.joinToString(" ") },
                entries = List(r.nextInt(4)) { entry() },
            )
        jdbc
            .sql(
                "UPDATE work_item SET owner_id = CAST(:owner AS uuid), reporter_id = CAST(:reporter AS uuid), " +
                    "priority = CAST(:priority AS smallint), custom = CAST(:custom AS jsonb) WHERE id = :id",
            ).param("owner", ticket.owner)
            .param("reporter", ticket.reporter)
            .param("priority", ticket.priority)
            .param("custom", custom.entries.joinToString(",", "{", "}") { (field, value) -> "\"$field\":${json(value)}" })
            .param("id", id)
            .update()
        ticket.comments.forEach { data.comment(id, users[0], it) }
        if (r.nextInt(4) == 0) data.comment(id, users[0], null)
        ticket.entries.forEach { writeEntry(id, it) }
        tickets += ticket
    }

    private fun writeEntry(
        ticket: UUID,
        entry: WorldEntry,
    ) {
        jdbc
            .sql(
                "INSERT INTO activity (id, work_item_id, actor_kind, principal_id, token_id, created_at, field, cause_kind) " +
                    "VALUES (:id, :ticket, :kind, CAST(:principal AS uuid), CAST(:token AS uuid), :at, 'title', 'direct')",
            ).param("id", UuidV7.generate())
            .param("ticket", ticket)
            .param("kind", entry.by)
            .param("principal", entry.principal)
            .param("token", entry.token)
            .param("at", OffsetDateTime.ofInstant(entry.at, ZoneOffset.UTC))
            .update()
    }

    private fun entry(): WorldEntry {
        val by = listOf("human", "agent", "system").random(r)
        return WorldEntry(by, users.random(r).takeIf { by != "system" }, tokens.random(r).takeIf { by == "agent" }, instant())
    }

    private fun instant() = WORLD_NOW.minusSeconds(3600L * r.nextInt(6))

    private fun word() = WORDS.random(r).let { if (r.nextBoolean()) it else it.uppercase() }

    private fun number() = BigDecimal(listOf("-2", "0", "1", "1.5", "2", "10", "100000000000000", "0.000001").random(r))

    private fun day() = LocalDate.of(2026, 12, 24).plusDays(r.nextLong(6))

    private fun text() = listOf("Rot", "rot", "ROTE Grütze", "100%", "a_b", "x\"y\\z", "ÜBER").random(r)

    private fun valueOf(field: WorldField): Any =
        when (field.type) {
            FieldType.TEXT -> text()
            FieldType.NUMBER -> number()
            FieldType.DATE -> day()
            FieldType.BOOLEAN -> r.nextBoolean()
            FieldType.SELECT -> field.options.random(r)
            FieldType.MULTI_SELECT -> field.options.shuffled(r).take(1 + r.nextInt(3))
            FieldType.USER -> users.random(r)
        }

    private fun json(value: Any): String =
        when (value) {
            is BigDecimal -> value.toPlainString()
            is Boolean -> "$value"
            is List<*> -> value.joinToString(",", "[", "]") { json(it!!) }
            else -> "\"" + "$value".replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        }

    fun sees(
        user: UUID,
        ticket: WorldTicket,
    ) = ticket.rank <= (clearance.getValue(user)[ticket.project.id] ?: -1)

    fun sees(
        user: UUID,
        project: WorldProject,
    ) = project.id in clearance.getValue(user)

    /** Felder einer Abfrage im Bereich [project]; ihre Vergleiche müssen genau die aus der Tabelle der Spec sein, siehe [SPEC_FIXED]. */
    fun fieldsIn(project: WorldProject?): List<QueryFieldInfo> {
        val fixed = Fixed.entries.map { QueryFieldInfo.fixed(it) }
        fixed.forEach { check(it.ops == SPEC_FIXED.getValue(it.field as Fixed)) { "${it.field} hat ${it.ops}" } }
        val custom =
            fields.filter { it.project == null || it.project == project }.map { field ->
                val info = QueryFieldInfo.custom(field.id, field.type, project != null, field.options.map { QueryOption(it, "$it") })
                check(info.ops == specOps(field.type, project != null)) { "${field.type} hat ${info.ops}" }
                info
            }
        return fixed + custom
    }

    /** Name der Spec für [field]: ein festes Feld oder der Datentyp eines freien. */
    fun nameOf(field: QueryField): String =
        when (field) {
            is Fixed -> field.key
            is QueryField.Custom -> "custom:${fields.single { it.id == field.id }.type.key}"
        }

    /** Baum mit höchstens [depth] Ebenen. */
    fun tree(
        project: WorldProject?,
        depth: Int = 4,
    ): QueryNode = Trees(fieldsIn(project)).node(depth)

    fun sort(): List<QuerySort> =
        QuerySortField.entries
            .minus(QuerySortField.RELEVANCE)
            .shuffled(r)
            .take(r.nextInt(4))
            .map { QuerySort(it, r.nextBoolean()) }

    private inner class Trees(
        private val infos: List<QueryFieldInfo>,
    ) {
        private var costly = 0
        private var conditions = 0

        fun node(depth: Int): QueryNode {
            if (depth == 1 || conditions > 12) return condition()
            return when (r.nextInt(6)) {
                0, 1 -> QueryNode.And(List(1 + r.nextInt(3)) { node(depth - 1) })
                2, 3 -> QueryNode.Or(List(1 + r.nextInt(3)) { node(depth - 1) })
                4 -> QueryNode.Not(node(depth - 1))
                else -> condition()
            }
        }

        private fun condition(): QueryNode {
            conditions++
            val isCostly = { info: QueryFieldInfo -> info.field == Fixed.TEXT || info.field == Fixed.CHANGED }
            val info = infos.filter { costly < QueryLimits.COSTLY_CONDITIONS || !isCostly(it) }.random(r)
            if (isCostly(info)) costly++
            val op = info.ops.random(r)
            return QueryNode.Condition(info.field, op, value(info, op))
        }

        private fun value(
            info: QueryFieldInfo,
            op: QueryOp,
        ): QueryValue =
            when {
                op == QueryOp.EMPTY || op == QueryOp.NOT_EMPTY -> QueryValue.None
                op.takesList -> QueryValue.Many(List(1 + r.nextInt(3)) { single(info) })
                else -> single(info)
            }

        private fun single(info: QueryFieldInfo): QueryValue =
            when (info.dataType) {
                QueryDataType.ID -> id(idsOf(info.field as Fixed).random(r))
                QueryDataType.TICKET -> id(tickets.random(r).let { it.parent ?: it }.id)
                QueryDataType.STATUS_CATEGORY -> QueryValue.Text(listOf("open", "in_progress", "done").random(r))
                QueryDataType.INTEGER -> QueryValue.Number(BigDecimal(r.nextInt(-1, 9)))
                QueryDataType.NUMBER -> QueryValue.Number(number())
                QueryDataType.DATE -> if (r.nextBoolean()) QueryValue.Today(r.nextInt(-2, 3)) else QueryValue.Text("${day()}")
                QueryDataType.BOOLEAN -> QueryValue.Flag(r.nextBoolean())
                QueryDataType.SELECT, QueryDataType.MULTI_SELECT -> id(info.options.random(r).id)
                QueryDataType.USER -> person()
                QueryDataType.TEXT -> QueryValue.Text(if (info.field == Fixed.TITLE) partOfTitle() else partOf(text()))
                QueryDataType.SEARCH -> QueryValue.Text(searchText())
                QueryDataType.CHANGES -> change()
            }

        private fun idsOf(field: Fixed): List<UUID> =
            when (field) {
                Fixed.PROJECT -> projects.map { it.id }
                Fixed.TYPE -> types
                else -> statuses.map { it.first }
            } + UUID.randomUUID()

        private fun id(id: UUID) = QueryValue.Text("$id")

        private fun person() = if (r.nextInt(3) == 0) QueryValue.Text("me") else id((users + UUID.randomUUID()).random(r))

        private fun partOfTitle() = tickets.random(r).title.let { if (r.nextInt(3) == 0) it.lowercase() else partOf(it) }

        private fun partOf(text: String): String {
            val from = r.nextInt(text.length)
            return text
                .substring(
                    from,
                    r.nextInt(from, text.length) + 1,
                ).ifBlank { "%" }
                .let { if (r.nextBoolean()) it else it.uppercase() }
        }

        private fun searchText(): String {
            if (r.nextInt(6) ==
                0
            ) {
                return tickets.random(r).let { "${it.project.key}-${it.number}" }.let { if (r.nextBoolean()) it else it.lowercase() }
            }
            return List(1 + r.nextInt(2)) {
                val wanted = List(1 + r.nextInt(2)) { if (r.nextInt(3) == 0) "\"${word()} ${word()}\"" else word() }
                (wanted + List(r.nextInt(2)) { "-${word()}" }).shuffled(r).joinToString(" ")
            }.joinToString(" or ")
        }

        private fun change(): QueryValue {
            val from = instant().takeIf { r.nextInt(3) == 0 }
            val change =
                QueryValue.Change(
                    by =
                        org.protrack.common.ActorKind.entries
                            .random(r)
                            .takeIf { r.nextBoolean() },
                    principal = (if (r.nextBoolean()) QueryPerson.Me else QueryPerson.Id(users.random(r))).takeIf { r.nextInt(3) == 0 },
                    token = tokens.random(r).takeIf { r.nextInt(4) == 0 },
                    from = from,
                    to = (from ?: instant()).plusSeconds(3600L * (1 + r.nextInt(3))).takeIf { r.nextInt(3) == 0 },
                )
            return if (change == QueryValue.Change()) change.copy(from = instant()) else change
        }
    }

    companion object {
        private var worlds = 0

        private val CHOICE = setOf(QueryOp.EQ, QueryOp.NE, QueryOp.IN, QueryOp.NOT_IN)
        private val RANGE = setOf(QueryOp.LT, QueryOp.LE, QueryOp.GT, QueryOp.GE)
        private val EMPTINESS = setOf(QueryOp.EMPTY, QueryOp.NOT_EMPTY)
        private val ORDERED = setOf(QueryOp.EQ, QueryOp.NE, QueryOp.IN) + RANGE

        /** Vergleiche je festem Feld, abgeschrieben aus Spec S1-5 5.2. */
        val SPEC_FIXED: Map<Fixed, Set<QueryOp>> =
            mapOf(
                Fixed.PROJECT to CHOICE,
                Fixed.TYPE to CHOICE,
                Fixed.STATUS to CHOICE,
                Fixed.OWNER to CHOICE + EMPTINESS,
                Fixed.REPORTER to CHOICE,
                Fixed.STATUS_CATEGORY to CHOICE,
                Fixed.NUMBER to ORDERED,
                Fixed.PRIORITY to ORDERED + EMPTINESS,
                Fixed.TITLE to setOf(QueryOp.CONTAINS, QueryOp.EQ),
                Fixed.PARENT to setOf(QueryOp.EQ, QueryOp.UNDER) + EMPTINESS,
                Fixed.TEXT to setOf(QueryOp.MATCHES),
                Fixed.CHANGED to setOf(QueryOp.MATCHES),
            )

        /** Vergleiche freier Felder aus Spec S1-5 5.2; Bereiche und `contains` nur im Projekt. */
        fun specOps(
            type: FieldType,
            inProject: Boolean,
        ): Set<QueryOp> =
            when (type) {
                FieldType.TEXT -> setOf(QueryOp.EQ, QueryOp.CONTAINS)
                FieldType.BOOLEAN -> setOf(QueryOp.EQ, QueryOp.NE)
                FieldType.SELECT, FieldType.USER -> CHOICE
                FieldType.MULTI_SELECT -> setOf(QueryOp.HAS_ANY, QueryOp.HAS_ALL, QueryOp.HAS_NONE)
                FieldType.NUMBER, FieldType.DATE -> ORDERED
            }.minus(if (inProject) emptySet() else RANGE + QueryOp.CONTAINS) + EMPTINESS

        /** Jedes Paar aus Feld und Vergleich, das eine Abfrage im Projekt nennen darf. */
        val SPEC_PAIRS: Set<Pair<String, QueryOp>> =
            (
                SPEC_FIXED.map { (field, ops) -> field.key to ops } +
                    FieldType.entries.map { "custom:${it.key}" to specOps(it, inProject = true) }
            ).flatMap { (name, ops) -> ops.map { name to it } }.toSet()

        /** Keine zwei haben denselben Wortstamm. */
        private val WORDS = listOf("alpha", "bravo", "delta", "echo", "golf", "hotel", "kilo", "übung", "100%")
    }
}

/** Spec S1-5 5.1 bis 5.5 noch einmal, so einfach wie möglich und ohne Datenbank. */
class SearchModel(
    private val world: SearchWorld,
    private val titleOrder: Map<String, Int>,
) {
    fun search(
        user: UUID,
        project: WorldProject?,
        where: QueryNode?,
        sort: List<QuerySort> = emptyList(),
    ): List<WorldTicket> =
        world.tickets
            .filter { world.sees(user, it) && (project == null || it.project == project) && (where == null || matches(where, it, user)) }
            .sortedWith(order(sort))

    private fun order(sort: List<QuerySort>): Comparator<WorldTicket> {
        val wanted =
            sort.map { (field, descending) ->
                val key: (WorldTicket) -> Long? = {
                    when (field) {
                        QuerySortField.NUMBER -> it.number
                        QuerySortField.TITLE -> titleOrder.getValue(it.title.lowercase()).toLong()
                        QuerySortField.PRIORITY -> it.priority?.toLong()
                        QuerySortField.STATUS_CATEGORY -> it.category.ordinal.toLong()
                        QuerySortField.RELEVANCE -> error("not in the model")
                    }
                }
                compareBy(nullsLast(if (descending) reverseOrder<Long>() else naturalOrder()), key)
            }
        return (wanted + compareBy<WorldTicket> { it.project.key } + compareBy { it.number }).reduce { a, b -> a.then(b) }
    }

    fun matches(
        node: QueryNode,
        t: WorldTicket,
        user: UUID,
    ): Boolean =
        when (node) {
            is QueryNode.And -> node.children.all { matches(it, t, user) }
            is QueryNode.Or -> node.children.any { matches(it, t, user) }
            is QueryNode.Not -> !matches(node.child, t, user)
            is QueryNode.Condition -> condition(node, t, user)
        }

    private fun condition(
        c: QueryNode.Condition,
        t: WorldTicket,
        user: UUID,
    ): Boolean {
        val operands = (c.value as? QueryValue.Many)?.items ?: listOf(c.value)

        fun person(value: QueryValue) = (value as QueryValue.Text).text.let { if (it == "me") user else UUID.fromString(it) }

        fun id(value: QueryValue) = UUID.fromString((value as QueryValue.Text).text)

        fun <T : Comparable<T>> compare(
            actual: T?,
            read: (QueryValue) -> T,
        ): Boolean {
            val values = if (c.value == QueryValue.None) emptyList() else operands.map(read)
            return when (c.op) {
                QueryOp.EQ, QueryOp.IN -> actual != null && values.any { it.compareTo(actual) == 0 }
                QueryOp.NE, QueryOp.NOT_IN -> actual == null || values.none { it.compareTo(actual) == 0 }
                QueryOp.LT -> actual != null && actual < values.single()
                QueryOp.LE -> actual != null && actual <= values.single()
                QueryOp.GT -> actual != null && actual > values.single()
                QueryOp.GE -> actual != null && actual >= values.single()
                QueryOp.EMPTY -> actual == null
                QueryOp.NOT_EMPTY -> actual != null
                else -> error("${c.op}")
            }
        }

        fun text(actual: String?): Boolean {
            if (c.value == QueryValue.None) return (actual == null) == (c.op == QueryOp.EMPTY)
            val wanted = (c.value as QueryValue.Text).text.lowercase()
            return actual != null && if (c.op == QueryOp.EQ) actual.lowercase() == wanted else wanted in actual.lowercase()
        }
        return when (val field = c.field) {
            Fixed.PROJECT -> {
                compare(t.project.id, ::id)
            }

            Fixed.TYPE -> {
                compare(t.type, ::id)
            }

            Fixed.STATUS -> {
                compare(t.status, ::id)
            }

            Fixed.STATUS_CATEGORY -> {
                compare(t.category.name.lowercase()) { (it as QueryValue.Text).text }
            }

            Fixed.OWNER -> {
                compare(t.owner, ::person)
            }

            Fixed.REPORTER -> {
                compare(t.reporter, ::person)
            }

            Fixed.NUMBER -> {
                compare(t.number) { (it as QueryValue.Number).number.toLong() }
            }

            Fixed.PRIORITY -> {
                compare(t.priority?.toLong()) { (it as QueryValue.Number).number.toLong() }
            }

            Fixed.TITLE -> {
                text(t.title)
            }

            Fixed.PARENT -> {
                if (c.op == QueryOp.UNDER) {
                    val root = world.tickets.single { it.id == id(c.value) }
                    world.sees(user, root) && generateSequence(t.parent) { it.parent }.any { it === root }
                } else {
                    compare(t.parent?.id, ::id)
                }
            }

            Fixed.TEXT -> {
                search((c.value as QueryValue.Text).text, t)
            }

            Fixed.CHANGED -> {
                (c.value as QueryValue.Change).let { change -> t.entries.any { matches(change, it, user) } }
            }

            is QueryField.Custom -> {
                val definition = world.fields.single { it.id == field.id }
                val value = t.custom[field.id].takeIf { t.type in definition.types }
                when (definition.type) {
                    FieldType.TEXT -> {
                        text(value as String?)
                    }

                    FieldType.NUMBER -> {
                        compare(value as BigDecimal?) { (it as QueryValue.Number).number }
                    }

                    FieldType.DATE -> {
                        compare(value as LocalDate?) { day(it, t) }
                    }

                    FieldType.BOOLEAN -> {
                        compare(value as Boolean?) { (it as QueryValue.Flag).flag }
                    }

                    FieldType.SELECT -> {
                        compare(value as UUID?, ::id)
                    }

                    FieldType.USER -> {
                        compare(value as UUID?, ::person)
                    }

                    FieldType.MULTI_SELECT -> {
                        val actual = (value as List<*>?).orEmpty()
                        when (c.op) {
                            QueryOp.HAS_ANY -> operands.any { id(it) in actual }
                            QueryOp.HAS_ALL -> operands.all { id(it) in actual }
                            QueryOp.HAS_NONE -> operands.none { id(it) in actual }
                            QueryOp.EMPTY -> actual.isEmpty()
                            else -> actual.isNotEmpty()
                        }
                    }
                }
            }
        }
    }

    private fun day(
        value: QueryValue,
        t: WorldTicket,
    ): LocalDate =
        when (value) {
            is QueryValue.Today -> LocalDate.ofInstant(WORLD_NOW, t.project.zone).plusDays(value.days.toLong())
            else -> LocalDate.parse((value as QueryValue.Text).text)
        }

    private fun matches(
        change: QueryValue.Change,
        entry: WorldEntry,
        user: UUID,
    ): Boolean {
        val principal = change.principal?.let { if (it is QueryPerson.Id) it.id else user }
        return (change.by == null || change.by.key == entry.by) &&
            (principal == null || principal == entry.principal) &&
            (change.token == null || change.token == entry.token) &&
            (change.from == null || entry.at >= change.from) &&
            (change.to == null || entry.at < change.to)
    }

    private fun search(
        text: String,
        t: WorldTicket,
    ): Boolean {
        if (text.equals("$t", ignoreCase = true)) return true
        return t.sources.any { words ->
            text.split(" or ").any { side ->
                Regex("-?(\"[^\"]*\"|\\S+)").findAll(side).all { part ->
                    val phrase = wordsOf(part.value)
                    words.windowed(phrase.size).any { it == phrase } != part.value.startsWith("-")
                }
            }
        }
    }
}
