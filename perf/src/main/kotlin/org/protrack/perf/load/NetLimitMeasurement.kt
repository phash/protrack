package org.protrack.perf.load

import org.protrack.perf.HardwareProfile
import org.protrack.perf.data.PlanNetworkGenerator
import org.protrack.perf.result.Dataset
import org.protrack.perf.result.FileHash
import org.protrack.perf.result.LatencyRecorder
import org.protrack.perf.result.MeasurementResult
import org.protrack.perf.result.ResultWriter
import org.protrack.planning.core.PlanResult
import org.protrack.planning.core.computePlan
import java.net.InetAddress
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

/**
 * One run of the net limit measurement (plan, task 31; S0-8): computePlan on a generated net of one size, without PostgreSQL.
 * cold: 30 measured calls from the first one; warm: computePlan for [Args.warmUp] without recording, then 30 measured calls.
 * gitCommit is `git rev-parse HEAD` in the directory of the system property protrack.repo.root (default: working directory).
 */
object NetLimitMeasurement {
    const val SAMPLES = 30
    const val SEED = 1L
    private val WARM_UP: Duration = Duration.ofSeconds(120)
    private val LIMITS = mapOf("S" to ("1" to "1536m"), "M" to ("2" to "3g"))
    private val KEYS = listOf("profile", "state", "run", "tasks")

    data class Args(
        val profile: String,
        val state: String,
        val run: Int,
        val tasks: Int,
        val warmUp: Duration,
    )

    /** `--profile=S|M --state=cold|warm --run=1..3 --tasks=<n>`; warm runs warm up for 120 seconds, cold runs not at all. */
    fun parse(args: Array<String>): Args {
        val values =
            args.associate { arg ->
                val match = Regex("^--([a-z]+)=(.+)$").matchEntire(arg) ?: throw IllegalArgumentException("unknown argument $arg")
                val (key, value) = match.destructured
                require(key in KEYS) { "unknown argument $arg" }
                key to value
            }
        val missing = KEYS - values.keys
        require(missing.isEmpty()) { "missing arguments ${missing.joinToString { "--$it" }}" }
        val profile = values.getValue("profile")
        val state = values.getValue("state")
        val run = values.getValue("run").toIntOrNull()
        val tasks = values.getValue("tasks").toIntOrNull()
        require(profile in LIMITS) { "profile must be S or M but was $profile" }
        require(state == "cold" || state == "warm") { "state must be cold or warm but was $state" }
        require(run != null && run in 1..3) { "run must be 1, 2 or 3 but was ${values["run"]}" }
        require(tasks != null && tasks > 0) { "tasks must be a positive number but was ${values["tasks"]}" }
        return Args(profile, state, run, tasks, if (state == "warm") WARM_UP else Duration.ZERO)
    }

    /** Measures one run and writes it with ResultWriter under resultsRoot/netzlimit-<tasks>; returns the path of the written file. */
    fun run(
        args: Args,
        resultsRoot: Path,
        budgets: Path,
    ): Path {
        val (cpuLimit, memoryLimit) =
            LIMITS[args.profile] ?: throw IllegalArgumentException("profile must be S or M but was ${args.profile}")
        val gitCommit = ResultWriter.currentGitCommit(Path.of(System.getProperty("protrack.repo.root") ?: "."))
        val budgetsSha256 = FileHash.sha256(budgets)
        val net = PlanNetworkGenerator.generate(args.tasks, SEED)
        val startedAt = Instant.now()
        val began = System.nanoTime()
        val warmUpEnd = began + args.warmUp.toNanos()
        while (System.nanoTime() < warmUpEnd) computePlan(net)
        val recorder = LatencyRecorder("planning.recalculate")
        repeat(SAMPLES) {
            val t0 = System.nanoTime()
            val result = computePlan(net)
            val elapsed = System.nanoTime() - t0
            if (result is PlanResult.Planned) recorder.record(elapsed) else recorder.recordError()
        }
        val result =
            MeasurementResult(
                suite = "rechenkern",
                task = "S0-8",
                gitCommit = gitCommit,
                startedAt = startedAt,
                durationSec = (System.nanoTime() - began) / 1e9,
                hardwareProfile = args.profile,
                state = args.state,
                run = args.run,
                dataset = Dataset("net", SEED, 0, args.tasks),
                environment =
                    mapOf(
                        "host" to InetAddress.getLocalHost().hostName,
                        "cpuLimit" to cpuLimit,
                        "memoryLimit" to memoryLimit,
                        "budgetsSha256" to budgetsSha256,
                        "javaVersion" to System.getProperty("java.version"),
                        "javaVm" to "${System.getProperty("java.vm.name")} ${System.getProperty("java.vm.version")}",
                        "warmUpSec" to args.warmUp.toSeconds().toString(),
                    ),
                operations = listOf(recorder.stats()),
                gauges = emptyList(),
            )
        return ResultWriter.write(result, resultsRoot.resolve("netzlimit-${args.tasks}"))
    }

    /** Entry of the Gradle task measureNetLimit; checks that the JVM runs with the flags of the profile. */
    @JvmStatic
    fun main(args: Array<String>) {
        val repo = Path.of(System.getProperty("protrack.repo.root") ?: error("protrack.repo.root is not set"))
        val parsed = parse(args)
        HardwareProfile.valueOf(parsed.profile).verifyJvm(Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory())
        val file = run(parsed, repo.resolve("perf/results"), repo.resolve("perf/budgets.json"))
        println("measured rechenkern ${parsed.profile} ${parsed.state} ${parsed.run} tasks=${parsed.tasks}: $file")
    }
}
