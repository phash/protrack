package org.protrack.perf

import org.protrack.perf.data.DatasetProfile
import java.nio.file.Path

sealed interface PerfCommand {
    data class Generate(
        val suite: String,
        val dataset: DatasetProfile,
    ) : PerfCommand

    data class Measure(
        val suite: String,
        val dataset: DatasetProfile,
        val profile: HardwareProfile,
        val state: String,
        val run: Int,
        /** Diagnosis file of the lock wait sampler (G3 plan, task 43); null in formal runs. */
        val lockdiag: Path? = null,
    ) : PerfCommand

    /** Ausführung folgt in Aufgabe 17. */
    data object Evaluate : PerfCommand
}

/** Command line of PerfMain: `<generate|measure|evaluate> --key=value …`. IllegalArgumentException names the argument. */
object PerfArgs {
    private val SUITES = setOf("baseline", "runtime-a", "runtime-b")
    private val DATASETS = listOf(DatasetProfile.CI_SMALL, DatasetProfile.ARCH_1M).associateBy { it.name }
    private val STATES = setOf("cold", "warm")

    fun parse(args: List<String>): PerfCommand {
        val command = args.firstOrNull() ?: throw IllegalArgumentException("command is missing; expected generate, measure or evaluate")
        val options =
            args.drop(1).associate { arg ->
                val match =
                    Regex("^--([a-z]+)=(.*)$").matchEntire(arg)
                        ?: throw IllegalArgumentException("argument '$arg' is not of the form --key=value")
                match.groupValues[1] to match.groupValues[2]
            }

        fun option(key: String): String = options[key] ?: throw IllegalArgumentException("argument --$key is missing")

        fun suite(): String = option("suite").also { require(it in SUITES) { "argument --suite must be one of $SUITES but was '$it'" } }

        fun dataset(): DatasetProfile =
            option("dataset").let {
                DATASETS[it]
                    ?: throw IllegalArgumentException("argument --dataset must be one of ${DATASETS.keys} but was '$it'")
            }

        fun allowOnly(vararg keys: String) {
            (options.keys - keys.toSet()).firstOrNull()?.let {
                throw IllegalArgumentException(
                    "argument --$it is not allowed for $command",
                )
            }
        }
        return when (command) {
            "generate" -> {
                allowOnly("suite", "dataset")
                PerfCommand.Generate(suite(), dataset())
            }

            "measure" -> {
                allowOnly("suite", "dataset", "profile", "state", "run", "lockdiag")
                val profile =
                    option("profile").let { p ->
                        HardwareProfile.entries.firstOrNull { it.name == p }
                            ?: throw IllegalArgumentException("argument --profile must be S or M but was '$p'")
                    }
                val state = option("state").also { require(it in STATES) { "argument --state must be one of $STATES but was '$it'" } }
                val run =
                    option("run").let { r ->
                        r.toIntOrNull()?.takeIf { it >= 1 }
                            ?: throw IllegalArgumentException("argument --run must be a whole number of at least 1 but was '$r'")
                    }
                val lockdiag =
                    options["lockdiag"]?.let {
                        require(it.isNotBlank()) { "argument --lockdiag must name a file" }
                        Path.of(it)
                    }
                PerfCommand.Measure(suite(), dataset(), profile, state, run, lockdiag)
            }

            "evaluate" -> {
                allowOnly()
                PerfCommand.Evaluate
            }

            else -> {
                throw IllegalArgumentException("unknown command '$command'; expected generate, measure or evaluate")
            }
        }
    }
}
