package org.protrack.perf.plan

import org.assertj.core.api.SoftAssertions.assertSoftly
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.protrack.perf.plan.PlanShapeSupport.Companion.ACCESS_TABLES
import org.protrack.perf.plan.PlanShapeSupport.Companion.PROJECT_TABLES
import org.protrack.perf.plan.PlanShapeSupport.Companion.SIDE_TABLES
import org.protrack.perf.plan.PlanShapeSupport.Companion.nodes
import org.protrack.perf.plan.PlanShapeSupport.Companion.ownHits
import tools.jackson.databind.JsonNode

/**
 * Plan shape of the heavy read paths in the generic plan (G3 plan, task 47); board.load in the custom plan, as it runs without a
 * server-side prepared statement (plan E-1a, task 57). The tests call the real methods of KernelOperations
 * (list and count through JdbcWorkItemQueries); there is no copy of the SQL. Two dataset states: hot project with 2 000 and with
 * 4 000 work items, otherwise the same selectivity as arch-1m. Binding is the plan on arch-1m (gate 2, task 47 step 5).
 *
 * Index probe for board.load: on these small datasets the planner estimates the access predicate too strictly and chooses a sort
 * instead of the index order, although the code is right. The plan shape tests of the board therefore check the plan of an index
 * probe, the custom plan with enable_sort = off and enable_hashjoin = off ([PlanShapeSupport.Session.withBoardIndexProbe]): it must
 * read work_item_agile_board_idx in output order and return the same rows as the plan the planner chooses on its own. The hard
 * expectation without probe is checked by gate 2 on arch-1m (plan E-1a, task 58 step 4; decision E-G3-3, addendum 2026-12-13).
 * All other statements, count included, are checked in the plan they run with.
 */
@Tag("integration")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReadPathPlanShapeIT {
    private lateinit var support: PlanShapeSupport

    /** Dataset state → statement name → captured plan. */
    private lateinit var plans: Map<String, Map<String, JsonNode>>
    private lateinit var accessIndexes: Set<String>

    /** Dataset state → plan of the board index probe. */
    private lateinit var boardProbes: Map<String, JsonNode>

    /** Dataset state → rows of board.load in the chosen plan and in the index probe. */
    private lateinit var boardRows: Map<String, Pair<List<Map<String, Any?>>, List<Map<String, Any?>>>>

    @BeforeAll
    fun capture() {
        support = PlanShapeSupport()
        val states = mapOf("hot 2000" to "plan_shape_2k", "hot 4000" to "plan_shape_4k")
        support.generate("plan_shape_2k", PlanShapeSupport.profile(2_000))
        support.generate("plan_shape_4k", PlanShapeSupport.profile(4_000))
        support.enableCapture()
        val probes = mutableMapOf<String, JsonNode>()
        val rows = mutableMapOf<String, Pair<List<Map<String, Any?>>, List<Map<String, Any?>>>>()
        plans =
            states.mapValues { (state, db) ->
                support.session(db).use { s ->
                    accessIndexes = s.accessIndexes
                    val list = s.capture(1) { s.ops.list(s.user) }.single()
                    // Next page as in the load: cursor of the first page, then the keyset statement (KernelOperations.list).
                    val cursor = checkNotNull(s.ops.listPage(s.user, null).next) { "$state: first page has no cursor" }
                    val listNext = s.capture(1) { s.ops.listPage(s.user, cursor) }.single()
                    val count = s.capture(1) { s.ops.count(s.user) }.single()
                    // board.load runs without a server-side prepared statement (task 57), so it gets a custom plan in operation.
                    var chosenRows: List<Map<String, Any?>> = emptyList()
                    val board = s.withoutForcedGenericPlan { s.capture(1) { chosenRows = s.ops.boardLoad(s.user) }.single() }
                    var probeRows: List<Map<String, Any?>> = emptyList()
                    probes[state] = s.withBoardIndexProbe { s.capture(1) { probeRows = s.ops.boardLoad(s.user) }.single() }
                    rows[state] = chosenRows to probeRows
                    val (ganttPlan, ganttDependencies) = s.capture(2) { s.ops.ganttLoad(s.user) }
                    val get = s.capture(1) { s.ops.get(s.user, s.workload.randomItem(s.user)) }.single()
                    mapOf(
                        "list" to list,
                        "list next" to listNext,
                        "count" to count,
                        "board" to board,
                        "gantt plan" to ganttPlan,
                        "gantt dependencies" to ganttDependencies,
                        "get" to get,
                    )
                }
            }
        boardProbes = probes
        boardRows = rows
        plans.forEach { (state, byName) -> byName.forEach { (name, plan) -> println("[plan-shape] $state $name: ${summary(plan)}") } }
        boardProbes.forEach { (state, plan) -> println("[plan-shape] $state board probe: ${summary(plan)}") }
    }

    @AfterAll
    fun stop() {
        if (::support.isInitialized) support.close()
    }

    private fun isAccessNode(n: JsonNode) =
        n.path("Relation Name").asText() in ACCESS_TABLES || n.path("Index Name").asText() in accessIndexes

    private fun accessLoops(plan: JsonNode) = nodes(plan).filter(::isAccessNode).sumOf { it.path("Actual Loops").asLong() }

    private fun accessHits(plan: JsonNode) = nodes(plan).filter(::isAccessNode).sumOf(::ownHits)

    private fun totalHits(plan: JsonNode) = plan.path("Plan").path("Shared Hit Blocks").asLong()

    private fun summary(plan: JsonNode) =
        "access loops=${accessLoops(plan)} access hits=${accessHits(plan)} total hits=${totalHits(plan)} " +
            "time=${plan.path("Plan").path("Actual Total Time").asText()} ms jit=${plan.has("JIT")} " +
            "seq scans=${nodes(plan).filter { it.path("Node Type").asText() == "Seq Scan" }.map { it.path("Relation Name").asText() }} " +
            "item rows read=${rowsRead(plan, ITEM_TABLES)} " +
            "w-wf join=${runCatching { itemWorkflowJoin(plan) }.getOrNull()?.let {
                "${it.path("Node Type").asText()} est ${it.path("Plan Rows").asText()} actual ${it.path("Actual Rows").asText()}"
            }} " +
            "nodes=${nodes(plan).map { it.path("Node Type").asText() }}"

    @Test
    fun `access predicate reads project at most as often as the access tables`() {
        assertSoftly { soft ->
            plans.forEach { (state, byName) ->
                byName.forEach { (name, plan) ->
                    val onProject = { n: JsonNode ->
                        n.path("Relation Name").asText() in PROJECT_TABLES || n.path("Index Name").asText() in PROJECT_TABLES
                    }
                    val loops = nodes(plan).filter(onProject).sumOf { it.path("Actual Loops").asLong() }
                    soft.assertThat(loops).describedAs("$state, $name: sum of loops on project").isLessThanOrEqualTo(50)
                }
            }
        }
    }

    @Test
    fun `access predicate is evaluated once per query`() {
        assertSoftly { soft ->
            plans.forEach { (state, byName) ->
                byName.forEach { (name, plan) ->
                    soft.assertThat(accessLoops(plan)).describedAs("$state, $name: sum of loops on access tables").isLessThanOrEqualTo(50)
                    if (totalHits(plan) > SMALL_QUERY_HITS) {
                        soft
                            .assertThat(accessHits(plan) * 100)
                            .describedAs("$state, $name: access hits ${accessHits(plan)} × 100 against total hits ${totalHits(plan)} × 5")
                            .isLessThanOrEqualTo(totalHits(plan) * 5)
                    } else {
                        val predicates = PREDICATES_PER_QUERY.getValue(name)
                        soft
                            .assertThat(accessHits(plan))
                            .describedAs(
                                "$state, $name: access hits of a small query (${totalHits(plan)} total hits) against " +
                                    "$SMALL_QUERY_ACCESS_HITS per predicate × $predicates",
                            ).isLessThanOrEqualTo(SMALL_QUERY_ACCESS_HITS * predicates)
                    }
                }
            }
        }
    }

    @Test
    fun `board and count of one project do not scan a whole side table`() {
        assertSoftly { soft ->
            plans.forEach { (state, byName) ->
                mapOf("board probe" to boardProbes.getValue(state), "count" to byName.getValue("count")).forEach { (name, plan) ->
                    val scanned =
                        nodes(plan)
                            .filter { it.path("Node Type").asText() == "Seq Scan" }
                            .map { it.path("Relation Name").asText() }
                    soft.assertThat(scanned).describedAs("$state, $name: Seq Scans").doesNotContainAnyElementsOf(SIDE_TABLES)
                }
            }
        }
    }

    @Test
    fun `board reads the agile index in output order without sort or gather`() {
        assertSoftly { soft ->
            boardProbes.forEach { (state, plan) ->
                val board = nodes(plan)
                soft
                    .assertThat(board.filter { it.path("Node Type").asText() == "Index Scan" }.map { it.path("Index Name").asText() })
                    .describedAs("$state, board probe: Index Scans")
                    .contains("work_item_agile_board_idx")
                soft
                    .assertThat(board.map { it.path("Node Type").asText() })
                    .describedAs("$state, board probe: node types")
                    .doesNotContainAnyElementsOf(listOf("Sort", "Incremental Sort", "Gather", "Gather Merge"))
            }
        }
    }

    @Test
    fun `board index probe returns the same rows as the chosen plan`() {
        assertSoftly { soft ->
            boardRows.forEach { (state, pair) ->
                val (chosen, probe) = pair
                soft.assertThat(chosen).describedAs("$state, board: rows of the chosen plan").isNotEmpty()
                soft.assertThat(probe).describedAs("$state, board: rows of the index probe in order").containsExactlyElementsOf(chosen)
            }
        }
    }

    @Test
    fun `count reads the workflow rows of the project by index`() {
        assertSoftly { soft ->
            plans.forEach { (state, byName) ->
                val indexes = nodes(byName.getValue("count")).map { it.path("Index Name").asText() }
                soft.assertThat(indexes).describedAs("$state, count: indexes").contains("work_item_workflow_project_idx")
                soft.assertThat(indexes).describedAs("$state, count: indexes").doesNotContain("work_item_workflow_pkey")
            }
        }
    }

    @Test
    fun `count does not spill to disk`() {
        assertSoftly { soft ->
            plans.forEach { (state, byName) ->
                nodes(byName.getValue("count")).forEach { n ->
                    val where = "$state, count, ${n.path("Node Type").asText()} ${n.path("Relation Name").asText()}"
                    soft.assertThat(n.path("Temp Read Blocks").asLong()).describedAs("$where: temp read").isZero()
                    soft.assertThat(n.path("Temp Written Blocks").asLong()).describedAs("$where: temp written").isZero()
                }
            }
        }
    }

    @Test
    fun `heavy read paths stay below the JIT threshold`() {
        assertSoftly { soft ->
            plans.forEach { (state, byName) ->
                listOf("count", "board", "gantt plan", "gantt dependencies").forEach { name ->
                    soft.assertThat(byName.getValue(name).has("JIT")).describedAs("$state, $name: JIT section").isFalse()
                }
            }
        }
    }

    /** Rows the scan nodes of [tables] read over all their loops, rows removed by filter or recheck included. */
    private fun rowsRead(
        plan: JsonNode,
        tables: Set<String>,
    ) = nodes(plan)
        .filter { it.path("Relation Name").asText() in tables }
        .sumOf {
            (
                it.path("Actual Rows").asDouble() + it.path("Rows Removed by Filter").asDouble() +
                    it.path("Rows Removed by Index Recheck").asDouble()
            ) * it.path("Actual Loops").asDouble()
        }

    /** Lowest join node whose subtree reads both work_item and work_item_workflow: the join of w and wf. */
    private fun itemWorkflowJoin(plan: JsonNode): JsonNode {
        fun relations(n: JsonNode): Set<String> = setOf(n.path("Relation Name").asText()) + n.path("Plans").flatMap { relations(it) }

        fun lowest(n: JsonNode): JsonNode? =
            n.path("Plans").firstNotNullOfOrNull { lowest(it) }
                ?: n.takeIf { it.has("Join Type") && relations(it).containsAll(ITEM_TABLES) }
        return checkNotNull(lowest(plan.path("Plan"))) { "no join of work_item and work_item_workflow in the plan" }
    }

    /**
     * First and next page of list in the generic plan (decision E-G3-11, diagnosis 59; on arch-1m only the next page showed it): w.project_id and wf.project_id were bound as two
     * parameters; the generic plan multiplied both conditions, estimated the join of w and wf at about 1 row, chose a Hash Join over
     * all workflow rows of the project plus a Sort and read up to 20 000 rows per page on arch-1m. With the join equality the
     * planner reads the project in index order and stops after the page. The test bounds the rows read from work_item and
     * work_item_workflow by [LIST_NEXT_ROWS_READ] (a few pages, far below the 2 000 or 4 000 rows of the hot project; access
     * predicate and keyset leave rows out, so not exactly one page) and asks for no plain Sort node, which only appears when the
     * whole remaining project is sorted (Incremental Sort over the index order stays allowed).
     */
    @Test
    fun `list pages read one page instead of the project`() {
        assertSoftly { soft ->
            plans.forEach { (state, byName) ->
                listOf("list", "list next").forEach { name ->
                    val plan = byName.getValue(name)
                    soft
                        .assertThat(rowsRead(plan, ITEM_TABLES))
                        .describedAs("$state, $name: rows read from work_item and work_item_workflow")
                        .isLessThanOrEqualTo(LIST_NEXT_ROWS_READ)
                    soft
                        .assertThat(nodes(plan).map { it.path("Node Type").asText() })
                        .describedAs("$state, $name: node types")
                        .doesNotContain("Sort")
                }
            }
        }
    }

    /**
     * The root cause in count and list (decision E-G3-11): with two parameters the generic plan estimates the project condition
     * twice and the join of w and wf at a handful of rows, while the hot project has 2 000 or 4 000. Bound: the estimate of the
     * join is at least a tenth of the rows it returns (count) or of the rows count returns for the same project (list, whose join
     * stops early under LIMIT, so its actual rows say nothing). A tenth leaves room for the generic estimate of the project
     * condition (average project size, about 1 100 rows here) and of the status condition.
     */
    @Test
    fun `list and count estimate the project rows once`() {
        assertSoftly { soft ->
            plans.forEach { (state, byName) ->
                val countJoin = itemWorkflowJoin(byName.getValue("count"))
                val projectRows = countJoin.path("Actual Rows").asDouble() * countJoin.path("Actual Loops").asDouble()
                // The dataset must make the project larger than the read bound of the next page, or neither test discriminates.
                soft.assertThat(projectRows).describedAs("$state, count: actual rows of the join").isGreaterThan(LIST_NEXT_ROWS_READ)
                listOf("count", "list next").forEach { name ->
                    val join = itemWorkflowJoin(byName.getValue(name))
                    soft
                        .assertThat(join.path("Plan Rows").asDouble() * 10)
                        .describedAs("$state, $name: estimate of the join of w and wf × 10 against $projectRows rows of the project")
                        .isGreaterThanOrEqualTo(projectRows)
                }
            }
        }
    }

    private companion object {
        /** Tables of the join of w and wf. */
        val ITEM_TABLES = setOf("work_item", "work_item_workflow")

        /** Rows the next page of list may read from [ITEM_TABLES]: ten pages of 51 (page size 50 plus the look-ahead row). */
        const val LIST_NEXT_ROWS_READ = 510.0

        /** Decision E-G3-8 (2026-12-11): the 5 % rule applies to queries with more than this many shared hits. */
        const val SMALL_QUERY_HITS = 1_000L

        /** Decision E-G3-8: below [SMALL_QUERY_HITS], at most this many hits on access tables per access predicate. */
        const val SMALL_QUERY_ACCESS_HITS = 60L

        /** Number of access predicates in each captured statement (the dependency query checks both items). */
        val PREDICATES_PER_QUERY =
            mapOf(
                "list" to 1L,
                "list next" to 1L,
                "count" to 1L,
                "board" to 1L,
                "gantt plan" to 1L,
                "gantt dependencies" to 2L,
                "get" to 1L,
            )
    }
}
