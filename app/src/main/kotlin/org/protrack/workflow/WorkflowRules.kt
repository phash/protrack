package org.protrack.workflow

import org.protrack.common.isEmptyText
import org.protrack.workflow.internal.isXmlText

/** Regeln für eine speicherbare Definition (Spec S1-3, 6.1). [RuleViolation.subject] nennt den Schlüssel, wo es einen gibt. */
enum class WorkflowRule {
    TOO_FEW_STATUSES,
    TOO_MANY_STATUSES,
    TOO_MANY_TRANSITIONS,
    STATUS_KEY_DUPLICATE,
    TRANSITION_KEY_DUPLICATE,

    /** 1 bis 100 Zeichen nach `trim`. */
    STATUS_NAME_INVALID,
    TRANSITION_NAME_INVALID,

    /** Zeichen, die XML 1.0 nicht tragen kann: Steuerzeichen außer Tabulator und Zeilenumbruch, halbe Ersatzpaare, U+FFFE, U+FFFF. */
    STATUS_NAME_CHARACTERS,
    TRANSITION_NAME_CHARACTERS,
    INITIAL_STATUS_UNKNOWN,
    INITIAL_STATUS_IS_END,
    NO_END_STATUS,
    END_STATUS_NOT_DONE,
    OPEN_STATUS_DONE,
    TRANSITION_STATUS_UNKNOWN,
    TRANSITION_FROM_END_STATUS,
    TRANSITION_TO_SAME_STATUS,

    /** Vom Startstatus aus nicht erreichbar. */
    STATUS_UNREACHABLE,

    /** Von diesem Status aus ist kein End-Status erreichbar. */
    END_UNREACHABLE,
}

data class RuleViolation(
    val rule: WorkflowRule,
    val subject: String?,
)

/**
 * Prüft eine Definition vor dem Speichern und meldet alle Verstöße auf einmal. Das Muster der Schlüssel erzwingen schon
 * [StatusKey] und [TransitionKey], die Bedingungen prüft der Ausdrucksprüfer. Ein Modell kann Regeln wie eindeutige Schlüssel
 * nicht verletzen, weil es sich dann nicht bauen lässt; für einen Entwurf dient deshalb die Fassung mit den einzelnen Teilen.
 */
object WorkflowRules {
    private val STATUS_COUNT = 2..50
    private const val MAX_TRANSITIONS = 200
    private const val MAX_NAME = 100

    fun check(model: WorkflowModel): List<RuleViolation> = check(model.initial, model.statuses, model.transitions)

    fun check(
        initial: StatusKey,
        statuses: List<StatusDef>,
        transitions: List<TransitionDef>,
    ): List<RuleViolation> =
        buildList {
            fun report(
                rule: WorkflowRule,
                subject: String? = null,
            ) = add(RuleViolation(rule, subject))

            if (statuses.size < STATUS_COUNT.first) report(WorkflowRule.TOO_FEW_STATUSES)
            if (statuses.size > STATUS_COUNT.last) report(WorkflowRule.TOO_MANY_STATUSES)
            if (transitions.size > MAX_TRANSITIONS) report(WorkflowRule.TOO_MANY_TRANSITIONS)
            duplicates(statuses.map { it.key.value }).forEach { report(WorkflowRule.STATUS_KEY_DUPLICATE, it) }
            duplicates(transitions.map { it.key.value }).forEach { report(WorkflowRule.TRANSITION_KEY_DUPLICATE, it) }

            for (s in statuses) {
                val key = s.key.value
                if (!isXmlText(s.name)) {
                    report(WorkflowRule.STATUS_NAME_CHARACTERS, key)
                } else if (!hasNameLength(s.name)) {
                    report(WorkflowRule.STATUS_NAME_INVALID, key)
                }
                if (s.isEnd && s.category != StatusCategory.DONE) report(WorkflowRule.END_STATUS_NOT_DONE, key)
                if (!s.isEnd && s.category == StatusCategory.DONE) report(WorkflowRule.OPEN_STATUS_DONE, key)
            }

            val known = statuses.map { it.key }.toSet()
            val ends = statuses.filter { it.isEnd }.map { it.key }.toSet()
            if (initial !in known) report(WorkflowRule.INITIAL_STATUS_UNKNOWN, initial.value)
            if (initial in ends) report(WorkflowRule.INITIAL_STATUS_IS_END, initial.value)
            if (ends.isEmpty()) report(WorkflowRule.NO_END_STATUS)

            for (t in transitions) {
                val key = t.key.value
                if (!isXmlText(t.name)) {
                    report(WorkflowRule.TRANSITION_NAME_CHARACTERS, key)
                } else if (!hasNameLength(t.name)) {
                    report(WorkflowRule.TRANSITION_NAME_INVALID, key)
                }
                if (t.from !in known || t.to !in known) report(WorkflowRule.TRANSITION_STATUS_UNKNOWN, key)
                if (t.from in ends) report(WorkflowRule.TRANSITION_FROM_END_STATUS, key)
                if (t.from == t.to) report(WorkflowRule.TRANSITION_TO_SAME_STATUS, key)
            }

            // Übergänge aus einem End-Status sind verboten und zählen deshalb nicht als Weg.
            val ways = transitions.filter { it.from in known && it.to in known && it.from !in ends }
            if (initial in known) {
                val reached = reachable(setOf(initial), ways.groupBy({ it.from }, { it.to }))
                (known - reached).forEach { report(WorkflowRule.STATUS_UNREACHABLE, it.value) }
            }
            if (ends.isNotEmpty()) {
                val leadsToEnd = reachable(ends, ways.groupBy({ it.to }, { it.from }))
                (known - leadsToEnd).forEach { report(WorkflowRule.END_UNREACHABLE, it.value) }
            }
        }

    private fun duplicates(keys: List<String>): Set<String> =
        keys
            .groupingBy { it }
            .eachCount()
            .filterValues { it > 1 }
            .keys

    /** Zeichen wie `char_length` in PostgreSQL; leer ist auch ein Name nur aus Leerraum und Steuerzeichen. */
    internal fun hasNameLength(raw: String): Boolean {
        val name = raw.trim()
        return !isEmptyText(name) && name.codePointCount(0, name.length) <= MAX_NAME
    }

    private fun reachable(
        start: Set<StatusKey>,
        next: Map<StatusKey, List<StatusKey>>,
    ): Set<StatusKey> {
        val seen = start.toMutableSet()
        val queue = ArrayDeque(start)
        while (queue.isNotEmpty()) next[queue.removeFirst()].orEmpty().filterTo(queue) { seen.add(it) }
        return seen
    }
}
