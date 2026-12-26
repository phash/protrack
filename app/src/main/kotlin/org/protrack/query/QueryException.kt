package org.protrack.query

/**
 * Fachlicher Fehler des Moduls query; [key] ist der Katalogschlüssel, [status] der HTTP-Status. [path] nennt die Stelle in der
 * Anfrage (`where.and[2].value`, leer = der ganze Körper) und [problem] die Art. Beide bestehen nur aus festen Namen und
 * Listenplätzen, nie aus Text der Anfrage.
 */
class QueryException(
    val key: String,
    val status: Int,
    val path: String? = null,
    val problem: QueryProblem? = null,
) : RuntimeException(key)

/** Art eines Fehlers in `query.invalid`; [key] ist fest und steht in der Antwort. */
enum class QueryProblem(
    val key: String,
) {
    /** Falsche Art von JSON, auch eine Liste statt eines Werts und umgekehrt. */
    WRONG_TYPE("wrongType"),
    UNKNOWN_PROPERTY("unknownProperty"),
    MISSING("missing"),

    /** Das Objekt ist weder genau eines von `and`, `or`, `not` noch eine Bedingung mit `field`. */
    NOT_A_NODE("notANode"),

    /** Leere Gruppe, leere Liste, leerer Text oder `changed` ohne Angabe. */
    EMPTY("empty"),
    TOO_DEEP("tooDeep"),
    TOO_MANY("tooMany"),
    TOO_LONG("tooLong"),

    /** U+0000 oder ein halbes Ersatzpaar. */
    INVALID_CHARACTERS("invalidCharacters"),
    UNKNOWN_OPERATOR("unknownOperator"),
    OPERATOR_NOT_ALLOWED("operatorNotAllowed"),

    /** `empty` und `notEmpty` nehmen keinen Wert. */
    UNEXPECTED_VALUE("unexpectedValue"),

    /** Der Wert passt nicht zum Datentyp des Felds. */
    INVALID_VALUE("invalidValue"),
    UNKNOWN_OPTION("unknownOption"),
    OUT_OF_RANGE("outOfRange"),
    UNKNOWN_SORT("unknownSort"),
    DUPLICATE_SORT("duplicateSort"),

    /** `relevance` ist aufsteigend, steht nicht allein oder es gibt nicht genau eine Bedingung `text`, die nur unter `and` steht. */
    RELEVANCE_NOT_ALLOWED("relevanceNotAllowed"),
}
