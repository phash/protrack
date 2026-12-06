package org.protrack.perf.load

import org.protrack.perf.result.LatencyRecorder
import org.protrack.perf.result.OperationStats
import java.sql.Connection
import java.time.Duration
import java.time.Instant
import javax.sql.DataSource

/**
 * Samples row lock waits on its own connection every [intervalMs]. When a pair (pid, waitstart) disappears, its wait time is
 * "last seen − waitstart" and counts as one sample. Waits below the interval stay invisible. Without any wait, stats() reports
 * exactly one sample of 0 ms, because a measurement result needs at least one sample. Both rules are stated in ADR 0002.
 */
class LockWaitSampler(
    private val dataSource: DataSource,
    private val intervalMs: Long = 10,
) : AutoCloseable {
    private val waits = ArrayList<Long>()
    private val open = HashMap<Pair<Int, Instant>, Instant>()

    @Volatile private var running = false
    private var thread: Thread? = null
    private var connection: Connection? = null

    fun start() {
        check(thread == null) { "lock wait sampler already started" }
        val c = dataSource.connection.also { it.autoCommit = true }
        connection = c
        running = true
        thread =
            Thread.ofPlatform().daemon().name("perf-lock-wait").start {
                c.prepareStatement("SELECT pid, waitstart FROM pg_locks WHERE NOT granted AND waitstart IS NOT NULL").use { st ->
                    while (running) {
                        val seen = HashSet<Pair<Int, Instant>>()
                        try {
                            st.executeQuery().use { rs ->
                                while (rs.next()) seen += rs.getInt(1) to rs.getObject(2, java.time.OffsetDateTime::class.java).toInstant()
                            }
                        } catch (e: java.sql.SQLException) {
                            if (running) System.err.println("perf: lock wait sampling failed: $e")
                            break
                        }
                        val now = Instant.now()
                        synchronized(this) {
                            val gone = open.keys - seen
                            gone.forEach { key -> waits += Duration.between(key.second, open.remove(key)).toNanos().coerceAtLeast(0) }
                            seen.forEach { open[it] = now }
                        }
                        Thread.sleep(intervalMs)
                    }
                }
            }
    }

    /** Name "db.lock_wait". */
    fun stats(): OperationStats {
        val recorder = LatencyRecorder("db.lock_wait")
        synchronized(this) {
            if (waits.isEmpty()) recorder.record(0) else waits.forEach(recorder::record)
        }
        return recorder.stats()
    }

    override fun close() {
        running = false
        thread?.join(5_000)
        connection?.close()
    }
}
