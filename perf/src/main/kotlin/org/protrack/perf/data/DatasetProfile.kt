package org.protrack.perf.data

/** Sizes of a generated dataset. Only one million open items is fixed by the concept (5.5, 11.2); the rest is set by the plan. */
data class DatasetProfile(
    val name: String,
    val seed: Long,
    val users: Int,
    val projects: Int,
    val openWorkItems: Int,
    val closedWorkItems: Int,
    val hotProjectWorkItems: Int,
    val hotProjectEditors: Int,
    val hotProjectNetworkTasks: Int,
    val hotProjectDependencies: Int,
) {
    companion object {
        val CI_SMALL = DatasetProfile("ci-small", 1, 50, 5, 10_000, 1_000, 2_000, 10, 500, 750)
        val ARCH_1M = DatasetProfile("arch-1m", 1, 1_000, 500, 1_000_000, 100_000, 20_000, 200, 5_000, 7_500)
    }
}

interface DataGenerator {
    fun generate(
        profile: DatasetProfile,
        dataSource: javax.sql.DataSource,
    )
}
