package org.protrack.workitem

import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/** Datentyp eines freien Felds (Spec S1-2b 5); [key] ist der Wert in `field_definition.data_type`. */
enum class FieldType(
    val key: String,
) {
    TEXT("text"),
    NUMBER("number"),
    DATE("date"),
    BOOLEAN("boolean"),
    SELECT("select"),
    MULTI_SELECT("multi_select"),
    USER("user"),
    ;

    companion object {
        private val byKey = entries.associateBy { it.key }

        /** Datentyp zum Schlüssel oder null, wenn es keinen gibt (Groß- und Kleinschreibung zählt). */
        fun fromKey(key: String): FieldType? = byKey[key]
    }
}

/** Prüfung eines freien Felds zusätzlich zu den festen Grenzen seines Datentyps; null = keine Grenze, Grenzen gehören dazu. */
sealed interface FieldValidation {
    /** [maxLength] in Zeichen wie `char_length` in PostgreSQL. */
    data class Text(
        val maxLength: Int?,
    ) : FieldValidation

    data class Number(
        val min: BigDecimal?,
        val max: BigDecimal?,
    ) : FieldValidation

    data class Date(
        val earliest: LocalDate?,
        val latest: LocalDate?,
    ) : FieldValidation

    /** Keine Prüfung; gilt für jeden Datentyp und ist bei Ja/Nein, Auswahl, Mehrfachauswahl und Benutzer die einzige. */
    data object None : FieldValidation
}

/** Auswahlwert eines Felds. Ein archivierter bleibt in bestehenden Werten gültig, lässt sich aber nicht neu wählen. */
data class OptionRef(
    val id: UUID,
    val name: String,
    val position: Int,
    val archived: Boolean,
)
