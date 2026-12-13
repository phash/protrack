package org.protrack.perf.plan

import org.assertj.core.api.SoftAssertions.assertSoftly
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.protrack.perf.plan.PlanShapeSupport.Companion.ACCESS_TABLES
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
            "seq scans=${nodes(plan).filter { it.path("Node Type").asText() == "Seq Scan" }.map { it.path("Relation Name").asText() }}"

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

    private companion object {
        /** Decision E-G3-8 (2026-12-11): the 5 % rule applies to queries with more than this many shared hits. */
        const val SMALL_QUERY_HITS = 1_000L

        /** Decision E-G3-8: below [SMALL_QUERY_HITS], at most this many hits on access tables per access predicate. */
        const val SMALL_QUERY_ACCESS_HITS = 60L

        /** Number of access predicates in each captured statement (the dependency query checks both items). */
        val PREDICATES_PER_QUERY =
            mapOf("list" to 1L, "count" to 1L, "board" to 1L, "gantt plan" to 1L, "gantt dependencies" to 2L, "get" to 1L)
    }
}
