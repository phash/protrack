package org.protrack.perf.load

import org.protrack.perf.data.PerfWorkflowCatalog
import org.protrack.perf.data.RegisteredPerfModels
import org.protrack.perf.result.LatencyRecorder
import org.protrack.perf.result.OperationStats
import org.protrack.workflow.StatusKey
import org.protrack.workflow.WorkflowMigrationJob
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.concurrent.locks.LockSupport

/**
 * Migration batches during a measurement run (plan, task 16): one thread moves one of [groups] migration groups (500 tickets each)
 * every [intervalMs] to the other version with job.run(fromVersionId, target, statusMapping, batchSize = 500). From version 2 to 1
 * the mapping is blocked → in_progress, otherwise empty. The duration of one call is one sample. A report with failed or blocked
 * tickets, or with total != 500, counts as an error, as does an exception. If a call takes longer than the interval, the next one
 * follows at once. [models] is needed for the target models registered in this process (deviation from the plan signature, which
 * names no models; the registry section of the plan hands them to the runner).
 */
class MigrationBatchRunner(
    private val job: WorkflowMigrationJob,
    private val jdbc: JdbcClient,
    private val models: RegisteredPerfModels,
    private val groups: Int,
    private val intervalMs: Long = 7_000,
) : AutoCloseable {
    private val recorder = LatencyRecorder(NAME)

    @Volatile private var running = false
    private var thread: Thread? = null

    /**
     * ein Thread; je Intervall eine Gruppe auf die jeweils andere Version. Calls that begin within the first [warmupSec] seconds
     * are not recorded, like the warm-up of the load driver.
     */
    fun start(warmupSec: Int = 0) {
        check(thread == null) { "migration batch runner already started" }
        require(groups >= 1) { "at least one migration group is required, was $groups" }
        val versions = currentVersions().toMutableMap()
        running = true
        val began = System.nanoTime()
        val measureFrom = began + warmupSec * 1_000_000_000L
        thread =
            Thread.ofPlatform().name("perf-migrate-batch").start {
                var next = began
                var call = 0
                while (running) {
                    val now = System.nanoTime()
                    if (now < next) {
                        LockSupport.parkNanos(minOf(next - now, 100_000_000L))
                        continue
                    }
                    next = now + intervalMs * 1_000_000
                    val group = call++ % groups + 1
                    val from = versions.getValue(group)
                    val to = if (from == 1) 2 else 1
                    val source = models.migration(group, from)
                    val target = models.migration(group, to)
                    val mapping = if (from == 2) mapOf(StatusKey("blocked") to StatusKey("in_progress")) else emptyMap()
                    val t0 = System.nanoTime()
                    val ok =
                        try {
                            val report = job.run(source.definitionVersionId, target, mapping, BATCH)
                            versions[group] = to
                            (report.failed.isEmpty() && report.blocked.isEmpty() && report.total == BATCH).also {
                                if (!it) System.err.println("perf: migration batch of group $group to version $to: $report")
                            }
                        } catch (e: Exception) {
                            System.err.println("perf: migration batch of group $group to version $to failed: $e")
                            false
                        }
                    val took = System.nanoTime() - t0
                    if (t0 >= measureFrom) {
                        if (ok) recorder.record(took) else recorder.recordError()
                    }
                }
            }
    }

    /** Name "workflow.migrate_batch". */
    fun stats(): OperationStats = recorder.stats()

    /** Stops after the call in progress; a group is never left half migrated by the runner. */
    override fun close() {
        running = false
        thread?.join()
    }

    /** Version of the open tickets per group; a group whose tickets stand on two versions is refused. */
    private fun currentVersions(): Map<Int, Int> {
        val rows =
            jdbc
                .sql(
                    """
                    SELECT d.key, min(v.version) AS low, max(v.version) AS high
                      FROM work_item_workflow ww
                      JOIN workflow_status s ON s.id = ww.status_id
                      JOIN workflow_definition_version v ON v.id = ww.definition_version_id
                      JOIN workflow_definition d ON d.id = v.definition_id
                     WHERE d.key LIKE 'perf\_mig\_%' AND NOT s.is_end
                     GROUP BY d.key
                    """.trimIndent(),
                ).query { rs, _ -> Triple(rs.getString("key"), rs.getInt("low"), rs.getInt("high")) }
                .list()
                .associateBy { it.first }
        return (1..groups).associateWith { g ->
            val key = PerfWorkflowCatalog.migrationKey(g)
            val (_, low, high) = rows[key] ?: error("migration group $key has no open tickets")
            check(low == high) { "migration group $key stands on versions $low and $high" }
            low
        }
    }

    private companion object {
        const val NAME = "workflow.migrate_batch"
        const val BATCH = 500
    }
}
