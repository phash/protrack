package org.protrack.perf.eval

import org.protrack.perf.result.FileHash
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

data class AdrHead(
    val status: String,
    val date: LocalDate,
    val reviewer: String,
)

data class RunStamp(
    val file: String,
    val suite: String,
    val startedAt: Instant,
    val budgetsSha256: String?,
    val ruleSha256: String?,
)

/** Freezing without git history (plan header, section "Budgets", rules (a) to (d); measuring rule 1). */
object BudgetFreeze {
    private const val ADR = "docs/adr/0002-schwellen-und-lastbudgets.md"
    private val BUDGET_SUITES = setOf("runtime-a", "runtime-b", "rechenkern")
    private val RULE_SUITES = setOf("runtime-a", "runtime-b")

    /** Empty list = kept. ruleSha256 = null as long as RuntimeRule.kt or migration-error-cases.json is missing. */
    fun violations(
        adr: AdrHead,
        decidedAt: LocalDate,
        budgetsSha256: String,
        ruleSha256: String?,
        runs: List<RunStamp>,
    ): List<String> {
        val v = mutableListOf<String>()
        if (adr.status != "angenommen") v += "$ADR must have Status 'angenommen' but has '${adr.status}'"
        if (adr.reviewer.isBlank() || adr.reviewer.startsWith("(")) {
            v += "$ADR must name a human reviewer under 'Geprüft von' but has '${adr.reviewer}'"
        }
        if (adr.date != decidedAt) {
            v += "$ADR is dated ${adr.date} but decidedAt in ${ThresholdHashes.BUDGETS_FILE} is $decidedAt"
        }
        runs.filter { it.suite in BUDGET_SUITES }.forEach { run ->
            val day = run.startedAt.atZone(ZoneOffset.UTC).toLocalDate()
            if (day.isBefore(decidedAt)) v += "${run.file} started on $day, before decidedAt $decidedAt"
            if (run.budgetsSha256 != budgetsSha256) {
                v += "${run.file} has budgetsSha256 '${run.budgetsSha256}' but ${ThresholdHashes.BUDGETS_FILE} hashes to '$budgetsSha256'"
            }
            if (run.suite in RULE_SUITES) {
                if (ruleSha256 == null) {
                    v += "${run.file} cannot be checked: ${ThresholdHashes.RULE_FILE} (RuntimeRule) or " +
                        "${ThresholdHashes.ERROR_CASES_FILE} is missing"
                } else if (run.ruleSha256 != ruleSha256) {
                    v += "${run.file} has ruleSha256 '${run.ruleSha256}' but RuntimeRule.kt and migration-error-cases.json " +
                        "hash to '$ruleSha256'"
                }
            }
        }
        return v
    }
}

/** Reads Status, Datum and "Geprüft von" from the head of an ADR. IllegalArgumentException if one of the three lines is missing. */
fun readAdrHead(path: Path): AdrHead {
    val lines = Files.readAllLines(path)

    fun field(name: String): String {
        val prefix = "- $name:"
        val line = lines.firstOrNull { it.startsWith(prefix) }
        requireNotNull(line) { "$path has no line '$prefix'" }
        return line.removePrefix(prefix).trim()
    }
    return AdrHead(field("Status"), LocalDate.parse(field("Datum")), field("Geprüft von"))
}

object ThresholdHashes {
    const val BUDGETS_FILE = "perf/budgets.json"
    const val RULE_FILE = "perf/src/main/kotlin/org/protrack/perf/eval/RuntimeRule.kt"
    const val ERROR_CASES_FILE = "perf/migration-error-cases.json"

    /**
     * Hash keys for `environment`: baseline and gantt none; rechenkern budgetsSha256; runtime-a and runtime-b budgetsSha256 and
     * ruleSha256 = FileHash.sha256(RULE_FILE, ERROR_CASES_FILE). NoSuchFileException if a file is missing.
     */
    fun forSuite(
        suite: String,
        repoRoot: Path,
    ): Map<String, String> =
        when (suite) {
            "baseline", "gantt" -> {
                emptyMap()
            }

            "rechenkern" -> {
                mapOf("budgetsSha256" to FileHash.sha256(repoRoot.resolve(BUDGETS_FILE)))
            }

            "runtime-a", "runtime-b" -> {
                mapOf(
                    "budgetsSha256" to FileHash.sha256(repoRoot.resolve(BUDGETS_FILE)),
                    "ruleSha256" to FileHash.sha256(repoRoot.resolve(RULE_FILE), repoRoot.resolve(ERROR_CASES_FILE)),
                )
            }

            else -> {
                throw IllegalArgumentException("unknown suite '$suite'")
            }
        }
}
