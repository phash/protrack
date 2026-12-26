package org.protrack.workitem.internal

import org.protrack.common.isEmptyText
import org.protrack.common.normalized
import org.protrack.workitem.FieldType
import org.protrack.workitem.OptionRef
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import java.math.BigDecimal
import java.util.UUID

private const val MAX_OPTION_NAME = 100
private val EXACT_NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?")

/** Ergebnis der Umwandlung eines Werts. */
sealed interface Converted {
    /** Wert in der Form des neuen Datentyps. */
    data class Value(
        val value: JsonNode,
    ) : Converted

    /** Es fehlt eine Auswahl mit diesem Namen; er ist als Name einer Auswahl zulässig, die Migration darf sie anlegen. */
    data class MissingOption(
        val name: String,
    ) : Converted

    data object Impossible : Converted
}

/** Umwandlungen zwischen Datentypen nach der Tabelle in Spec S1-2b 7.4. Ohne Datenbank. */
object FieldConversion {
    /** Ob die Tabelle die Umwandlung nennt. Derselbe Datentyp ist kein Wechsel und daher nicht erlaubt. */
    fun allowed(
        from: FieldType,
        to: FieldType,
    ): Boolean =
        when (from) {
            to -> false
            FieldType.TEXT -> to in setOf(FieldType.NUMBER, FieldType.DATE, FieldType.BOOLEAN, FieldType.SELECT)
            FieldType.SELECT -> to == FieldType.TEXT || to == FieldType.MULTI_SELECT
            FieldType.MULTI_SELECT -> to == FieldType.TEXT || to == FieldType.SELECT
            else -> to == FieldType.TEXT
        }

    /**
     * Wandelt den gespeicherten Wert [value] um. [options] sind alle Auswahlwerte des Felds samt archivierten, [userNames] die
     * Namen der Konten. Archivierte Auswahlwerte bleiben erhalten, denn der Wert besteht schon. Eine nicht erlaubte
     * Umwandlung und ein Wert, der nicht zu [from] passt, sind [Converted.Impossible]. Für Zahlen gilt die Voraussetzung aus
     * [FieldValues]; ein `double` ist hier ein Programmierfehler ([IllegalStateException]) und nicht „nicht umwandelbar“, denn
     * sonst leerte die Migration gültige Werte.
     */
    fun convert(
        from: FieldType,
        to: FieldType,
        value: JsonNode,
        options: List<OptionRef>,
        userNames: Map<UUID, String>,
    ): Converted {
        check(!value.isDouble && !value.isFloat) { "number was read as double, its digits may be lost" }
        if (!allowed(from, to)) return Converted.Impossible
        val converted =
            when (to) {
                FieldType.TEXT -> plainText(from, value, options, userNames)?.let(::textNode)
                FieldType.NUMBER -> exactNumber(value)?.let(::numberNode)
                FieldType.DATE -> dateOf(value)?.let { value }
                FieldType.BOOLEAN -> booleanNode(value)
                FieldType.SELECT -> if (from == FieldType.TEXT) return optionNamed(value, options) else singleOption(value, options)
                FieldType.MULTI_SELECT -> optionOf(value, options)?.let { optionsNode(listOf(it)) }
                FieldType.USER -> null
            }
        return converted?.let(Converted::Value) ?: Converted.Impossible
    }

    private fun plainText(
        from: FieldType,
        value: JsonNode,
        options: List<OptionRef>,
        userNames: Map<UUID, String>,
    ): String? =
        when (from) {
            FieldType.TEXT -> textOf(value)
            FieldType.NUMBER -> numberOf(value)?.toPlainString()
            FieldType.DATE -> dateOf(value)?.toString()
            FieldType.BOOLEAN -> value.takeIf { it.isBoolean }?.let { "${it.booleanValue()}" }
            FieldType.SELECT -> optionOf(value, options)?.name
            FieldType.MULTI_SELECT -> optionsOf(value, options)?.joinToString(", ") { it.name }
            FieldType.USER -> uuidOf(value)?.let(userNames::get)
        }

    /** Nur die ausgeschriebene Form: `1e2`, `007` oder `1,5` sind eher eine Kennung oder anders gemeint. */
    private fun exactNumber(value: JsonNode): BigDecimal? = textOf(value)?.takeIf(EXACT_NUMBER::matches)?.let { normalized(BigDecimal(it)) }

    private fun booleanNode(value: JsonNode): JsonNode? = textOf(value)?.toBooleanStrictOrNull()?.let(JsonNodeFactory.instance::booleanNode)

    private fun singleOption(
        value: JsonNode,
        options: List<OptionRef>,
    ): JsonNode? = optionsOf(value, options)?.singleOrNull()?.let(::optionNode)

    /** Bei gleichem Namen geht eine wählbare Auswahl vor einer archivierten. */
    private fun optionNamed(
        value: JsonNode,
        options: List<OptionRef>,
    ): Converted {
        val name = textOf(value) ?: return Converted.Impossible
        val option = options.filter { it.name == name }.minWithOrNull(compareBy<OptionRef> { it.archived }.then(OPTION_ORDER))
        return when {
            option != null -> Converted.Value(optionNode(option))
            isOptionName(name) -> Converted.MissingOption(name)
            else -> Converted.Impossible
        }
    }

    private fun isOptionName(name: String) = name == name.trim() && !isEmptyText(name) && codePoints(name) <= MAX_OPTION_NAME
}
