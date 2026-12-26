package org.protrack.project

/** Woran ein Token scheitert (Spec S1-7 4.4); [key] steht als `cause` in der Antwort. */
enum class RefusalCause(
    val key: String,
) {
    /** Der Mensch selbst darf es nicht. */
    USER("user"),

    /** Zuschnitt oder Aktionen des Tokens lassen es nicht zu, oder es ist Agenten überall verwehrt. */
    TOKEN("token"),

    /** Die Agentengrenze oder eine Sperre des Projekts lässt es nicht zu. */
    PROJECT("project"),
}

/**
 * Einem Token fehlt [action]: 403 `token.forbidden`, in allen Modulen dieselbe Ausnahme. Woran es liegt, bestimmt
 * [ProjectAccess.refusal]; nur wer selbst mehr weiß (Verfasser eines Kommentars), nennt [reason] selbst.
 */
class TokenForbiddenException(
    val action: PermissionAction,
    val reason: RefusalCause,
) : RuntimeException("token.forbidden: ${action.key}, ${reason.key}")

/** Der Token gilt nicht mehr, obwohl er es zu Beginn der Anfrage tat: 401 `token.invalid`, dieselbe Antwort wie bei der Anmeldung. */
class TokenInvalidException : RuntimeException("token.invalid")
