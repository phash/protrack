package org.protrack.perf.load

import com.zaxxer.hikari.HikariDataSource
import org.protrack.query.internal.JdbcWorkItemQueries
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import org.springframework.transaction.support.TransactionTemplate
import java.sql.Connection
import java.util.SplittableRandom
import javax.sql.DataSource

/**
 * Warm-up per connection before the measuring window (decision E-G3-9, 2026-12-11, addendum to ADR 0002): holds all [poolSize]
 * connections of the pool at once and runs every reading statement of the mix [rounds] times on each of them. PostgreSQL has then
 * settled its plan choice for these statements on every connection, as in operation with a long-lived pool (diagnosis task 44,
 * questions d and e).
 * Writing operations and the reads inside the workflow operations (`transition`, `start`) are left out, so the warm-up does not
 * change the dataset. The load reads through [JdbcWorkItemQueries], the only implementation of WorkItemQueries, so the statement
 * texts are the same.
 */
class ConnectionWarmup(
    private val dataSource: DataSource,
    private val poolSize: Int,
    private val workload: Workload,
    private val rounds: Int = ROUNDS,
) {
    init {
        require(poolSize > 0) { "pool size must be positive, was $poolSize" }
        require(rounds > 0) { "rounds must be positive, was $rounds" }
    }

    fun run() {
        val held = ArrayList<Connection>(poolSize)
        try {
            repeat(poolSize) { held += dataSource.connection }
            held.forEachIndexed { index, connection -> warm(index, connection) }
        } finally {
            held.forEach { it.close() }
        }
    }

    private fun warm(
        index: Int,
        connection: Connection,
    ) {
        val single = SingleConnectionDataSource(connection, true)
        val jdbc = JdbcClient.create(single)
        val ops =
            KernelOperations(
                JdbcTemplate(single),
                JdbcWorkItemQueries(jdbc),
                TransactionTemplate(DataSourceTransactionManager(single)),
                workload,
            )
        val users = workload.users
        repeat(rounds) { round ->
            // A copy with its own random source, so that the warm-up does not shift the random sequence of the load.
            val source = users[(index + round) % users.size]
            val user = VirtualUser(source.index, source.userId, source.projectId, SplittableRandom(SEED + index * 1_000L + round))
            ops.get(user, workload.randomItem(user))
            val first = ops.listPage(user, null)
            // A project with at most one page has no keyset page in the load either.
            first.next?.let { ops.listPage(user, it) }
            ops.count(user)
            ops.boardLoad(user)
            ops.ganttLoad(user)
        }
    }

    companion object {
        /** Executions of each statement per connection; the plan choice is settled from the tenth on (diagnosis task 44, d). */
        const val ROUNDS = 10

        private const val SEED = 20_261_211L
    }
}

/** maximum-pool-size of the Hikari pool behind [dataSource]; the measuring context checks it against the hardware profile. */
fun poolSizeOf(dataSource: DataSource): Int = dataSource.unwrap(HikariDataSource::class.java).maximumPoolSize

/** Entry for `environment` of the result file, so that runs with and without warm-up stay distinguishable. */
fun warmupEnvironment(warmedUp: Boolean): Map<String, String> =
    mapOf("connectionWarmupRounds" to if (warmedUp) ConnectionWarmup.ROUNDS.toString() else "0")
