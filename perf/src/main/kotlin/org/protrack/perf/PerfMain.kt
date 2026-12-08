package org.protrack.perf

import com.zaxxer.hikari.HikariDataSource
import org.protrack.perf.data.CopyDataGenerator
import org.protrack.perf.data.RegisteredPerfModels
import org.protrack.perf.data.RuntimeOpenWorkflowWriter
import org.protrack.perf.eval.ThresholdHashes
import org.protrack.perf.eval.readAdrHead
import org.protrack.perf.load.LoadProfile
import org.protrack.workflow.RuntimeVariant
import org.springframework.jdbc.core.simple.JdbcClient
import java.net.InetAddress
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
        val suite =
            when (command) {
                is PerfCommand.Generate -> command.suite
                is PerfCommand.Measure -> command.suite
                PerfCommand.Evaluate -> throw IllegalArgumentException("command evaluate is not available before task 17")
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
                            ).execute(
                                state = command.state,
                                run = command.run,
                                generate = false,
                                resultsRoot = repoRoot.resolve("perf/results"),
                                environment = command.profile.environment(host, image, load.virtualUsers) + hashes,
                            )
                        } else {
                            val load = if (command.profile == HardwareProfile.S) LoadProfile.S else LoadProfile.M
                            BaselineRun(ctx.dataSource, command.dataset, load).execute(
                                state = command.state,
                                run = command.run,
                                generate = false,
                                resultsRoot = repoRoot.resolve("perf/results"),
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
