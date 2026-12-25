package org.protrack.workflow

/** Warum eine Bedingung im Geltungsbereich ihrer Definition nicht gilt (Spec S1-3, 6.4). */
enum class ConditionProblem {
    /** Der Ausdrucksprüfer lehnt sie ab. */
    NOT_ALLOWED,

    /** Der Vergleich nennt kein Feld und wäre immer gleich. */
    NO_FIELD,

    /** Das Feld gibt es nicht oder nicht in diesem Geltungsbereich. */
    FIELD_UNKNOWN,

    /** Mehrfachauswahl steht in Bedingungen nicht zur Verfügung. */
    FIELD_NOT_USABLE,

    /** Der Vergleich passt nicht zum Datentyp oder nicht zu `null`. */
    OPERATOR_INVALID,

    /** Der Gegenwert passt nicht zum Datentyp, oder das Feld hat ihn nie und das Ergebnis wäre immer gleich. */
    VALUE_INVALID,
    ROLE_UNKNOWN,
}

data class ConditionViolation(
    val transition: TransitionKey,
    val problem: ConditionProblem,
)

/**
 * Fachlicher Fehler des Moduls workflow; [key] ist der Katalogschlüssel, [status] der HTTP-Status. Nur `workflow.modelInvalid`
 * trägt Verstöße, dann alle auf einmal.
 */
class WorkflowException(
    val key: String,
    val status: Int,
    val violations: List<RuleViolation> = emptyList(),
    val conditions: List<ConditionViolation> = emptyList(),
) : RuntimeException(listOf(key, violations, conditions).filterNot { it == emptyList<Any>() }.joinToString(" "))
