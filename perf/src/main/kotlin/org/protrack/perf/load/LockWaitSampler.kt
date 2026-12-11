package org.protrack.perf.load

import com.zaxxer.hikari.HikariDataSource
import org.protrack.perf.result.LatencyRecorder
import org.protrack.perf.result.OperationStats
import java.io.BufferedWriter
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.sql.Connection
import java.sql.DriverManager
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Properties
import javax.sql.DataSource

/**
 * Samples row lock waits on its own connection every [intervalMs]. The connection is opened with the URL and credentials of the
 * Hikari pool behind [dataSource] but outside that pool (application_name protrack-perf-lock-wait), so the sampler never takes a
 * pool connection away from the virtual users (decision of 2026-12-07). When a pair (pid, waitstart) disappears, its wait time is
 * "last seen − waitstart" and counts as one sample. Waits below the interval stay invisible. Without any wait, stats() reports
 * exactly one sample of 0 ms, because a measurement result needs at least one sample. Both rules are stated in ADR 0002.
 *
 * Diagnosis mode (G3 plan, task 43; off by default, off in formal runs): with [diagnosis] set, the sampler also reads lock type,
 * relation, mode, the waiting query and the queries of pg_blocking_pids, and writes one tab-separated line per sample to that file
 * (created new, never overwritten). The samples and therefore db.lock_wait stay the same as without the mode.
 */
class LockWaitSampler(
    private val dataSource: DataSource,
    private val intervalMs: Long = 10,
    private val diagnosis: Path? = null,
) : AutoCloseable {
    private val waits = ArrayList<Long>()
    private val open = HashMap<Pair<Int, Instant>, Instant>()
    private val details = HashMap<Pair<Int, Instant>, LockDetail>()
    private var writer: BufferedWriter? = null

    @Volatile private var running = false
    private var thread: Thread? = null
    private var connection: Connection? = null

    fun start() {
        check(thread == null) { "lock wait sampler already started" }
        diagnosisWriter()
        val c = openOutsidePool().also { it.autoCommit = true }
        connection = c
        running = true
        thread =
            Thread.ofPlatform().daemon().name("perf-lock-wait").start {
                c.prepareStatement(if (diagnosis == null) WAITS else WAITS_WITH_DETAILS).use { st ->
                    while (running) {
                        val seen = ArrayList<LockObservation>()
                        try {
                            st.executeQuery().use { rs ->
                                while (rs.next()) {
                                    val detail =
                                        if (diagnosis == null) {
                                            null
                                        } else {
                                            LockDetail(
                                                locktype = rs.getString("locktype"),
                                                relation = rs.getString("relation"),
                                                mode = rs.getString("mode"),
                                                waiterRelations = rs.getString("waiter_relations"),
                                                waitingQuery = rs.getString("waiting_query"),
                                                blocking = rs.getString("blocking"),
                                            )
                                        }
                                    seen += LockObservation(rs.getInt(1), rs.getObject(2, OffsetDateTime::class.java).toInstant(), detail)
                                }
                            }
                        } catch (e: java.sql.SQLException) {
                            if (running) System.err.println("perf: lock wait sampling failed: $e")
                            break
                        }
                        observe(seen, Instant.now())
                        Thread.sleep(intervalMs)
                    }
                }
            }
    }

    /**
     * One sampling step: a pair (pid, waitstart) that is no longer [observed] ends its wait at the time it was last seen. In the
     * diagnosis mode the details of its first sighting go to the diagnosis file, one line per sample; the samples stay the same.
     */
    internal fun observe(
        observed: List<LockObservation>,
        now: Instant,
    ) {
        val seen = observed.associateBy { it.pid to it.waitstart }
        synchronized(this) {
            val gone = open.keys - seen.keys
            gone.forEach { key ->
                val lastSeen = checkNotNull(open.remove(key))
                val wait = Duration.between(key.second, lastSeen).toNanos().coerceAtLeast(0)
                waits += wait
                details.remove(key)?.let { writeDiagnosis(lastSeen, key, wait, it) }
            }
            seen.forEach { (key, observation) ->
                open[key] = now
                if (diagnosis != null && observation.detail != null) details.putIfAbsent(key, observation.detail)
            }
        }
    }

    /** Wait times in nanoseconds, in the order in which the waits ended. */
    internal fun samples(): List<Long> = synchronized(this) { waits.toList() }

    private fun diagnosisWriter(): BufferedWriter? {
        if (diagnosis == null) return null
        return writer ?: Files
            .newBufferedWriter(diagnosis, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
            .also {
                it.write(DIAGNOSIS_HEADER.joinToString("\t"))
                it.newLine()
                it.flush()
                writer = it
            }
    }

    private fun writeDiagnosis(
        endedAt: Instant,
        key: Pair<Int, Instant>,
        waitNanos: Long,
        detail: LockDetail,
    ) {
        val out = checkNotNull(diagnosisWriter())
        val fields =
            listOf(
                endedAt.toString(),
                key.first.toString(),
                key.second.toString(),
                "%.3f".format(java.util.Locale.ROOT, waitNanos / 1e6),
                detail.locktype,
                detail.relation,
                detail.mode,
                detail.waiterRelations,
                detail.waitingQuery,
                detail.blocking,
            )
        out.write(fields.joinToString("\t") { (it ?: "").replace(Regex("\\s+"), " ") })
        out.newLine()
        out.flush()
    }

    private fun openOutsidePool(): Connection {
        check(dataSource.isWrapperFor(HikariDataSource::class.java)) {
            "lock wait sampler needs a HikariDataSource to open a connection outside the pool, got ${dataSource.javaClass.name}"
        }
        val pool = dataSource.unwrap(HikariDataSource::class.java)
        val properties =
            Properties().apply {
                pool.username?.let { setProperty("user", it) }
                pool.password?.let { setProperty("password", it) }
                setProperty("ApplicationName", APPLICATION_NAME)
            }
        return DriverManager.getConnection(pool.jdbcUrl, properties)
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
        synchronized(this) { writer?.close() }
    }

    private companion object {
        const val APPLICATION_NAME = "protrack-perf-lock-wait"

        /** The query of the measured value (ADR 0002); unchanged since task 14. */
        const val WAITS = "SELECT pid, waitstart FROM pg_locks WHERE NOT granted AND waitstart IS NOT NULL"

        /**
         * Same rows and first two columns as [WAITS], plus the details of the diagnosis mode. relation is null for a wait on a
         * transaction id; waiter_relations names the tables on which the waiting backend holds locks.
         */
        val WAITS_WITH_DETAILS =
            """
            SELECT l.pid, l.waitstart, l.locktype, l.relation::regclass::text AS relation, l.mode, a.query AS waiting_query,
                   (SELECT string_agg(DISTINCT c.relname, ',')
                      FROM pg_locks h JOIN pg_class c ON c.oid = h.relation
                     WHERE h.pid = l.pid AND h.granted AND c.relkind IN ('r', 'p')
                       AND c.relnamespace <> 'pg_catalog'::regnamespace) AS waiter_relations,
                   (SELECT string_agg(b.pid || ': ' || coalesce(b.query, ''), ' | ' ORDER BY b.pid)
                      FROM pg_stat_activity b WHERE b.pid = ANY (pg_blocking_pids(l.pid))) AS blocking
              FROM pg_locks l LEFT JOIN pg_stat_activity a ON a.pid = l.pid
             WHERE NOT l.granted AND l.waitstart IS NOT NULL
            """.trimIndent()

        val DIAGNOSIS_HEADER =
            listOf(
                "ended_at",
                "pid",
                "waitstart",
                "wait_ms",
                "locktype",
                "relation",
                "mode",
                "waiter_relations",
                "waiting_query",
                "blocking",
            )
    }
}

/** One not granted lock seen by the sampler; [detail] only in the diagnosis mode. */
internal data class LockObservation(
    val pid: Int,
    val waitstart: Instant,
    val detail: LockDetail?,
)

/** Columns of the diagnosis file besides time, pid and wait time. */
internal data class LockDetail(
    val locktype: String,
    val relation: String?,
    val mode: String,
    val waiterRelations: String?,
    val waitingQuery: String?,
    val blocking: String?,
)
