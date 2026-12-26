package org.protrack.workitem.internal

import org.protrack.common.dateOf
import org.protrack.common.http.BodyField
import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType
import org.protrack.common.idOf
import org.protrack.common.isEmptyText
import org.protrack.common.isStorable
import org.protrack.common.normalized
import org.protrack.workitem.FieldType
import org.protrack.workitem.FieldValidation
import org.protrack.workitem.OptionRef
import org.protrack.workitem.WorkItemException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

private const val MAX_TEXT = 2_000
private val NODES = JsonNodeFactory.instance

/** Zahl, wie sie im JSON steht; ihre Stellen prüft [FieldValues]. */
private val NUMBER = BodyType.JSON.map(mapOf("type" to "number")) { it }
private val DAY = BodyType.TEXT.map(mapOf("format" to "date")) { it }

/** Aufbau der Prüfungen je Datentyp. Gelesen werden sie hier und nicht mit `JsonBody`, weil jeder Fehler `field.validationInvalid` ist. */
object TextValidation : BodySchema("TextValidation") {
    val maxLength = optional("maxLength", BodyType.INT.map(mapOf("minimum" to 1, "maximum" to MAX_TEXT)) { it })
}

object NumberValidation : BodySchema("NumberValidation") {
    val min = optional("min", NUMBER)
    val max = optional("max", NUMBER)
}

object DateValidation : BodySchema("DateValidation") {
    val earliest = optional("earliest", DAY)
    val latest = optional("latest", DAY)
}

/** Reihenfolge der Auswahlwerte; die ID entscheidet bei gleicher Position, damit derselbe Wert immer gleich aussieht. */
internal val OPTION_ORDER = compareBy<OptionRef>({ it.position }, { "${it.id}" })

/**
 * Prüft Werte freier Felder und bringt sie in die Form, in der sie in `work_item.custom` stehen (Spec S1-2b 5). Ohne
 * Datenbank; jede unzulässige Eingabe endet in einer [WorkItemException].
 *
 * Normalform einer Zahl: ausgeschrieben, ohne Exponent und ohne Nullen am Ende der Nachkommastellen (`1e2` wird `100`,
 * `1.50` wird `1.5`, `-0.0` wird `0`). PostgreSQL speichert Zahlen in `jsonb` als `numeric` und behält Nullen am Ende;
 * in dieser Form kommt daher genau derselbe Text zurück. Ganze Zahlen sind Ganzzahlknoten wie nach dem Lesen, so dass
 * geschriebener und gelesener Wert auch als [JsonNode] gleich sind.
 *
 * Der Aufrufer muss Kommazahlen als `BigDecimal` lesen (`JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS`), aus der Anfrage wie
 * aus der Datenbank; `application.yaml` stellt das für den gemeinsamen `JsonMapper` ein. Jackson liest sie sonst als `double`;
 * solche Knoten gelten hier als ungültig, denn ihre Stellen sind womöglich schon verändert. Bei einem Exponenten, den
 * `BigDecimal` nicht fasst (`1e2147483648`), wirft Jackson mit dieser Einstellung eine rohe `NumberFormatException`; für
 * Anfragen macht `web.JsonBodyConverter` daraus 400 `request.invalid`.
 */
object FieldValues {
    /**
     * Wert in Normalform oder null, wenn [input] leer ist (`null`, Text nur aus Leerraum, leere Liste); sonst 400
     * `field.valueInvalid`. [current] ist der bisherige Wert des Felds: Eine archivierte Auswahl ist nur gültig, wenn sie
     * schon darin steht. Ob ein Konto das Ticket sehen darf, prüft der Aufrufer. [validation] gehört zu [type] oder ist
     * [FieldValidation.None].
     */
    fun parse(
        type: FieldType,
        validation: FieldValidation,
        options: List<OptionRef>,
        input: JsonNode,
        current: JsonNode?,
    ): JsonNode? {
        if (isEmpty(type, input)) return null
        val value =
            when (type) {
                FieldType.TEXT -> {
                    textOf(input)?.takeIf { fits(it, limits(validation)) }?.let(NODES::stringNode)
                }

                FieldType.NUMBER -> {
                    numberOf(input)?.takeIf { fits(it, limits(validation)) }?.let(::numberNode)
                }

                FieldType.DATE -> {
                    dateOf(input)?.takeIf { fits(it, limits(validation)) }?.let { NODES.stringNode("$it") }
                }

                FieldType.BOOLEAN -> {
                    input.takeIf { it.isBoolean }
                }

                FieldType.SELECT -> {
                    optionOf(input, options)?.takeIf { isSelectable(it, current) }?.let(::optionNode)
                }

                FieldType.MULTI_SELECT -> {
                    optionsOf(input, options)?.takeIf { chosen -> chosen.all { isSelectable(it, current) } }?.let(::optionsNode)
                }

                FieldType.USER -> {
                    uuidOf(input)?.let { NODES.stringNode("$it") }
                }
            }
        return value ?: throw valueInvalid()
    }

    /**
     * Prüfung zu [type] aus JSON mit den Feldern `maxLength`, `min` und `max` oder `earliest` und `latest`; ein fehlendes
     * Feld, `null` und ein fehlendes [json] heißen „keine Grenze“. Unbekannte Felder, falsche Formen, Grenzen außerhalb des
     * Datentyps und ein leerer Bereich sind 400 `field.validationInvalid`.
     */
    fun readValidation(
        type: FieldType,
        json: JsonNode?,
    ): FieldValidation {
        val node = if (json == null || json.isNull || json.isMissingNode) NODES.objectNode() else json
        val names =
            when (type) {
                FieldType.TEXT -> TextValidation.fieldNames
                FieldType.NUMBER -> NumberValidation.fieldNames
                FieldType.DATE -> DateValidation.fieldNames
                else -> emptySet()
            }
        if (!node.isObject || !names.containsAll(node.propertyNames())) throw validationInvalid()
        return when (type) {
            FieldType.TEXT -> {
                FieldValidation.Text(limit(node, TextValidation.maxLength, ::lengthOf))
            }

            FieldType.NUMBER -> {
                FieldValidation
                    .Number(limit(node, NumberValidation.min, ::numberOf), limit(node, NumberValidation.max, ::numberOf))
                    .also { checkRange(it.min, it.max) }
            }

            FieldType.DATE -> {
                FieldValidation
                    .Date(limit(node, DateValidation.earliest, ::dateOf), limit(node, DateValidation.latest, ::dateOf))
                    .also { checkRange(it.earliest, it.latest) }
            }

            else -> {
                FieldValidation.None
            }
        }
    }

    /** Gegenstück zu [readValidation]; nur gesetzte Grenzen stehen im Ergebnis. */
    fun writeValidation(validation: FieldValidation): JsonNode {
        val node = NODES.objectNode()
        when (validation) {
            is FieldValidation.Text -> {
                validation.maxLength?.let { node.put(TextValidation.maxLength.name, it) }
            }

            is FieldValidation.Number -> {
                validation.min?.let { node.set(NumberValidation.min.name, numberNode(it)) }
                validation.max?.let { node.set(NumberValidation.max.name, numberNode(it)) }
            }

            is FieldValidation.Date -> {
                validation.earliest?.let { node.put(DateValidation.earliest.name, "$it") }
                validation.latest?.let { node.put(DateValidation.latest.name, "$it") }
            }

            FieldValidation.None -> {}
        }
        return node
    }

    private fun isEmpty(
        type: FieldType,
        input: JsonNode,
    ) = when {
        input.isNull || input.isMissingNode -> true
        type == FieldType.TEXT -> textOf(input)?.let(::isEmptyText) ?: false
        type == FieldType.MULTI_SELECT -> input.isArray && input.isEmpty
        else -> false
    }

    /** Eine Prüfung, die nicht zum Datentyp gehört, ist ein Programmierfehler und darf nicht still entfallen. */
    private inline fun <reified T : FieldValidation> limits(validation: FieldValidation): T? =
        if (validation == FieldValidation.None) null else validation as T

    private fun fits(
        text: String,
        limits: FieldValidation.Text?,
    ) = codePoints(text) <= (limits?.maxLength ?: MAX_TEXT).coerceAtMost(MAX_TEXT)

    private fun fits(
        number: BigDecimal,
        limits: FieldValidation.Number?,
    ) = isWithin(number, limits?.min, limits?.max)

    private fun fits(
        date: LocalDate,
        limits: FieldValidation.Date?,
    ) = isWithin(date, limits?.earliest, limits?.latest)

    private fun <T : Comparable<T>> isWithin(
        value: T,
        min: T?,
        max: T?,
    ) = (min == null || value >= min) && (max == null || value <= max)

    private fun isSelectable(
        option: OptionRef,
        current: JsonNode?,
    ) = !option.archived || currentIds(current).any { it == option.id }

    private fun currentIds(current: JsonNode?): List<UUID> =
        when {
            current == null -> emptyList()
            current.isArray -> current.mapNotNull(::uuidOf)
            else -> listOfNotNull(uuidOf(current))
        }

    private fun <T : Any> limit(
        node: JsonNode,
        field: BodyField<*>,
        read: (JsonNode) -> T?,
    ): T? = node.get(field.name)?.takeUnless { it.isNull }?.let { read(it) ?: throw validationInvalid() }

    private fun lengthOf(node: JsonNode): Int? =
        node.takeIf { it.isIntegralNumber && it.canConvertToInt() }?.intValue()?.takeIf { it in 1..MAX_TEXT }

    private fun <T : Comparable<T>> checkRange(
        min: T?,
        max: T?,
    ) {
        if (min != null && max != null && min > max) throw validationInvalid()
    }

    private fun validationInvalid() = WorkItemException("field.validationInvalid", 400)
}

/** Text, den PostgreSQL speichern kann, sonst null. */
internal fun textOf(node: JsonNode): String? = node.takeIf { it.isString }?.stringValue()?.takeIf(::isStorable)

/** Text als Wert eines Textfelds; null, wenn er leer oder zu lang ist. */
internal fun textNode(text: String): JsonNode? =
    text.takeIf { isStorable(it) && !isEmptyText(it) && codePoints(it) <= MAX_TEXT }?.let(NODES::stringNode)

/** Zahl in Normalform; null, wenn der Knoten keine genaue Zahl ist oder zu viele Stellen hat. */
internal fun numberOf(node: JsonNode): BigDecimal? =
    node.takeIf { it.isIntegralNumber || it.isBigDecimal }?.decimalValue()?.let(::normalized)

/** Knoten zu einer Zahl in Normalform, von derselben Art wie nach dem Lesen aus JSON. */
internal fun numberNode(number: BigDecimal): JsonNode {
    if (number.scale() > 0) return NODES.numberNode(number)
    val long = number.longValueExact()
    return if (long in Int.MIN_VALUE..Int.MAX_VALUE) NODES.numberNode(long.toInt()) else NODES.numberNode(long)
}

/** Tag wie bei [org.protrack.common.dateOf]; null, wenn der Knoten kein Text ist. */
internal fun dateOf(node: JsonNode): LocalDate? = node.takeIf { it.isString }?.stringValue()?.let(::dateOf)

internal fun uuidOf(node: JsonNode): UUID? = node.takeIf { it.isString }?.stringValue()?.let(::idOf)

/** Auswahl zur ID im Knoten, auch eine archivierte; null, wenn es sie nicht gibt. */
internal fun optionOf(
    node: JsonNode,
    options: List<OptionRef>,
): OptionRef? = uuidOf(node)?.let { id -> options.find { it.id == id } }

/** Auswahlwerte zur Liste im Knoten in fester Reihenfolge; null bei einem unbekannten oder doppelten. */
internal fun optionsOf(
    node: JsonNode,
    options: List<OptionRef>,
): List<OptionRef>? {
    if (!node.isArray || node.size() > options.size) return null
    val found = node.toList().map { optionOf(it, options) ?: return null }
    return found.takeIf { it.distinct().size == it.size }?.sortedWith(OPTION_ORDER)
}

internal fun optionNode(option: OptionRef): JsonNode = NODES.stringNode("${option.id}")

internal fun optionsNode(options: List<OptionRef>): JsonNode = NODES.arrayNode().apply { options.forEach { add(optionNode(it)) } }
