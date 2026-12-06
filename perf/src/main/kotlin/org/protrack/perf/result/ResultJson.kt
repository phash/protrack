package org.protrack.perf.result

import com.fasterxml.jackson.annotation.JsonInclude
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.MapperFeature
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.cfg.DateTimeFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.nio.file.Files
import java.nio.file.Path

object ResultJson {
    /** Jackson 3, Kotlin module, unknown properties fail, Instant as ISO-8601 text, nulls omitted, indented, field order kept. */
    val mapper: JsonMapper =
        JsonMapper
            .builder()
            .addModule(KotlinModule.Builder().build())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.INDENT_OUTPUT)
            .changeDefaultPropertyInclusion { it.withValueInclusion(JsonInclude.Include.NON_NULL) }
            .build()

    fun read(path: Path): MeasurementResult {
        val result = Files.newInputStream(path).use { mapper.readValue(it, MeasurementResult::class.java) }
        val violations = result.violations()
        require(violations.isEmpty()) { "invalid measurement result $path: ${violations.joinToString("; ")}" }
        return result
    }
}
