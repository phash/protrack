package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.SqlFragment
import org.protrack.project.PermissionAction
import org.protrack.query.QueryField.Custom
import org.protrack.query.QueryField.Fixed
import org.protrack.query.internal.CheckedQuery.QueryRules
import org.protrack.query.internal.FEW_HITS
import org.protrack.query.internal.QuerySql
import org.protrack.query.internal.queryUnprepared
import org.protrack.workitem.FieldType
import org.springframework.jdbc.core.JdbcTemplate
import java.util.UUID

/**
 * Suche eines Agenten bei 100 000 Tickets (Spec S1-7 6): Die zweite Bedingung verdirbt keinen Plan. Zugesichert ist die Form, nicht die
 * Dauer. Verglichen wird mit derselben Abfrage eines Menschen; was dessen Pläne taugen, sichert [WorkItemSearchPlanShapeIT].
 */
class WorkItemSearchTokenPlanShapeIT : SearchTestBase() {
    private lateinit var anna: UUID
    private lateinit var projectIds: List<UUID>
    private lateinit var color: UUID
    private lateinit var red: UUID
    private lateinit var marker: UUID

    /** Sieht dasselbe wie `narrow`, aber als Mensch. */
    private lateinit var ben: Actor
    private lateinit var narrow: Actor
    private lateinit var wide: Actor
    private lateinit var none: Actor

    /**
     * 40 Projekte: P1 mit 40 000, P2 mit 22 000 und 38 mit je 1 000 Tickets; jedes tausendste ist selten, rot und von einem Agenten
     * geändert.
     */
    @BeforeEach
    fun tickets() {
        val role = data.role("r")
        val permissions = data.permissionScheme("s", mapOf(role to setOf(PermissionAction.VIEW)))
        val security = data.securityScheme("s", listOf("public", "secret")).id
        anna = data.user("anna")
        val group = data.group("g")
        data.groupMember(group, anna)
        val type = data.type("task")
        val (open, version) = data.workflowStatus()
        color = data.field("color", "select")
        red = data.option(color, "Rot", 0)
        data.binding(type, color)
        projectIds =
            List(40) { i ->
                val project = data.project("P${i + 1}", permissions, security)
                data.member(project.id, role, group)
                data.agentLimit(project.id)
                jdbc
                    .sql(
                        """
                        INSERT INTO work_item (id, project_id, number, type_id, title, description, path, security_level_id, custom)
                        SELECT gen_random_uuid(), :project, g, :type, 'Ticket ' || CASE WHEN g % 1000 = 0 THEN 'selten' ELSE 'normal' END,
                               CASE WHEN g % 2 = 0 THEN 'drucker ' ELSE '' END || 'wort' || g % 1000,
                               CAST(CASE WHEN g % 1000 BETWEEN 1 AND 9 THEN (g - g % 1000 + 1000) || '.' || g ELSE g::text END AS ltree), :level,
                               CASE WHEN g % 1000 = 0 THEN jsonb_build_object(CAST(:color AS text), CAST(:red AS text)) ELSE '{}' END
                          FROM generate_series(1, :tickets) g
                        """.trimIndent(),
                    ).param("project", project.id)
                    .param("type", type)
                    .param("level", project.securityLevelIds[0])
                    .param("color", "$color")
                    .param("red", "$red")
                    .param("tickets", listOf(40_000, 22_000).getOrElse(i) { 1_000 })
                    .update()
                project.id
            }
        val user = data.user("ben")
        val benGroup = data.group("ben")
        data.groupMember(benGroup, user)
        data.member(projectIds[SMALL], role, benGroup)
        ben = Actor.human(user)
        val view = setOf(PermissionAction.VIEW)
        narrow = Actor.agent(anna, data.token(anna, setOf(projectIds[SMALL]), view))
        wide = Actor.agent(anna, data.token(anna, null, view))
        none = Actor.agent(anna, data.token(anna, emptySet(), view))
        marker = data.token(anna)
        // Mehr Tokens, als für die Abfragen nötig, damit die Statistik der Tabellen etwas zu zählen hat.
        repeat(100) { data.token(user, setOf(projectIds[it % 40]), view) }
        listOf(
            "UPDATE work_item c SET parent_id = p.id FROM work_item p " +
                "WHERE nlevel(c.path) = 2 AND p.project_id = c.project_id AND p.number = c.number - c.number % 1000 + 1000",
            "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                "SELECT id, project_id, '$open', '$version' FROM work_item",
            "INSERT INTO work_item_comment (id, work_item_id, body, body_html, actor_kind, principal_id) " +
                "SELECT gen_random_uuid(), id, title, '', 'human', '$anna' FROM work_item WHERE number % 10 = 0",
            "INSERT INTO activity (id, work_item_id, actor_kind, principal_id, token_id, field, cause_kind) " +
                "SELECT gen_random_uuid(), id, k.kind, '$anna', k.token, 'title', 'direct' FROM work_item " +
                "JOIN (VALUES ('human', NULL), ('agent', CAST('$marker' AS uuid))) AS k (kind, token) ON k.kind = 'human' OR number % 1000 = 0",
            // VACUUM leert auch die Warteliste der GIN-Indizes.
            "VACUUM (ANALYZE)",
        ).forEach { jdbc.sql(it).update() }
        assertThat(jdbc.sql("SELECT count(*) FROM work_item").query(Int::class.java).single()).isEqualTo(100_000)
    }

    private val infos get() =
        Fixed.entries.map { QueryFieldInfo.fixed(it) } +
            QueryFieldInfo.custom(color, FieldType.SELECT, false, listOf(QueryOption(red, "Rot")))

    private fun queries(): Map<String, WorkItemQuery> {
        val relevance = listOf(QuerySort(QuerySortField.RELEVANCE))
        val changed = condition(Fixed.CHANGED, QueryOp.MATCHES, QueryValue.Change(by = ActorKind.AGENT))
        val root =
            jdbc
                .sql(
                    "SELECT id FROM work_item WHERE number = 1000 AND project_id = '${projectIds[SMALL]}'",
                ).query(UUID::class.java)
                .single()
        return mapOf(
            "alles" to WorkItemQuery(),
            "nach Priorität" to WorkItemQuery(sort = listOf(QuerySort(QuerySortField.PRIORITY, true))),
            "offen" to WorkItemQuery(condition(Fixed.STATUS_CATEGORY, QueryOp.EQ, text("open"))),
            "Titel" to WorkItemQuery(condition(Fixed.TITLE, QueryOp.CONTAINS, text("selten"))),
            "Text selten" to WorkItemQuery(matching("selten")),
            "Text häufig" to WorkItemQuery(matching("drucker")),
            "Text häufig, Relevanz" to WorkItemQuery(matching("drucker"), relevance),
            "durch Agenten" to WorkItemQuery(changed),
            "durch diesen Token" to
                WorkItemQuery(condition(Fixed.CHANGED, QueryOp.MATCHES, QueryValue.Change(token = marker))),
            "Farbe" to WorkItemQuery(condition(Custom(color), QueryOp.EQ, text(red))),
            "unter" to WorkItemQuery(condition(Fixed.PARENT, QueryOp.UNDER, text(root))),
            "ohne Elternteil" to WorkItemQuery(condition(Fixed.PARENT, QueryOp.EMPTY)),
            "oder" to WorkItemQuery(QueryNode.Or(listOf(matching("selten"), changed, condition(Fixed.NUMBER, QueryOp.EQ, number("5"))))),
        )
    }

    /** Pläne aller Anweisungen einer Suche, wie [WorkItemSearch] sie stellt, mit gezählten Zeilen. */
    private fun plans(
        actor: Actor,
        projectId: UUID?,
        query: WorkItemQuery,
    ): Map<String, String> {
        val plans = linkedMapOf<String, String>()
        val visible = if (projectId == null) access.visibleProjects(actor).map { it.id } else null
        val sql =
            QuerySql(actor, projectId, visible, { emptyList() }) { _, hits ->
                plans["Treffer"] = explain(hits)
                JdbcTemplate(dataSource).queryUnprepared(hits) { rs, _ -> rs.getObject(1, UUID::class.java) }.takeIf { it.size <= FEW_HITS }
            }
        val checked = QueryRules.check(query, infos)
        plans["Seite"] = explain(sql.page(checked))
        plans["Zahl"] = explain(sql.count(checked))
        return plans
    }

    private fun explain(statement: SqlFragment) =
        JdbcTemplate(dataSource)
            .queryUnprepared(SqlFragment("EXPLAIN (ANALYZE, COSTS OFF, BUFFERS OFF) ${statement.sql}", statement.params)) { rs, _ ->
                rs.getString(1)
            }.joinToString("\n")

    /**
     * Zeilen, die ein Plan je Lesen einer Tabelle mit Tickets liest und verwirft, über alle Durchläufe; ohne die Einträge eines
     * Bitmap-Index.
     */
    private fun ticketRows(plan: String): List<Double> = rowsByTable(plan).map { it.second }

    private fun rowsByTable(plan: String): List<Pair<String, Double>> {
        var loops = 0L
        var table: String? = null
        return plan.lines().mapNotNull { line ->
            if ("->" in line || "CTE" in line) table = null
            if ("Bitmap Index Scan" in line) return@mapNotNull null
            TICKET_SCAN.find(line)?.let { table = it.groupValues[1] }
            val name = table ?: return@mapNotNull null
            val node = ROWS.find(line)
            if (node != null) loops = node.groupValues[2].toLong()
            (node ?: REMOVED.find(line))?.let { name to it.groupValues[1].toDouble() * loops }
        }
    }

    /** Gelesene Zeilen je Tabelle, alle Stellen im Plan zusammen. */
    private fun readRows(plan: String) = rowsByTable(plan).groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }

    private fun isFullScan(plan: String) = "Seq Scan on work_item " in plan

    /**
     * [narrow] und [ben] sehen dasselbe, ebenso [wide] und `anna`: Wo der Mensch keinen ganzen Bestand liest, liest ihn auch der Agent
     * nicht.
     */
    @Test
    fun `an agent reads all tickets only where a person with the same view does`() {
        val person = Actor.human(anna)
        val cases =
            listOf(
                Triple(null, wide, person),
                Triple(null, narrow, ben),
                Triple(projectIds[0], wide, person),
                Triple(projectIds[SMALL], wide, person),
                Triple(projectIds[SMALL], narrow, ben),
            )
        val fullScans = mutableSetOf<String>()
        var compared = 0
        for ((name, query) in queries()) {
            for ((scope, agent, human) in cases) {
                val expected = plans(human, scope, query)
                val actual = plans(agent, scope, query)
                assertThat(actual.keys).isEqualTo(expected.keys)
                for ((part, plan) in actual) {
                    val case = "$name, $part, ${if (agent === wide) "wide" else "narrow"} in ${scope?.let(projectIds::indexOf)}"
                    assertThat(ticketRows(plan)).describedAs("$case\n$plan").isNotEmpty().allMatch { it <= TICKETS }
                    if (isFullScan(plan) && !isFullScan(expected.getValue(part))) fullScans += case
                    compared++
                }
            }
        }
        assertThat(compared).isGreaterThan(130)
        // Hier trifft fast jedes Ticket, und der Token sieht alle. Der Mensch liest sie über den Index, dabei viele zweimal, und braucht
        // länger.
        assertThat(fullScans).isSubsetOf("ohne Elternteil, Seite, wide in null")
    }

    /** Je Tabelle höchstens das Doppelte des Menschen mit derselben Sicht, dazu die Tickets eines kleinen Projekts. */
    @Test
    fun `a narrow token reads about as much of each table as a person with the same view`() {
        val excess = sortedMapOf<String, String>()
        for ((name, query) in queries()) {
            for (scope in listOf(null, projectIds[SMALL])) {
                val expected = plans(ben, scope, query)
                for ((part, plan) in plans(narrow, scope, query)) {
                    val person = readRows(expected.getValue(part))
                    for ((table, rows) in readRows(plan)) {
                        val allowed = 2 * (person[table] ?: 0.0) + SMALL_TICKETS
                        if (rows > allowed) excess["$name, $part, $table, ${if (scope == null) "alle" else "eines"}"] = "$rows > $allowed"
                    }
                }
            }
        }
        // Gemeldet, nicht hingenommen: 1 000 Tickets sind 1 % der Tabelle, und mit der zweiten Bedingung rechnet PostgreSQL das ganze Lesen des
        // Ablaufs knapp billiger als 1 000 Griffe über den Index. Beim Menschen kippt es für „nach Priorität“ ebenso.
        assertThat(excess.keys).describedAs("$excess").isSubsetOf("offen, Seite, work_item_workflow, alle")
    }

    @Test
    fun `without any project no ticket is read`() {
        for ((name, query) in queries()) {
            for ((part, plan) in plans(none, null, query)) {
                // `unter` schlägt die genannte Wurzel über ihre ID nach, bevor die Rechte sie verwerfen, wie bei Menschen.
                val looked = if (name == "unter") 1.0 else 0.0
                assertThat(ticketRows(plan)).describedAs("$name, $part\n$plan").allMatch { it <= looked }
            }
            assertThat(searchAt().search(none, null, query.copy(count = true)) {})
                .describedAs(name)
                .isEqualTo(SearchPage(emptyList(), null, SearchCount(0, false)))
        }
    }

    /** 100 Einträge von Agenten neben 100 000 von Menschen: Die Auswahl der Tokens liest nur jene, über ihren Index. */
    @Test
    fun `the choice of tokens reads the entries of agents only`() {
        for (actor in listOf(Actor.human(anna), ben, wide, narrow, none)) {
            for (scope in listOf(null, projectIds[SMALL])) {
                val visible = if (scope == null) access.visibleProjects(actor).map { it.id } else null
                val plan = explain(QuerySql(actor, scope, visible, { emptyList() }, { _, _ -> null }).agents("", 50))
                assertThat(plan).doesNotContain("Seq Scan on activity", "Seq Scan on work_item ")
                assertThat(ticketRows(plan)).describedAs(plan).allMatch { it <= 2_000 }
            }
        }
        assertThat(searchAt().agents(wide, null, null) {}.map { it.id }).containsExactly(marker)
        assertThat(searchAt().agents(none, null, null) {}).isEmpty()
    }

    private companion object {
        /** Eines der kleinen Projekte. */
        const val SMALL = 5
        const val SMALL_TICKETS = 1_000
        const val TICKETS = 100_000

        val TICKET_SCAN = Regex(" on (work_item|work_item_workflow|work_item_search|work_item_comment_search|activity)( |$)")
        val ROWS = Regex("actual .*rows=([0-9.]+) loops=([0-9]+)")
        val REMOVED = Regex("Rows Removed by .*: ([0-9.]+)")
    }
}
