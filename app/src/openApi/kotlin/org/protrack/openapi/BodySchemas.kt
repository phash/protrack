package org.protrack.openapi

import org.protrack.common.http.BodyField
import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyUnion

/** JSON als Kotlin-Werte; die Reihenfolge der Schlüssel ist die in der Datei. */
internal typealias Json = Map<String, Any?>

internal fun schemaRef(name: String): Json = mapOf("\$ref" to "#/components/schemas/$name")

/** Übersetzt die [BodySchema] der Leser in JSON Schema; jedes erreichte steht danach in [schemas]. */
internal class BodySchemas {
    val schemas = sortedMapOf<String, Json>()
    private val origins = mutableMapOf<String, Any>()

    /** Verweis auf ein [BodySchema] oder eine [BodyUnion]. */
    fun ref(origin: Any): Json {
        val name = if (origin is BodyUnion) origin.schemaName else (origin as BodySchema).schemaName
        val known = origins.putIfAbsent(name, origin)
        check(known == null || known === origin) { "two schemas are named $name" }
        if (known == null) schemas[name] = if (origin is BodyUnion) unionOf(origin) else objectOf(origin as BodySchema)
        return schemaRef(name)
    }

    private fun objectOf(schema: BodySchema): Json =
        buildMap {
            put("type", "object")
            schema.about?.let { put("description", it) }
            val required = schema.allFields.filter { it.required }.map { it.name }
            if (required.isNotEmpty()) put("required", required)
            put("additionalProperties", false)
            put("properties", schema.allFields.associate { it.name to property(it) })
        }

    private fun unionOf(union: BodyUnion): Json =
        buildMap {
            union.about?.let { put("description", it) }
            put("oneOf", union.variants().map(::ref))
        }

    private fun property(field: BodyField<*>): Json =
        buildMap {
            val value = resolve(field.type.schema)
            putAll(if (field.nullable) orNull(value) else value)
            field.default?.let { put("default", it) }
            field.description?.let { put("description", it) }
        }

    /** Ohne Einschränkung ist `null` schon erlaubt. */
    private fun orNull(schema: Json): Json {
        if (schema.isEmpty()) return schema
        val type = schema["type"] ?: return mapOf("anyOf" to listOf(schema, mapOf("type" to "null")))
        val values = (schema["enum"] as List<*>?)?.let { mapOf("enum" to it + null) }.orEmpty()
        return schema + mapOf("type" to listOf(type, "null")) + values
    }

    private fun resolve(schema: Map<*, *>): Json {
        schema[BodySchema.OBJECT]?.let { return ref(it) }
        return schema.entries.associate { (key, value) -> key as String to resolved(value) }
    }

    private fun resolved(value: Any?): Any? =
        when (value) {
            is Map<*, *> -> resolve(value)
            is List<*> -> value.map(::resolved)
            else -> value
        }
}
