package org.protrack.perf

import org.protrack.perf.data.CopyDataGenerator
import org.protrack.perf.data.DatasetProfile
import org.protrack.perf.load.ConnectionWarmup
import org.protrack.perf.load.DbGauges
import org.protrack.perf.load.KernelOperations
import org.protrack.perf.load.LoadDriver
import org.protrack.perf.load.LoadProfile
import org.protrack.perf.load.LockWaitSampler
import org.protrack.perf.load.Workload
import org.protrack.perf.load.poolSizeOf
import org.protrack.perf.load.warmupEnvironment
import org.protrack.perf.result.Dataset
import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.ResultWriter
import org.protrack.query.internal.JdbcWorkItemQueries
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Path
import java.time.Instant
import javax.sql.DataSource

/**
 * One run of the baseline without engine (S0-4): optionally generate the dataset, start the lock wait sampler, drive the load,
 * read the gauges and write the measurement file. durationSec is the wall time of the load including a warm-up.
 * gitCommit is `git rev-parse HEAD` in the directory of the system property protrack.repo.root (default: working directory).
 */
class BaselineRun(
    private val dataSource: DataSource,
    private val dataset: DatasetProfile,
    private val load: LoadProfile,
    /** Diagnosis file of the lock wait sampler (G3 plan, task 43); null in formal runs. */
    private val lockDiagnosis: Path? = null,
) {
    fun execute(
        state: String,
        run: Int,
        generate: Boolean,
        resultsRoot: Path,
        environment: Map<String, String>,
    ): Path {
        require(state == "cold" || state == "warm") { "state must be cold or warm, was $state" }
        val repoRoot = Path.of(System.getProperty("protrack.repo.root") ?: ".")
        val gitCommit = ResultWriter.currentGitCommit(repoRoot)
        if (generate) CopyDataGenerator().generate(dataset, dataSource)
        val jdbc = JdbcClient.create(dataSource)
        val openWorkItems =
            jdbc.sql("SELECT count(*) FROM v_workflow_item_v1 WHERE status_category <> 'done'").query(Long::class.java).single()
        val workload = Workload(dataSource, load, dataset.seed)
        val operations =
            KernelOperations(
                JdbcTemplate(dataSource),
                JdbcWorkItemQueries(jdbc),
                TransactionTemplate(DataSourceTransactionManager(dataSource)),
                workload,
            ).all()
        val driver = LoadDriver(operations, workload.users, load, dataset.seed)
        // Decision E-G3-9: warm runs warm up every connection of the pool before the load starts; cold runs stay cold.
        val warmedUp = state == "warm"
        if (warmedUp) ConnectionWarmup(dataSource, poolSizeOf(dataSource), workload).run()
        val startedAt = Instant.now()
        val began = System.nanoTime()
        val (stats, lockWait) =
            LockWaitSampler(dataSource, diagnosis = lockDiagnosis).use { sampler ->
                sampler.start()
                val s = driver.run(warm = state == "warm")
                s to sampler.stats()
            }
        val durationSec = (System.nanoTime() - began) / 1e9
        val result =
            MeasurementResult(
                suite = "baseline",
                task = "S0-4",
                gitCommit = gitCommit,
                startedAt = startedAt,
                durationSec = durationSec,
                hardwareProfile = load.name,
                state = state,
                run = run,
                dataset = Dataset(dataset.name, dataset.seed, Math.toIntExact(openWorkItems)),
                environment = environment + warmupEnvironment(warmedUp),
                operations = stats + lockWait,
                gauges = DbGauges.read(jdbc),
            )
        return ResultWriter.write(result, resultsRoot)
    }
}
