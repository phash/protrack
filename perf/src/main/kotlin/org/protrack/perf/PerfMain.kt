package org.protrack.perf

import com.zaxxer.hikari.HikariDataSource
import org.protrack.perf.data.CopyDataGenerator
import org.protrack.perf.data.DatasetProfile
import org.protrack.perf.data.RegisteredPerfModels
import org.protrack.perf.data.RuntimeOpenWorkflowWriter
import org.protrack.perf.eval.Budgets
import org.protrack.perf.eval.GateReport
import org.protrack.perf.eval.MigrationErrorCases
import org.protrack.perf.eval.RuntimeRule
import org.protrack.perf.eval.ThresholdHashes
import org.protrack.perf.eval.readAdrHead
import org.protrack.perf.load.LoadProfile
import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.ResultJson
import org.protrack.workflow.RuntimeVariant
import org.springframework.jdbc.core.simple.JdbcClient
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.Path
import javax.sql.DataSource

/** Measuring program: starts the Spring context of ProTrackApplication in the same process, without HTTP. */
object PerfMain {
    /** Testbarer Einstieg. */
    fun run(
        args: List<String>,
        repoRoot: Path,
    ) {
        val command = PerfArgs.parse(args)
        val resultsRoot =
            if (command is PerfCommand.Measure) {
                command.lockdiag?.let { outsideWorkingTree(repoRoot, it, "--lockdiag") }
                resultsRoot(repoRoot, System.getProperty(RESULTS_ROOT_PROPERTY))
            } else {
                repoRoot.resolve("perf/results")
            }
        val suite =
            when (command) {
                is PerfCommand.Generate -> {
                    command.suite
                }

                is PerfCommand.Measure -> {
                    command.suite
                }

                PerfCommand.Evaluate -> {
                    evaluate(repoRoot).forEach(::println)
                    return
                }
            }
        val hashes =
            if (suite in COMPARISON_SUITES) {
                MeasureGuard.requireFrozenBudgets(repoRoot)
                ThresholdHashes.forSuite(suite, repoRoot)
            } else {
                emptyMap()
            }
        val image = System.getProperty("protrack.postgres.image") ?: error("protrack.postgres.image is not set")
        println("perf: repo=$repoRoot image=$image")
        if (command is PerfCommand.Measure) {
            command.profile.verifyJvm(
                Runtime.getRuntime().availableProcessors(),
                Runtime.getRuntime().maxMemory(),
            )
        }

        PerfContext.start(null, *springArgs(command).map { it.removePrefix("--") }.toTypedArray()).use { ctx ->
            val expected = if (suite == "runtime-a") RuntimeVariant.A_ALWAYS_ENGINE else RuntimeVariant.B_ENGINE_ON_DEMAND
            check(ctx.runtime.variant == expected) { "suite $suite expects runtime $expected but the context runs ${ctx.runtime.variant}" }
            if (command is PerfCommand.Measure) {
                val poolSize = ctx.dataSource.unwrap(HikariDataSource::class.java).maximumPoolSize
                check(poolSize == command.profile.dbPoolSize) {
                    "profile ${command.profile} expects a pool of ${command.profile.dbPoolSize} connections but the context has $poolSize"
                }
            }
            when (command) {
                is PerfCommand.Generate -> {
                    val generator =
                        if (suite in COMPARISON_SUITES) {
                            val models = RegisteredPerfModels(JdbcClient.create(ctx.dataSource), ctx.registry)
                            CopyDataGenerator(RuntimeOpenWorkflowWriter(ctx.runtime, models, ctx.tx))
                        } else {
                            CopyDataGenerator()
                        }
                    generate(command, generator, ctx.dataSource)
                }

                is PerfCommand.Measure -> {
                    val host = InetAddress.getLocalHost().hostName
                    val path =
                        if (suite in COMPARISON_SUITES) {
                            val load = if (command.profile == HardwareProfile.S) LoadProfile.S_RUNTIME else LoadProfile.M_RUNTIME
                            RuntimeRun(
                                ctx.dataSource,
                                ctx.runtime,
                                ctx.migrationJob,
                                ctx.registry,
                                ctx.tx,
                                ctx.queries,
                                command.dataset,
                                load,
                                lockDiagnosis = command.lockdiag,
                            ).execute(
                                state = command.state,
                                run = command.run,
                                generate = false,
                                resultsRoot = resultsRoot,
                                environment = command.profile.environment(host, image, load.virtualUsers) + hashes,
                            )
                        } else {
                            val load = if (command.profile == HardwareProfile.S) LoadProfile.S else LoadProfile.M
                            BaselineRun(ctx.dataSource, command.dataset, load, lockDiagnosis = command.lockdiag).execute(
                                state = command.state,
                                run = command.run,
                                generate = false,
                                resultsRoot = resultsRoot,
                                environment = command.profile.environment(host, image, load.virtualUsers),
                            )
                        }
                    println("measured ${command.suite} ${command.profile} ${command.state} ${command.run}: $path")
                }

                PerfCommand.Evaluate -> {
                    Unit
                }
            }
        }
    }

    private val COMPARISON_SUITES = setOf("runtime-a", "runtime-b")

    /** System property of the results target of measure (G3 plan, task 43); set by Gradle from -PresultsRoot. */
    const val RESULTS_ROOT_PROPERTY = "protrack.perf.resultsRoot"

    /**
     * Target of the measurement files: perf/results without [configured] (formal runs), otherwise [configured], which must be an
     * absolute path outside the working tree (diagnosis and trial runs; MeasureGuard stays unchanged). IllegalArgumentException.
     */
    fun resultsRoot(
        repoRoot: Path,
        configured: String?,
    ): Path =
        if (configured == null) {
            repoRoot.resolve("perf/results")
        } else {
            outsideWorkingTree(repoRoot, Path.of(configured), RESULTS_ROOT_PROPERTY)
        }

    /**
     * [path] normalized if it is absolute and lies outside [repoRoot], also after resolving symbolic links of its existing part;
     * otherwise IllegalArgumentException naming [what].
     */
    fun outsideWorkingTree(
        repoRoot: Path,
        path: Path,
        what: String,
    ): Path {
        require(path.isAbsolute) { "$what must be an absolute path outside the working tree $repoRoot, was '$path'" }
        val normalized = path.normalize()
        val repo = repoRoot.toAbsolutePath().normalize()
        val repoReal = if (Files.exists(repo)) repo.toRealPath() else repo
        require(!normalized.startsWith(repo) && !realOf(normalized).startsWith(repoReal)) {
            "$what must lie outside the working tree $repoRoot, was '$path'"
        }
        return normalized
    }

    /** Real path of the longest existing prefix of [path], with the rest appended. */
    private fun realOf(path: Path): Path {
        var existing = path
        while (!Files.exists(existing)) existing = existing.parent ?: return path
        return existing.toRealPath().resolve(existing.relativize(path))
    }

    /**
     * Command evaluate (plan, task 17), without Spring context: reads perf/budgets.json, every result under perf/results (folders
     * holding FEHLVERSUCH.md or ABGELOEST.md excluded, see [resultFiles]) and perf/migration-error-cases.json, decides with
     * RuntimeRule, writes docs/nachweise/stufe-0-nachweisbericht.md anew and returns the three result lines.
     */
    fun evaluate(repoRoot: Path): List<String> {
        val budgets = Budgets.load(repoRoot.resolve("perf/budgets.json"))
        val results = readResults(repoRoot.resolve("perf/results"))
        val cases = MigrationErrorCases.load(repoRoot.resolve("perf/migration-error-cases.json"))
        val decision = RuntimeRule.decide(budgets, results, cases)
        val hot = DatasetProfile.ARCH_1M.hotProjectNetworkTasks
        val budgetP95Ms =
            budgets.profiles["S"]
                ?.operations
                ?.get("planning.recalculate")
                ?.p95Ms
                ?: error("perf/budgets.json has no p95Ms for planning.recalculate in profile S")
        val g1 = GateReport.g1(decision)
        val g2 = GateReport.g2(results, budgetP95Ms, hot)
        val g3 = GateReport.g3(budgets, results, decision.variant, hot)
        val report = repoRoot.resolve("docs/nachweise/stufe-0-nachweisbericht.md")
        Files.writeString(report, GateReport.document(g1, g2, g3))
        return listOf(g1, g2, g3).map { it.lines().first() }
    }

    /** All result files below [resultsRoot] that count for evaluation, read; filter of [resultFiles]. */
    fun readResults(resultsRoot: Path): List<MeasurementResult> = resultFiles(resultsRoot).map(ResultJson::read)

    /**
     * Paths of all result files below [resultsRoot] that count for evaluation: folders holding FEHLVERSUCH.md (plan, task 14) or
     * ABGELOEST.md (plan G3 follow-up, task 42) are left out. The first line of every ABGELOEST.md must name an existing, unmarked
     * series as "Abgelöst durch: perf/results/<folder>"; otherwise IllegalStateException. ResultFilesTest still reads every file.
     */
    fun resultFiles(resultsRoot: Path): List<Path> {
        val root = resultsRoot.toAbsolutePath().normalize()
        Files
            .walk(root)
            .use { paths ->
                paths.filter { it.fileName?.toString() == SUPERSEDED }.toList()
            }.forEach { requireSupersedingSeries(root, it) }
        return Files.walk(root).use { paths ->
            paths
                .filter { Files.isRegularFile(it) && it.toString().endsWith(".json") }
                .filter { file -> generateSequence(file.parent) { it.parent }.takeWhile { it.startsWith(root) }.none(::marked) }
                .toList()
        }
    }

    private const val FAILED = "FEHLVERSUCH.md"
    private const val SUPERSEDED = "ABGELOEST.md"
    private const val SUPERSEDED_BY = "Abgelöst durch: perf/results/"

    private fun marked(folder: Path) = Files.exists(folder.resolve(FAILED)) || Files.exists(folder.resolve(SUPERSEDED))

    private fun requireSupersedingSeries(
        root: Path,
        marker: Path,
    ) {
        val first =
            Files
                .readAllLines(marker)
                .firstOrNull()
                .orEmpty()
                .trim()
        check(first.startsWith(SUPERSEDED_BY)) { "$marker must start with '$SUPERSEDED_BY<folder>' but was '$first'" }
        val name = first.removePrefix(SUPERSEDED_BY).trim().trimEnd('/')
        val target = root.resolve(name).normalize()
        check(name.isNotEmpty() && target != root && target.startsWith(root) && Files.isDirectory(target)) {
            "superseding series perf/results/$name named in $marker does not exist"
        }
        check(!marked(target)) { "superseding series perf/results/$name named in $marker does not exist as an unmarked series" }
    }

    /**
     * All result files in exactly the named [folders] below [resultsRoot], without any marker filter (plan G3 follow-up, task 42):
     * the tests of ADR 0003 read the series 2026-12-07 and 2026-12-08 this way, even after they are superseded.
     */
    fun readFolders(
        resultsRoot: Path,
        folders: List<String>,
    ): List<MeasurementResult> =
        folders.flatMap { folder ->
            Files.walk(resultsRoot.resolve(folder)).use { paths ->
                paths
                    .filter { Files.isRegularFile(it) && it.toString().endsWith(".json") }
                    .sorted()
                    .map(ResultJson::read)
                    .toList()
            }
        }

    /** Arguments of the Spring context: workflow runtime a for suite runtime-a, otherwise b; for Measure the pool size of the profile. */
    fun springArgs(command: PerfCommand): List<String> {
        val suite =
            when (command) {
                is PerfCommand.Generate -> command.suite
                is PerfCommand.Measure -> command.suite
                PerfCommand.Evaluate -> "baseline"
            }
        return listOf("--protrack.workflow.runtime=" + if (suite == "runtime-a") "a" else "b") +
            if (command is PerfCommand.Measure) {
                listOf(
                    "--spring.datasource.hikari.maximum-pool-size=${command.profile.dbPoolSize}",
                )
            } else {
                emptyList()
            }
    }

    private fun generate(
        command: PerfCommand.Generate,
        generator: CopyDataGenerator,
        dataSource: DataSource,
    ) {
        val began = System.nanoTime()
        generator.generate(command.dataset, dataSource)
        val elapsed = (System.nanoTime() - began) / 1e9
        val jdbc = JdbcClient.create(dataSource)
        val total = jdbc.sql("SELECT count(*) FROM v_workitem_item_v1").query(Long::class.java).single()
        val open = jdbc.sql("SELECT count(*) FROM v_workflow_item_v1 WHERE status_category <> 'done'").query(Long::class.java).single()
        val seconds = elapsed.toLong().coerceAtLeast(1)
        val rate = (total / elapsed.coerceAtLeast(1e-3)).toLong()
        println("generated ${command.dataset.name}: $total work items, $open open, $seconds s, $rate work items/s")
    }
}

/** Lock of the comparison measurement (plan, task 16; measuring rule 1). */
object MeasureGuard {
    private const val ADR = "docs/adr/0002-schwellen-und-lastbudgets.md"

    /** Wirft IllegalStateException, wenn ADR 0002 nicht angenommen ist oder der Arbeitsbaum außerhalb von perf/results Änderungen trägt. */
    fun requireFrozenBudgets(repoRoot: Path) {
        val status = readAdrHead(repoRoot.resolve(ADR)).status
        check(status == "angenommen") { "$ADR must have Status 'angenommen' before a comparison run but has '$status'" }
        val process =
            ProcessBuilder("git", "status", "--porcelain", "--", ".", ":(exclude)perf/results")
                .directory(repoRoot.toFile())
                .redirectErrorStream(true)
                .start()
        val output = process.inputStream.bufferedReader().use { it.readText().trim() }
        check(process.waitFor() == 0) { "git status failed in $repoRoot: $output" }
        check(output.isEmpty()) { "working tree carries changes outside perf/results; commit them before a comparison run:\n$output" }
    }
}

/** Ruft PerfMain.run(args.toList(), Path.of(System.getProperty("protrack.repo.root"))). */
fun main(args: Array<String>) {
    val root = System.getProperty("protrack.repo.root") ?: error("protrack.repo.root is not set")
    PerfMain.run(args.toList(), Path.of(root))
}
