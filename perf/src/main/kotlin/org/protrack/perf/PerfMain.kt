package org.protrack.perf

import com.zaxxer.hikari.HikariDataSource
import org.protrack.ProTrackApplication
import org.protrack.perf.data.CopyDataGenerator
import org.protrack.perf.load.LoadProfile
import org.springframework.boot.builder.SpringApplicationBuilder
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
        require(suite != "runtime-a" && suite != "runtime-b") { "suite $suite is not available before task 16" }
        val image = System.getProperty("protrack.postgres.image") ?: error("protrack.postgres.image is not set")
        println("perf: repo=$repoRoot image=$image")
        if (command is PerfCommand.Measure) {
            command.profile.verifyJvm(
                Runtime.getRuntime().availableProcessors(),
                Runtime.getRuntime().maxMemory(),
            )
        }

        SpringApplicationBuilder(ProTrackApplication::class.java).run(*springArgs(command).toTypedArray()).use { context ->
            val dataSource = context.getBean(DataSource::class.java)
            if (command is PerfCommand.Measure) {
                val poolSize = dataSource.unwrap(HikariDataSource::class.java).maximumPoolSize
                check(poolSize == command.profile.dbPoolSize) {
                    "profile ${command.profile} expects a pool of ${command.profile.dbPoolSize} connections but the context has $poolSize"
                }
            }
            when (command) {
                is PerfCommand.Generate -> {
                    generate(command, dataSource)
                }

                is PerfCommand.Measure -> {
                    val load = if (command.profile == HardwareProfile.S) LoadProfile.S else LoadProfile.M
                    val path =
                        BaselineRun(dataSource, command.dataset, load).execute(
                            state = command.state,
                            run = command.run,
                            generate = false,
                            resultsRoot = repoRoot.resolve("perf/results"),
                            environment = command.profile.environment(InetAddress.getLocalHost().hostName, image, load.virtualUsers),
                        )
                    println("measured ${command.suite} ${command.profile} ${command.state} ${command.run}: $path")
                }

                PerfCommand.Evaluate -> {
                    Unit
                }
            }
        }
    }

    /** Arguments of the Spring context: workflow runtime b; for Measure the pool size of the hardware profile. */
    fun springArgs(command: PerfCommand): List<String> =
        listOf("--protrack.workflow.runtime=b") +
            if (command is PerfCommand.Measure) {
                listOf(
                    "--spring.datasource.hikari.maximum-pool-size=${command.profile.dbPoolSize}",
                )
            } else {
                emptyList()
            }

    private fun generate(
        command: PerfCommand.Generate,
        dataSource: DataSource,
    ) {
        val began = System.nanoTime()
        CopyDataGenerator().generate(command.dataset, dataSource)
        val elapsed = (System.nanoTime() - began) / 1e9
        val jdbc = JdbcClient.create(dataSource)
        val total = jdbc.sql("SELECT count(*) FROM v_workitem_item_v1").query(Long::class.java).single()
        val open = jdbc.sql("SELECT count(*) FROM v_workflow_item_v1 WHERE status_category <> 'done'").query(Long::class.java).single()
        val seconds = elapsed.toLong().coerceAtLeast(1)
        val rate = (total / elapsed.coerceAtLeast(1e-3)).toLong()
        println("generated ${command.dataset.name}: $total work items, $open open, $seconds s, $rate work items/s")
    }
}

/** Ruft PerfMain.run(args.toList(), Path.of(System.getProperty("protrack.repo.root"))). */
fun main(args: Array<String>) {
    val root = System.getProperty("protrack.repo.root") ?: error("protrack.repo.root is not set")
    PerfMain.run(args.toList(), Path.of(root))
}
