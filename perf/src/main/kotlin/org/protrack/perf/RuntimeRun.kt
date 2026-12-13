package org.protrack.perf

import org.protrack.perf.data.CopyDataGenerator
import org.protrack.perf.data.DatasetLayout
import org.protrack.perf.data.DatasetProfile
import org.protrack.perf.data.RegisteredPerfModels
import org.protrack.perf.data.RuntimeOpenWorkflowWriter
import org.protrack.perf.load.ConnectionWarmup
import org.protrack.perf.load.DbGauges
import org.protrack.perf.load.KernelOperations
import org.protrack.perf.load.LoadDriver
import org.protrack.perf.load.LoadProfile
import org.protrack.perf.load.LockWaitSampler
import org.protrack.perf.load.MigrationBatchRunner
import org.protrack.perf.load.WorkflowOperations
import org.protrack.perf.load.Workload
import org.protrack.perf.load.poolSizeOf
import org.protrack.perf.load.warmupEnvironment
import org.protrack.perf.result.Dataset
import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.ResultWriter
import org.protrack.query.WorkItemQueries
import org.protrack.workflow.RuntimeVariant
import org.protrack.workflow.WorkflowMigrationJob
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowRuntime
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Path
import java.time.Instant
import javax.sql.DataSource

/**
 * One run of the comparison measurement A against B (S0-6b): optionally generate the dataset with the open tickets started through
 * the runtime, register the perf models in this process, start the lock wait sampler and the migration batches, drive the load,
 * read the gauges and write the measurement file. gitCommit is `git rev-parse HEAD` in protrack.repo.root (default: working dir).
 */
class RuntimeRun(
    private val dataSource: DataSource,
    private val runtime: WorkflowRuntime,
    private val job: WorkflowMigrationJob,
    private val registry: WorkflowModelRegistry,
    private val tx: TransactionTemplate,
    private val queries: WorkItemQueries,
    private val dataset: DatasetProfile,
    private val load: LoadProfile,
    private val migrationIntervalMs: Long = 7_000,
    /** Diagnosis file of the lock wait sampler (G3 plan, task 43); null in formal runs. */
    private val lockDiagnosis: Path? = null,
) {
    /** Suite folgt aus runtime.variant: A_ALWAYS_ENGINE -> "runtime-a", B_ENGINE_ON_DEMAND -> "runtime-b"; task = "S0-6b". */
    fun execute(
        state: String,
        run: Int,
        generate: Boolean,
        resultsRoot: Path,
        environment: Map<String, String>,
    ): Path {
        require(state == "cold" || state == "warm") { "state must be cold or warm, was $state" }
        val suite = suiteOf(runtime.variant)
        val repoRoot = Path.of(System.getProperty("protrack.repo.root") ?: ".")
        val gitCommit = ResultWriter.currentGitCommit(repoRoot)
        val jdbc = JdbcClient.create(dataSource)
        val models = RegisteredPerfModels(jdbc, registry)
        val groups = DatasetLayout(dataset).migrationGroups
        if (generate) CopyDataGenerator(RuntimeOpenWorkflowWriter(runtime, models, tx)).generate(dataset, dataSource)
        // Without generation the runtime knows no model yet; after it, version 2 of the groups is still missing.
        models.registerAll(groups)
        val openWorkItems =
            jdbc.sql("SELECT count(*) FROM v_workflow_item_v1 WHERE status_category <> 'done'").query(Long::class.java).single()
        val workload = Workload(dataSource, load, dataset.seed)
        val kernel = KernelOperations(JdbcTemplate(dataSource), queries, tx, workload)
        val operations = kernel.all() + WorkflowOperations(runtime, models.simple(), kernel, workload).all()
        val driver = LoadDriver(operations, workload.users, load, dataset.seed)
        // Decision E-G3-9: warm runs warm up every connection of the pool before the load starts; cold runs stay cold.
        val warmedUp = state == "warm"
        if (warmedUp) ConnectionWarmup(dataSource, poolSizeOf(dataSource), workload).run()
        val warm = state == "warm"
        val startedAt = Instant.now()
        val began = System.nanoTime()
        val (stats, extra) =
            LockWaitSampler(dataSource, diagnosis = lockDiagnosis).use { sampler ->
                MigrationBatchRunner(job, jdbc, models, groups, migrationIntervalMs).use { migration ->
                    sampler.start()
                    migration.start(warmupSec = if (warm) load.warmupSec else 0)
                    val s = driver.run(warm = warm)
                    migration.close()
                    s to listOf(migration.stats(), sampler.stats())
                }
            }
        val durationSec = (System.nanoTime() - began) / 1e9
        val result =
            MeasurementResult(
                suite = suite,
                task = "S0-6b",
                gitCommit = gitCommit,
                startedAt = startedAt,
                durationSec = durationSec,
                hardwareProfile = load.name,
                state = state,
                run = run,
                dataset = Dataset(dataset.name, dataset.seed, Math.toIntExact(openWorkItems)),
                environment = environment + warmupEnvironment(warmedUp),
                operations = stats + extra,
                gauges = DbGauges.read(jdbc),
            )
        return ResultWriter.write(result, resultsRoot)
    }

    companion object {
        fun suiteOf(variant: RuntimeVariant): String =
            when (variant) {
                RuntimeVariant.A_ALWAYS_ENGINE -> "runtime-a"
                RuntimeVariant.B_ENGINE_ON_DEMAND -> "runtime-b"
            }
    }
}
