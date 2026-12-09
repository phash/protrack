package org.protrack.perf.eval

import org.protrack.perf.result.ResultJson
import java.nio.file.Files
import java.nio.file.Path

/** Zählung zu Bedingung (3) aus 5.5 nach der Zählregel im Kopf: Ein Fehlerfall ist ein unterscheidbarer Auslöser, der den
 *  Migrationsauftrag für ein Ticket scheitern oder blockieren lässt, belegt durch eine Testmethode in MigrationErrorCasesTest;
 *  Ausgangs- und Zielversion haben weder Timer noch asynchrone Aktion. Zwei Methoden mit demselben Auslöser sind ein Fall.
 *  Eine zusätzliche Zusicherung zu einem gemeinsamen Auslöser ist kein eigener Fall (sie steht in notCounted).
 *  counting = "tests": a und b nennen Testnamen (Antwort (a) zu E2). counting = "outcomes": a und b nennen Ergebnisarten (Antwort (b)). */
data class MigrationErrorCases(
    val a: List<String>,
    val b: List<String>,
    val counting: String = "tests",
    val notCounted: List<String> = emptyList(),
) {
    init {
        require(counting in COUNTINGS) { "counting must be one of $COUNTINGS but was '$counting'" }
    }

    companion object {
        private val COUNTINGS = setOf("tests", "outcomes")
        private val FIELDS = setOf("counting", "a", "b", "notCounted")

        /** Strict: IllegalArgumentException for an unknown field, a missing list a or b, or an entry that is not a string. */
        fun load(path: Path): MigrationErrorCases {
            val root = Files.newInputStream(path).use { ResultJson.mapper.readValue(it, Map::class.java) }
            val surplus = root.keys.map { it.toString() } - FIELDS
            require(surplus.isEmpty()) { "$path: unknown fields $surplus" }

            fun list(name: String): List<String>? {
                val value = root[name] ?: return null
                require(value is List<*> && value.all { it is String }) { "$path: $name must be a list of strings" }
                return value.map { it as String }
            }
            val counting = root["counting"] ?: "tests"
            require(counting is String) { "$path: counting must be a string" }
            return MigrationErrorCases(
                a = requireNotNull(list("a")) { "$path: list a is missing" },
                b = requireNotNull(list("b")) { "$path: list b is missing" },
                counting = counting,
                notCounted = list("notCounted").orEmpty(),
            )
        }
    }
}
