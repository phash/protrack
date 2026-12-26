package org.protrack.common.http

import org.protrack.common.idOf
import org.protrack.common.isStorable
import tools.jackson.core.JsonParser
import tools.jackson.databind.DeserializationContext
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ValueDeserializer
import tools.jackson.databind.annotation.JsonDeserialize
import tools.jackson.databind.node.JsonNodeFactory
import java.util.UUID

/**
 * Art eines Werts im Körper einer Anfrage. [read] liest ihn oder wirft 400 `request.invalid`; [schema] beschreibt dasselbe als JSON Schema.
 * Wo darin ein Objekt steht, steht unter [BodySchema.OBJECT] sein [BodySchema] oder [BodyUnion].
 */
class BodyType<T : Any>(
    val schema: Map<String, Any>,
    val read: (JsonNode) -> T,
) {
    /** Derselbe Wert in der Form [convert]; null und [IllegalArgumentException] heißen ungültig. [more] ergänzt die Beschreibung. */
    fun <R : Any> map(
        more: Map<String, Any> = emptyMap(),
        convert: (T) -> R?,
    ): BodyType<R> =
        BodyType(schema + more) {
            val value = read(it)
            try {
                convert(value)
            } catch (e: IllegalArgumentException) {
                null
            } ?: throw invalidRequest()
        }

    /** Nennt Grenzen, die der Dienst prüft und mit seinem eigenen Fehler ablehnt; gelesen wird wie zuvor. */
    fun limited(vararg limits: Pair<String, Any>): BodyType<T> = BodyType(schema + limits, read)

    companion object {
        val TEXT: BodyType<String> =
            BodyType(mapOf("type" to "string")) { node ->
                node.takeIf { it.isString }?.stringValue()?.takeIf(::isStorable) ?: throw invalidRequest()
            }

        val ID: BodyType<UUID> = TEXT.map(mapOf("format" to "uuid"), ::idOf)

        val LONG: BodyType<Long> =
            BodyType(mapOf("type" to "integer", "format" to "int64")) {
                if (!it.isIntegralNumber || !it.canConvertToLong()) throw invalidRequest()
                it.longValue()
            }

        val INT: BodyType<Int> =
            LONG.map(mapOf("format" to "int32")) { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else null }

        val FLAG: BodyType<Boolean> =
            BodyType(mapOf("type" to "boolean")) { if (it.isBoolean) it.booleanValue() else throw invalidRequest() }

        /** Beliebiges JSON, das der Dienst prüft. */
        val JSON: BodyType<JsonNode> = BodyType(emptyMap()) { it }

        /**
         * Abbildung von ID auf Wert. Ein `null` als Wert bleibt als JSON-`null` stehen; zwei Schreibweisen derselben ID sind ungültig.
         */
        val VALUES: BodyType<Map<UUID, JsonNode>> =
            BodyType(
                mapOf("type" to "object", "propertyNames" to ID.schema, "additionalProperties" to emptyMap<String, Any>()),
            ) { node ->
                if (!node.isObject) throw invalidRequest()
                val byId = node.properties().associate { (id, value) -> (idOf(id) ?: throw invalidRequest()) to value }
                if (byId.size != node.size()) throw invalidRequest()
                byId
            }

        /** Einer der Schlüssel von [byKey]; Groß- und Kleinschreibung zählt. */
        fun <T : Any> oneOf(byKey: Map<String, T>): BodyType<T> = TEXT.map(mapOf("enum" to byKey.keys.toList()), byKey::get)

        fun <T : Any> listOf(items: BodyType<T>): BodyType<List<T>> =
            BodyType(mapOf("type" to "array", "items" to items.schema)) {
                if (!it.isArray) throw invalidRequest()
                it.toList().map(items.read)
            }

        fun objectOf(schema: BodySchema): BodyType<JsonBody> = BodyType(mapOf(BodySchema.OBJECT to schema)) { JsonBody(it, schema) }
    }
}

/** Feld in einem [BodySchema]; nur dessen Fabriken erzeugen eines. */
class BodyField<T> internal constructor(
    val name: String,
    val type: BodyType<*>,
    /** Das Feld muss dastehen. */
    val required: Boolean,
    /** Es darf `null` sein. */
    val nullable: Boolean,
    /** Was gilt, wenn es fehlt, in JSON; null = nicht angegeben. */
    val default: Any?,
    val description: String?,
    /** Bekommt null, wenn das Feld fehlt, sonst den Knoten, auch JSON-`null`. */
    internal val read: (JsonNode?) -> T,
)

/**
 * Aufbau eines Objekts im Körper einer Anfrage und einzige Quelle seiner Felder: [JsonBody] nimmt nur sie an und liest jedes so, wie es hier
 * steht, und die Beschreibung der Schnittstelle nennt dieselben (Spec S1-7 4.7). [schemaName] ist der Name des Schemas dort.
 */
abstract class BodySchema(
    val schemaName: String,
    val about: String? = null,
) {
    private val declared = linkedMapOf<String, BodyField<*>>()

    val allFields: Collection<BodyField<*>> get() = declared.values

    val fieldNames: Set<String> get() = declared.keys

    /** Muss dastehen und einen Wert haben. */
    protected fun <T : Any> required(
        name: String,
        type: BodyType<T>,
        description: String? = null,
    ): BodyField<T> = field(name, type, true, false, null, description) { it?.let(type.read) ?: throw invalidRequest() }

    /** Muss dastehen, darf aber `null` sein. */
    protected fun <T : Any> nullable(
        name: String,
        type: BodyType<T>,
        description: String? = null,
    ): BodyField<T?> = field(name, type, true, true, null, description) { given(it ?: throw invalidRequest(), type) }

    /** Darf fehlen; `null` heißt dasselbe. */
    protected fun <T : Any> optional(
        name: String,
        type: BodyType<T>,
        description: String? = null,
    ): BodyField<T?> = field(name, type, false, true, null, description) { given(it, type) }

    /** Darf fehlen, dann gilt [value], in JSON [shown]; `null` heißt nur mit [nullable] dasselbe und ist sonst ungültig. */
    protected fun <T : Any> withDefault(
        name: String,
        type: BodyType<T>,
        value: T,
        shown: Any = value,
        nullable: Boolean = false,
        description: String? = null,
    ): BodyField<T> =
        field(name, type, false, nullable, shown, description) {
            if (it == null || (nullable && it.isNull)) value else type.read(it)
        }

    /** Darf fehlen, aber nicht `null` sein. Fehlen heißt etwas Eigenes; wer liest, fragt vorher [JsonBody.has]. */
    protected fun <T : Any> changeable(
        name: String,
        type: BodyType<T>,
        description: String? = null,
    ): BodyField<T> =
        field(name, type, false, false, null, description) { type.read(checkNotNull(it) { "$name is missing; ask has() first" }) }

    private fun <T : Any> given(
        node: JsonNode?,
        type: BodyType<T>,
    ): T? = node?.takeUnless { it.isNull }?.let(type.read)

    private fun <T> field(
        name: String,
        type: BodyType<*>,
        required: Boolean,
        nullable: Boolean,
        default: Any?,
        description: String?,
        read: (JsonNode?) -> T,
    ): BodyField<T> =
        BodyField(name, type, required, nullable, default, description, read).also {
            check(declared.put(name, it) == null) { "$name is declared twice in $schemaName" }
        }

    companion object {
        /** Schlüssel in [BodyType.schema], unter dem ein verschachteltes Objekt steht. */
        const val OBJECT = "\$object"
    }
}

/** Genau eines von mehreren Objekten; unter [BodySchema.OBJECT] steht es wie ein [BodySchema]. [variants] kommt später, weil Bäume sich enthalten. */
abstract class BodyUnion(
    val schemaName: String,
    val about: String?,
    val variants: () -> List<BodySchema>,
)

/**
 * Körper einer Anfrage, schon als JSON gelesen, aber noch nicht geprüft: Ob der Aufrufer das Projekt sieht, steht vor jedem Fehler im Körper.
 * [S] sagt der Beschreibung, was hineingehört, und [read] nimmt nur dieses Schema; beide können nicht auseinanderlaufen.
 */
@JsonDeserialize(using = UnreadBodyDeserializer::class)
class UnreadBody<S : BodySchema>(
    val node: JsonNode,
) {
    fun read(schema: S) = JsonBody(node, schema)
}

/** Auch `null` als ganzer Körper kommt an, wie beim Lesen als [JsonNode]. */
internal class UnreadBodyDeserializer : ValueDeserializer<UnreadBody<*>>() {
    override fun deserialize(
        parser: JsonParser,
        context: DeserializationContext,
    ) = UnreadBody<BodySchema>(context.readTree(parser))

    override fun getNullValue(context: DeserializationContext) = UnreadBody<BodySchema>(JsonNodeFactory.instance.nullNode())
}

/**
 * Objekt im Körper einer Anfrage, das nur die Felder von [schema] kennt. Anders als ein gebundenes Objekt unterscheidet es ein fehlendes Feld
 * von `null` und wandelt keine Werte um (`"5"` ist keine Zahl). Jede Abweichung, auch ein unbekanntes Feld, ist 400 `request.invalid`.
 * Doppelte Felder weist schon das Lesen ab (`fail-on-reading-dup-tree-key`).
 */
class JsonBody(
    private val node: JsonNode,
    private val schema: BodySchema,
) {
    init {
        if (!node.isObject || !schema.fieldNames.containsAll(node.propertyNames())) throw invalidRequest()
    }

    operator fun <T> get(field: BodyField<T>): T {
        check(field in schema.allFields) { "${field.name} does not belong to ${schema.schemaName}" }
        return field.read(node.get(field.name))
    }

    fun has(field: BodyField<*>): Boolean = node.has(field.name)
}
