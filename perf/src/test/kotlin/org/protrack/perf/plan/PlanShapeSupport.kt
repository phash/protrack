package org.protrack.perf.plan

import org.flywaydb.core.Flyway
import org.protrack.perf.data.CopyDataGenerator
import org.protrack.perf.data.DatasetProfile
import org.protrack.perf.load.KernelOperations
import org.protrack.perf.load.LoadProfile
import org.protrack.perf.load.VirtualUser
import org.protrack.perf.load.Workload
import org.protrack.query.internal.JdbcWorkItemQueries
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.sql.DriverManager

/**
 * Plan capture for the plan shape tests (G3 plan, task 47). Own container with role `protrack`; after both datasets are generated,
 * the role gets auto_explain (every statement, ANALYZE, BUFFERS, JSON, nested statements) and `plan_cache_mode = force_generic_plan`.
 * [Session.withoutForcedGenericPlan] lifts the forced generic plan for statements that run unprepared in operation (board.load);
 * [Session.withBoardIndexProbe] additionally switches off sort and hash join for the index probe of board.load.
 * The plans are read from the container log. Test only, never in a measurement run.
 */
class PlanShapeSupport : AutoCloseable {
    private val container: PostgreSQLContainer =
        PostgreSQLContainer(
            DockerImageName.parse(System.getProperty("protrack.postgres.image") ?: error("protrack.postgres.image is not set")),
        ).withUsername(ROLE)
            .withPassword(ROLE)
            .withDatabaseName(ROLE)
            .also { it.start() }

    private val mapper = JsonMapper.builder().build()

    /** Counter of the sentinel statements over all sessions of this container. */
    private var round = 0

    /** Creates database [name], migrates it with the Flyway scripts of app and fills it with [profile] (the generator ends with ANALYZE). */
    fun generate(
        name: String,
        profile: DatasetProfile,
    ) {
        require(NAME.matches(name)) { "invalid database name: '$name'" }
        admin { it.createStatement().use { s -> s.execute("CREATE DATABASE $name") } }
        Flyway
            .configure()
            .dataSource(urlOf(name), ROLE, ROLE)
            .locations("classpath:db/migration")
            .load()
            .migrate()
        val ds = SingleConnectionDataSource(urlOf(name), ROLE, ROLE, true)
        try {
            CopyDataGenerator().generate(profile, ds)
        } finally {
            ds.destroy()
        }
    }

    /** Switches plan capture on for every later session of the role. Called after all datasets exist. */
    fun enableCapture() {
        admin { c ->
            c.createStatement().use { s ->
                s.execute("LOAD 'auto_explain'")
                listOf(
                    "session_preload_libraries = 'auto_explain'",
                    "auto_explain.log_min_duration = 0",
                    "auto_explain.log_analyze = on",
                    "auto_explain.log_buffers = on",
                    "auto_explain.log_format = json",
                    "auto_explain.log_nested_statements = on",
                    "plan_cache_mode = force_generic_plan",
                ).forEach { s.execute("ALTER ROLE $ROLE SET $it") }
            }
        }
    }

    /** One session on [name] (opened after [enableCapture]) with the real KernelOperations and the user user00000 of the hot project. */
    fun session(name: String): Session = Session(name)

    inner class Session(
        name: String,
    ) : AutoCloseable {
        private val ds = SingleConnectionDataSource(urlOf(name), ROLE, ROLE, true)
        val jdbc: JdbcClient = JdbcClient.create(ds)
        val workload = Workload(ds, LoadProfile("T", 4, 0.8, 10, 1, 1, LoadProfile.BASELINE_MIX), 1)
        val ops =
            KernelOperations(
                JdbcTemplate(ds),
                JdbcWorkItemQueries(jdbc),
                TransactionTemplate(DataSourceTransactionManager(ds)),
                workload,
            )
        val user: VirtualUser = workload.users.first().also { check(it.projectId == workload.hotProjectId) }

        /** Index names of the access tables, for Bitmap Index Scan nodes, which carry no relation name. */
        val accessIndexes: Set<String> =
            jdbc
                .sql(
                    """SELECT ic.relname FROM pg_index i JOIN pg_class ic ON ic.oid = i.indexrelid JOIN pg_class t ON t.oid = i.indrelid
                       WHERE t.relname IN (${ACCESS_TABLES.joinToString { "'$it'" }})""",
                ).query(String::class.java)
                .list()
                .filterNotNull()
                .toSet()

        /**
         * Runs [operation] between two sentinel statements and returns the plans between them whose query text carries the access
         * predicate, in order of execution. The container log arrives asynchronously; only the sentinels bound the window.
         */
        fun capture(
            expected: Int,
            operation: () -> Unit,
        ): List<JsonNode> {
            round++
            val begin = "plan-shape-begin-$round"
            val end = "plan-shape-end-$round"
            jdbc.sql("SELECT '$begin'").query(String::class.java).single()
            operation()
            jdbc.sql("SELECT '$end'").query(String::class.java).single()
            val deadline = System.nanoTime() + 15_000_000_000L
            while (true) {
                val plans = readPlans()
                val from = plans.indexOfFirst { it.path("Query Text").asText().contains("'$begin'") }
                val to = plans.indexOfFirst { it.path("Query Text").asText().contains("'$end'") }
                if (from >= 0 && to > from) {
                    val fresh = plans.subList(from + 1, to).filter { it.path("Query Text").asText().contains(PREDICATE_MARK) }
                    check(fresh.size == expected) { "expected $expected captured plans between $begin and $end, found ${fresh.size}" }
                    return fresh
                }
                check(System.nanoTime() < deadline) { "sentinels $begin and $end not found in the container log" }
                Thread.sleep(100)
            }
        }

        /**
         * Runs [body] with plan_cache_mode = auto instead of the forced generic plan of the role. An unnamed statement (pgjdbc
         * prepareThreshold 0) is planned anew on every execution and thus always gets a custom plan in mode auto.
         */
        fun <T> withoutForcedGenericPlan(body: () -> T): T {
            jdbc.sql("SET plan_cache_mode = auto").update()
            try {
                return body()
            } finally {
                jdbc.sql("RESET plan_cache_mode").update()
            }
        }

        /**
         * Runs [body] as an index probe of board.load: custom plan as in [withoutForcedGenericPlan], additionally with
         * enable_sort = off and enable_hashjoin = off, so the planner takes the index order if the plan exists at all
         * (decision E-G3-3, addendum 2026-12-13). Both settings are reset afterwards.
         */
        fun <T> withBoardIndexProbe(body: () -> T): T =
            withoutForcedGenericPlan {
                jdbc.sql("SET enable_sort = off").update()
                jdbc.sql("SET enable_hashjoin = off").update()
                try {
                    body()
                } finally {
                    jdbc.sql("RESET enable_sort").update()
                    jdbc.sql("RESET enable_hashjoin").update()
                }
            }

        override fun close() = ds.destroy()
    }

    /** All auto_explain plans in the container log so far. */
    fun readPlans(): List<JsonNode> {
        val lines = container.logs.lines()
        val plans = mutableListOf<JsonNode>()
        var i = 0
        while (i < lines.size) {
            if (lines[i].contains("LOG:  duration:") && lines[i].trimEnd().endsWith("plan:")) {
                val json = StringBuilder()
                var j = i + 1
                while (j < lines.size && lines[j].startsWith("\t")) {
                    json.append(lines[j].substring(1)).append('\n')
                    j++
                }
                // An entry that is still being written is incomplete; it is read again on the next poll.
                runCatching { mapper.readTree(json.toString()) }.getOrNull()?.let { plans.add(it) }
                i = j
            } else {
                i++
            }
        }
        return plans
    }

    override fun close() = container.stop()

    private fun admin(body: (java.sql.Connection) -> Unit) {
        DriverManager.getConnection(urlOf(ROLE), ROLE, ROLE).use(body)
    }

    private fun urlOf(name: String): String = container.jdbcUrl.replaceFirst(Regex("/[^/?]+(\\?|$)"), "/$name$1")

    companion object {
        const val ROLE = "protrack"
        private val NAME = Regex("^[a-z][a-z0-9_]{0,40}$")

        /** Part of the access predicate that no other statement of the test contains (Workload.projectsOf also reads the views). */
        const val PREDICATE_MARK = "sl.rank <= rg.clearance_rank"

        /**
         * Tables behind the access predicate (views v_identity_group_member_v1, v_project_role_grant_v1, v_project_security_level_v1).
         * `project` is missing on purpose: v_project_role_grant_v1 joins it, but the query reads it for other purposes as well, so
         * counting it here would blur the access hits. [PROJECT_TABLES] is bounded by its own check.
         */
        val ACCESS_TABLES =
            setOf(
                "group_member",
                "project_member",
                "permission_scheme_grant",
                "security_scheme_clearance",
                "security_scheme_level",
                "security_level",
            )

        /** project and its primary key index, read by v_project_role_grant_v1 (`p.id = pm.project_id`). */
        val PROJECT_TABLES = setOf("project", "project_pkey")

        /** Side tables of work_item. */
        val SIDE_TABLES = setOf("work_item_agile", "work_item_workflow", "work_item_schedule")

        /**
         * Selectivity of arch-1m on about 110 000 work items: 100 projects, hot project about 2 % of the rows (arch-1m: 20 000 of
         * 1.1 million), levels, roles and groups per project as in arch-1m (3 each), users per project as in arch-1m (2), hot editors
         * 20 % of the users, network tasks and dependencies of the hot project in the ratio of arch-1m (25 % and 37.5 %).
         */
        fun profile(hotItems: Int) =
            DatasetProfile(
                name = "plan-shape-$hotItems",
                seed = 1,
                users = 200,
                projects = 100,
                openWorkItems = 100_000,
                closedWorkItems = 10_000,
                hotProjectWorkItems = hotItems,
                hotProjectEditors = 40,
                hotProjectNetworkTasks = hotItems / 4,
                hotProjectDependencies = hotItems * 3 / 8,
            )

        /** Every node of a plan tree (Plan and all Plans below it, SubPlans and InitPlans included). */
        fun nodes(plan: JsonNode): List<JsonNode> {
            val out = mutableListOf<JsonNode>()

            fun walk(n: JsonNode) {
                out.add(n)
                n.path("Plans").forEach { walk(it) }
            }
            walk(plan.path("Plan"))
            return out
        }

        /** Shared hit blocks of the node itself, without its children (EXPLAIN counts buffers inclusively). */
        fun ownHits(node: JsonNode): Long =
            node.path("Shared Hit Blocks").asLong() - node.path("Plans").sumOf { it.path("Shared Hit Blocks").asLong() }
    }
}
