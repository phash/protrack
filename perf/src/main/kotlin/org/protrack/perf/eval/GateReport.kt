package org.protrack.perf.eval

import org.protrack.perf.result.MeasurementResult
import org.protrack.workflow.RuntimeVariant

/**
 * Report on the gates G1 to G3 of stage 0 (plan, task 17). Every text is computed from result files, budgets and the decision of
 * [RuntimeRule]; hand-written sentences belong into the ADR, never into the report. Task 40 reads the first line of each section.
 */
object GateReport {
    private const val HEADER = "| Profil | Name | Art | Budget | Messwert | Urteil | Dateien |"
    private const val RULE = "|---|---|---|---|---|---|---|"
    private const val NET_SUITE = "rechenkern"
    private val PROFILES = listOf("S", "M")
    private val BASELINE_OPERATIONS =
        setOf(
            "workitem.get",
            "workitem.list",
            "workitem.count",
            "workitem.create",
            "workitem.update_title",
            "board.load",
            "agile.rerank",
            "gantt.load",
            "db.lock_wait",
        )
    private val VARIANT_OPERATIONS = setOf("workflow.transition", "workflow.start", "workflow.migrate_batch", "db.lock_wait")
    private val NET_OPERATIONS = setOf("planning.recalculate")
    private val SIZE_GAUGES = setOf("db.total.bytes")
    private const val G3_VIOLATED =
        "G3 ist verletzt. Der Auftraggeber entscheidet vor Stufe 1 zwischen Nacharbeit an Schema und Leseviews und geänderten " +
            "Hardware-Richtwerten (Roadmap, Abschnitt 5)."
    private const val LIMITS =
        "Alle Messungen stammen von einem einzigen Rechner. Die Profile S und M sind Container- und JVM-Grenzen auf diesem Rechner, " +
            "keine getrennte Hardware. Datenträger: siehe ADR 0002, Abschnitt „Folgen\". Die Werte sind auf andere Hardware nicht " +
            "übertragbar. Sie belegen den Vergleich der Varianten und das Einhalten der Budgets auf diesem Rechner."

    /** Markdown, erste Zeile "Ergebnis G1: Variante A" oder "Ergebnis G1: Variante B"; danach je Bedingung (1) bis (3) Urteil, Wert und Dateien. */
    fun g1(decision: RuntimeDecision): String =
        buildString {
            append("Ergebnis G1: ").append(variantWord(decision.variant)).append("\n\n")
            append("Bedingung (1): ").append(word(decision.condition1.verdict)).append("\n\n")
            append("Auswertung: `").append(decision.condition1.note).append("`\n\n")
            append(table(decision.condition1.lines)).append("\n\n")
            append("Bedingung (2): ").append(word(decision.condition2.verdict)).append("\n\n")
            append("Auswertung: `").append(decision.condition2.note).append("`\n\n")
            append(table(decision.condition2.lines)).append("\n\n")
            append("Bedingung (3): ").append(word(decision.condition3.verdict)).append(", ").append(decision.condition3.note)
        }

    /** Markdown, erste Zeile "Ergebnis G2: günstig" (Netzlimit mindestens hotNetworkTasks) oder "Ergebnis G2: ungünstig"; zweite Zeile "Netzlimit: <N> Aufgaben" wie in ADR 0004. */
    fun g2(
        results: List<MeasurementResult>,
        budgetP95Ms: Double,
        hotNetworkTasks: Int = 5_000,
    ): String {
        val limit = NetLimitEvaluator.netLimit(results, budgetP95Ms)
        val favourable = limit != null && limit >= hotNetworkTasks
        // The report of the net limit ends with the same "Netzlimit" line; only its table is taken over.
        val table = NetLimitEvaluator.report(results, budgetP95Ms).substringBeforeLast("\n\n")
        return buildString {
            append("Ergebnis G2: ").append(if (favourable) "günstig" else "ungünstig").append('\n')
            append(if (limit == null) "Netzlimit: unter 1000 Aufgaben" else "Netzlimit: $limit Aufgaben").append("\n\n")
            append("Heißes Projekt: $hotNetworkTasks Aufgaben; Budget `planning.recalculate` p95 auf S: $budgetP95Ms ms.\n\n")
            append(table)
        }
    }

    /** Markdown, erste Zeile "Ergebnis G3: gehalten" oder "Ergebnis G3: verletzt". hotNetworkTasks = DatasetProfile.ARCH_1M.hotProjectNetworkTasks. */
    fun g3(
        budgets: Budgets,
        results: List<MeasurementResult>,
        variant: RuntimeVariant,
        hotNetworkTasks: Int = 5_000,
    ): String {
        val variantSuite = if (variant == RuntimeVariant.A_ALWAYS_ENGINE) "runtime-a" else "runtime-b"
        val net = results.filter { it.suite == NET_SUITE && it.dataset.networkTasks == hotNetworkTasks }
        val sections =
            listOf(
                Section("Suite `baseline`", lines(budgets, results, "baseline", BASELINE_OPERATIONS)),
                Section("Suite `$variantSuite` (gewählte Variante)", lines(budgets, results, variantSuite, VARIANT_OPERATIONS)),
                Section("Suite `$NET_SUITE`, nur Netze mit $hotNetworkTasks Aufgaben", lines(budgets, net, NET_SUITE, NET_OPERATIONS)),
            )
        val held = sections.flatMap { it.lines }.filter { it.profile == "S" }.all { it.verdict == Verdict.HELD }
        return buildString {
            append("Ergebnis G3: ").append(if (held) "gehalten" else "verletzt").append("\n\n")
            append("Entscheidend ist Profil S; die Zeilen für M zählen nicht für das Ergebnis.")
            sections.forEach { append("\n\n").append(it.title).append("\n\n").append(table(it.lines)) }
            append("\n\n`outbox.backlog.max`: ab Stufe 1 gemessen.")
            if (!held) append("\n\n").append(G3_VIOLATED)
        }
    }

    /** Der ganze Nachweisbericht: Titel, Abschnitte G1, G2, G3 und „Grenzen der Messung". */
    fun document(
        g1: String,
        g2: String,
        g3: String,
    ): String = "# Nachweisbericht Stufe 0\n\n## G1\n\n$g1\n\n## G2\n\n$g2\n\n## G3\n\n$g3\n\n## Grenzen der Messung\n\n$LIMITS\n"

    private data class Section(
        val title: String,
        val lines: List<BudgetLine>,
    )

    /** p95 and p99 of [operations] and the gauge db.total.bytes (where [operations] are not the net) of [suite] on S and on M. */
    private fun lines(
        budgets: Budgets,
        results: List<MeasurementResult>,
        suite: String,
        operations: Set<String>,
    ): List<BudgetLine> {
        val gauges = if (suite == NET_SUITE) emptySet() else SIZE_GAUGES
        return PROFILES.flatMap { profile ->
            BudgetCheck.check(budgets, results, setOf(suite), profile).filter {
                (it.kind != "gauge" && it.name in operations) || (it.kind == "gauge" && it.name in gauges)
            }
        }
    }

    private fun table(lines: List<BudgetLine>): String =
        (
            listOf(HEADER, RULE) +
                lines.map {
                    "| ${it.profile} | ${it.name} | ${it.kind} | ${it.budget} | ${it.measured ?: "-"} | " +
                        "${word(it.verdict)} | ${it.source.joinToString(", ").ifEmpty { "-" }} |"
                }
        ).joinToString("\n")

    private fun word(verdict: Verdict) =
        when (verdict) {
            Verdict.HELD -> "gehalten"
            Verdict.VIOLATED -> "verletzt"
            Verdict.NOT_MEASURED -> "nicht gemessen"
        }

    private fun variantWord(variant: RuntimeVariant) = if (variant == RuntimeVariant.A_ALWAYS_ENGINE) "Variante A" else "Variante B"
}
