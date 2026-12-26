package org.protrack.query.internal

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.SqlFragment
import org.protrack.common.isEmptyText
import org.protrack.project.AccessTokens
import org.protrack.project.PermissionAction
import org.protrack.project.Project
import org.protrack.project.ProjectAccess
import org.protrack.project.Projects
import org.protrack.query.AgentToken
import org.protrack.query.Person
import org.protrack.query.QueryException
import org.protrack.query.QueryField.Fixed
import org.protrack.query.QueryFieldInfo
import org.protrack.query.QueryOption
import org.protrack.query.SearchCount
import org.protrack.query.SearchPage
import org.protrack.query.SearchRow
import org.protrack.query.WorkItemQuery
import org.protrack.query.WorkItemSearch
import org.protrack.query.internal.CheckedQuery.QueryRules
import org.protrack.workflow.StatusCategory
import org.protrack.workitem.Fields
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * Führt Abfragen aus (Spec S1-5 5.6, 6.3). Felder, Rechte, Zeilen und Zahl liest eine Transaktion mit einem Stand: Ein Feld, das
 * zwischendurch seinen Datentyp wechselt, passt immer noch zu seinen Werten.
 */
@Repository
class JdbcWorkItemSearch(
    private val jdbc: JdbcTemplate,
    private val access: ProjectAccess,
    private val projects: Projects,
    private val fields: Fields,
    private val tokens: AccessTokens,
    private val clock: Clock,
    private val limits: SearchLimits,
    private val slots: SearchSlots,
    transactions: PlatformTransactionManager,
) : WorkItemSearch {
    private val snapshot =
        TransactionTemplate(transactions).apply {
            isReadOnly = true
            isolationLevel = TransactionDefinition.ISOLATION_REPEATABLE_READ
        }

    override fun search(
        actor: Actor,
        projectId: UUID?,
        query: WorkItemQuery,
        onScope: ((Set<UUID>) -> Unit)?,
    ): SearchPage {
        val userId = userOf(actor)
        return reading(actor, userId, projectId, onScope) { time ->
            val checked = QueryRules.check(query, fixedFields() + customFields(projectId, time))
            val scope by lazy { scope(actor, projectId, time, onScope) }
            val visible = if (projectId == null) scope.map { it.id } else null
            val sql = QuerySql(actor, projectId, visible, today(projectId) { scope }, fewHits(time))
            refuseEmptyTexts(sql, checked, time)
            val columns = sql.columns(checked)
            val found = time.read(sql.page(checked)) { rs -> row(rs) to columns.indices.map { rs.getString("s$it") } }
            val rows = found.take(checked.limit)
            SearchPage(
                rows = rows.map { it.first },
                next = if (found.size > rows.size) SearchCursor.encode(checked, projectId, rows.last().second) else null,
                count = if (checked.count) count(time.read(sql.count(checked)) { it.getInt(1) }.single()) else null,
            )
        }
    }

    override fun fields(
        actor: Actor,
        projectId: UUID?,
        onScope: ((Set<UUID>) -> Unit)?,
    ): List<QueryFieldInfo> {
        val userId = userOf(actor)
        return reading(actor, userId, projectId, onScope) { time ->
            val scope = scope(actor, projectId, time, onScope)
            val options =
                mapOf(
                    Fixed.PROJECT to scope.map { QueryOption(it.id, it.name) },
                    Fixed.TYPE to time.read(typeOptions(scope.map { it.id }), ::typeOption),
                    Fixed.STATUS to time.read(statusOptions(scope.map { it.id }), ::statusOption),
                )
            fixedFields(options) + customFields(projectId, time)
        }
    }

    override fun people(
        actor: Actor,
        projectId: UUID?,
        text: String?,
        onScope: ((Set<UUID>) -> Unit)?,
    ): List<Person> {
        val userId = userOf(actor)
        val part = part(text)
        return reading(actor, userId, projectId, onScope) { time ->
            val sql =
                """
                SELECT u.id, u.display_name
                  FROM v_identity_user_v1 u
                 WHERE EXISTS (
                         SELECT 1
                           FROM v_identity_group_member_v1 gm
                           JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
                          WHERE gm.user_id = u.id AND rg.action = :action AND rg.project_id = ANY(:projects)
                       )
                   AND strpos(lower(u.display_name), lower(:text)) > 0
                 ORDER BY lower(u.display_name), u.id
                 LIMIT $MAX_PEOPLE
                """.trimIndent()
            val scope = scope(actor, projectId, time, onScope).map { it.id }
            val params = mapOf("action" to PermissionAction.VIEW.key, "projects" to SqlArray("uuid", scope), "text" to part)
            time.read(SqlFragment(sql, params)) { Person(it.getObject("id", UUID::class.java), it.getString("display_name")) }
        }
    }

    override fun agents(
        actor: Actor,
        projectId: UUID?,
        text: String?,
        onScope: ((Set<UUID>) -> Unit)?,
    ): List<AgentToken> {
        val userId = userOf(actor)
        val part = part(text)
        return reading(actor, userId, projectId, onScope) { time ->
            val visible = if (projectId == null) scope(actor, null, time, onScope).map { it.id } else null
            time.read(QuerySql(actor, projectId, visible, { emptyList() }, { _, _ -> null }).agents(part, MAX_PEOPLE)) {
                AgentToken(it.getObject("id", UUID::class.java), it.getString("name"), it.getString("display_name"))
            }
        }
    }

    /** Teil eines Namens, geprüft; leer = jeder Name. */
    private fun part(text: String?) = checkedText(text.orEmpty(), "text").let { if (isEmptyText(it)) "" else it.trim() }

    /** Das Konto, dessen Plätze die Suche belegt; bei einem Agenten das seines Auftraggebers. Das System hat keines und keine Rechte. */
    private fun userOf(actor: Actor): UUID = actor.principalId ?: throw QueryException("auth.forbidden", 403)

    /**
     * Liest mit einem Platz in einer eigenen Transaktion mit einem Stand und einer Zeitgrenze für alles zusammen. In einer fremden
     * Transaktion bliebe die Zeitgrenze stehen, und der Platz käme zu spät.
     */
    private fun <T : Any> reading(
        actor: Actor,
        userId: UUID,
        projectId: UUID?,
        onScope: ((Set<UUID>) -> Unit)?,
        block: (Time) -> T,
    ): T {
        require(projectId != null || onScope != null || actor.kind != ActorKind.AGENT) { "An agent needs a project or onScope" }
        check(!TransactionSynchronizationManager.isActualTransactionActive()) { "WorkItemSearch needs its own transaction" }
        return slots.use(userId, byToken = actor.kind == ActorKind.AGENT) {
            val time = Time()
            try {
                snapshot.execute {
                    time.limit()
                    if (projectId != null && !access.can(actor, projectId, PermissionAction.VIEW)) {
                        throw access.refusal(actor, projectId, PermissionAction.VIEW) ?: QueryException("project.notFound", 404)
                    }
                    block(time).also { if (actor.kind == ActorKind.AGENT) refuseEnded(actor, time) }
                }
            } catch (e: Exception) {
                if (generateSequence<Throwable>(e) { it.cause }.any { it is SQLException && it.sqlState == QUERY_CANCELED }) throw tooSlow()
                throw e
            }
        }
    }

    /**
     * Widerruf, Sperre und Grenze gelten beim Lesen, wie sie zu Beginn standen, der Ablauf aber nach der Uhr. Lief der Token dazwischen ab,
     * fehlen womöglich Treffer; der Agent hielte die Antwort für vollständig.
     */
    private fun refuseEnded(
        actor: Actor,
        time: Time,
    ) {
        time.limit()
        tokens.current(actor)
    }

    /** Restzeit einer Anfrage. PostgreSQL misst je Anweisung, darum bekommt jede nur noch den Rest. */
    private inner class Time {
        private val start = limits.nanoTime()

        /** Vor jedem Lesen aufzurufen; [statements] ist die Zahl seiner Anweisungen, die sich den Rest teilen. */
        fun limit(statements: Int = 1) {
            val left = (limits.time.toNanos() - (limits.nanoTime() - start)) / NANOS_PER_MILLI / statements
            if (left <= 0) throw tooSlow()
            jdbc.queryUnprepared(SqlFragment("SELECT set_config('statement_timeout', :left, true)", mapOf("left" to "$left"))) { _, _ -> }
        }

        fun <T> read(
            sql: SqlFragment,
            mapper: (ResultSet) -> T,
        ): List<T> {
            limit()
            return jdbc.queryUnprepared(sql) { rs, _ -> mapper(rs) }
        }
    }

    private fun tooSlow() = QueryException("query.tooSlow", 422)

    private fun refuseEmptyTexts(
        sql: QuerySql,
        query: CheckedQuery,
        time: Time,
    ) {
        val (check, paths) = sql.emptyTexts(query) ?: return
        val empty = time.read(check) { rs -> paths.indices.map { rs.getBoolean(it + 1) } }.single()
        val first = empty.indexOf(true)
        if (first >= 0) throw QueryException("query.textEmpty", 400, paths[first])
    }

    /** Das Projekt der Abfrage oder alle sichtbaren, gelesen mit demselben Stand wie die Tickets. */
    private fun scope(
        actor: Actor,
        projectId: UUID?,
        time: Time,
        onScope: ((Set<UUID>) -> Unit)?,
    ): List<Project> {
        if (projectId == null) {
            time.limit()
            return access.visibleProjects(actor).also { onScope?.invoke(it.map(Project::id).toSet()) }
        }
        // Eine Anweisung prüft, ob es das Projekt gibt, eine liest es.
        time.limit(statements = 2)
        return listOf(projects.find(projectId))
    }

    /** Je Bedingung einmal gelesen, für Zeilen und Zahl. */
    private fun fewHits(time: Time): (String, SqlFragment) -> List<UUID>? {
        val known = mutableMapOf<String, List<UUID>>()
        return { path, sql ->
            known.getOrPut(path) { time.read(sql) { it.getObject(1, UUID::class.java) } }.takeIf { it.size <= FEW_HITS }
        }
    }

    /** Erst gelesen, wenn eine Bedingung `today` nennt, und für Zeilen und Zahl derselbe Zeitpunkt. */
    private fun today(
        projectId: UUID?,
        scope: () -> List<Project>,
    ): () -> List<LocalToday> {
        val days by lazy {
            val now = clock.instant()
            scope()
                .groupBy({ LocalDate.ofInstant(now, ZoneId.of(it.timeZone)) }, { it.id })
                .map { (date, ids) -> LocalToday(date, ids.takeIf { projectId == null }) }
        }
        return { days }
    }

    private fun fixedFields(options: Map<Fixed, List<QueryOption>> = emptyMap()) =
        Fixed.entries.map { QueryFieldInfo.fixed(it, options[it].orEmpty()) }

    private fun customFields(
        projectId: UUID?,
        time: Time,
    ): List<QueryFieldInfo> {
        // Eine Anweisung für die Felder, eine für ihre Auswahl.
        time.limit(statements = 2)
        return fields.usableIn(projectId ?: NO_PROJECT, withUsage = false).map { field ->
            val options = field.options.map { QueryOption(it.id, it.name, it.archived) }
            QueryFieldInfo.custom(field.id, field.dataType, projectId != null, options, field.name)
        }
    }

    private fun count(found: Int) = SearchCount(minOf(found, COUNT_LIMIT), found > COUNT_LIMIT)

    private fun row(rs: ResultSet) =
        SearchRow(
            id = rs.getObject("id", UUID::class.java),
            projectKey = rs.getString("project_key"),
            number = rs.getLong("number"),
            title = rs.getString("title"),
            type = SearchRow.Type(rs.getObject("type_id", UUID::class.java), rs.getString("type_name")),
            parent = rs.getObject("parent_visible_id", UUID::class.java)?.let { SearchRow.Parent(it, rs.getLong("parent_number")) },
            status =
                SearchRow.Status(
                    rs.getObject("status_id", UUID::class.java),
                    rs.getString("status_name"),
                    category(rs, "status_category"),
                ),
            priority = rs.getInt("priority").takeUnless { rs.wasNull() },
            owner = rs.getObject("owner_id", UUID::class.java)?.let { Person(it, rs.getString("owner_name")) },
        )

    private fun category(
        rs: ResultSet,
        column: String,
    ) = StatusCategory.valueOf(rs.getString(column).uppercase())

    /** Globale zuerst, dann nach Projekt. */
    private fun typeOptions(projectIds: List<UUID>) =
        SqlFragment(
            """
            SELECT t.id, t.name, p.name AS project_name
              FROM v_workitem_type_v2 t
              LEFT JOIN v_project_project_v1 p ON p.id = t.project_id
             WHERE t.project_id IS NULL OR t.project_id = ANY(:projects)
             ORDER BY p.name NULLS FIRST, t.name, t.id
            """.trimIndent(),
            mapOf("projects" to SqlArray("uuid", projectIds)),
        )

    private fun typeOption(rs: ResultSet) =
        QueryOption(rs.getObject("id", UUID::class.java), rs.getString("name"), project = rs.getString("project_name"))

    /** Wie [typeOptions], darin nach Workflow und Kategorie. */
    private fun statusOptions(projectIds: List<UUID>) =
        SqlFragment(
            """
            SELECT s.id, s.name, s.category, s.definition_name, p.name AS project_name
              FROM v_workflow_status_v1 s
              LEFT JOIN v_project_project_v1 p ON p.id = s.project_id
             WHERE s.project_id IS NULL OR s.project_id = ANY(:projects)
             ORDER BY p.name NULLS FIRST, s.definition_name, s.definition_id,
                      CASE s.category WHEN 'open' THEN 0 WHEN 'in_progress' THEN 1 ELSE 2 END, s.name, s.id
            """.trimIndent(),
            mapOf("projects" to SqlArray("uuid", projectIds)),
        )

    private fun statusOption(rs: ResultSet) =
        QueryOption(
            id = rs.getObject("id", UUID::class.java),
            name = rs.getString("name"),
            category = category(rs, "category"),
            workflow = rs.getString("definition_name"),
            project = rs.getString("project_name"),
        )

    private companion object {
        const val MAX_PEOPLE = 50
        const val NANOS_PER_MILLI = 1_000_000L

        /** SQLSTATE `query_canceled`. */
        const val QUERY_CANCELED = "57014"

        /** Kein Projekt hat diese ID; [Fields.usableIn] liefert dazu nur globale Felder, anders als [Fields.global] ohne die Nutzung. */
        val NO_PROJECT = UUID(0, 0)
    }
}
