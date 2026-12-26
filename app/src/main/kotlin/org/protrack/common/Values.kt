package org.protrack.common

import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException

private const val MAX_DIGITS = 15
private const val MAX_FRACTION_DIGITS = 6
private val DATE = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

/** Tag in der Form `JJJJ-MM-TT` ab dem Jahr 1 (PostgreSQL kennt kein Jahr 0), sonst null. */
internal fun dateOf(text: String): LocalDate? {
    if (!DATE.matches(text)) return null
    return try {
        LocalDate.parse(text).takeIf { it.year > 0 }
    } catch (e: DateTimeParseException) {
        null
    }
}

/**
 * Normalform von [number] (ausgeschrieben, ohne Nullen am Ende der Nachkommastellen) oder null bei mehr als [MAX_DIGITS] Stellen
 * oder [MAX_FRACTION_DIGITS] Nachkommastellen. Zuerst zählt die Größenordnung: `1e999999999` hat nur eine gespeicherte Ziffer,
 * ausgeschrieben aber eine Milliarde.
 */
internal fun normalized(number: BigDecimal): BigDecimal? {
    if (number.signum() == 0) return BigDecimal.ZERO
    val integerDigits = number.precision().toLong() - number.scale()
    if (integerDigits > MAX_DIGITS || integerDigits <= -MAX_FRACTION_DIGITS) return null
    val stripped = number.stripTrailingZeros()
    val plain = if (stripped.scale() < 0) stripped.setScale(0) else stripped
    return plain.takeIf { it.precision() <= MAX_DIGITS && it.scale() <= MAX_FRACTION_DIGITS }
}
