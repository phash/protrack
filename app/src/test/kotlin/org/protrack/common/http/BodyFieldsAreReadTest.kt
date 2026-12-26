package org.protrack.common.http

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.rootDir
import kotlin.io.path.extension
import kotlin.io.path.readText
import kotlin.io.path.walk

/**
 * Ein Feld im [BodySchema], das niemand liest, nähme der Server an und verwürfe es still. Der Test sucht im Quelltext zu jedem Feld eine
 * Stelle, die es benutzt; ob sie den Wert richtig liest, prüfen die Tests der Leser.
 */
class BodyFieldsAreReadTest {
    private class Declaration(
        val name: String,
        val parent: String,
        val text: String,
    ) {
        val fields = fieldsIn(text)
    }

    private fun declarations(source: String) =
        DECLARATION.findAll(source).map { Declaration(it.groupValues[1], it.groupValues[2], it.value) }.toList()

    private fun unread(sources: List<String>): List<String> {
        val all = sources.joinToString("\n")
        val declarations = declarations(all)
        return declarations.flatMap { owner ->
            // Benutzt wird ein Feld auch über die Oberklasse, eine Unterklasse oder einen Parameter dieser Art.
            val related = declarations.filter { it === owner || it.parent == owner.name || it.name == owner.parent }
            val types = related.joinToString("|") { it.name }
            val parameters = Regex("(\\w+): (?:$types)\\b").findAll(all).map { it.groupValues[1] }
            val names = (parameters + types).joinToString("|")
            val unused =
                owner.fields.filterNot { field ->
                    "[$field]" in owner.text || Regex("\\b(?:$names)\\.$field\\b").containsMatchIn(all)
                }
            unused.map { "${owner.name}.$it" }
        }
    }

    @Test
    fun `every field of every schema is used`() {
        val files = rootDir.resolve("app/src/main/kotlin").walk().filter { it.extension == "kt" }
        val sources = files.map { it.readText() }.toList()
        // Kein Feld steht außerhalb einer Deklaration, die der Test erkennt.
        val found = sources.flatMap(::declarations).flatMap { it.fields }
        assertThat(found).hasSizeGreaterThan(50).containsExactlyInAnyOrderElementsOf(sources.flatMap(::fieldsIn))
        assertThat(unread(sources)).isEmpty()
    }

    @Test
    fun `a field that is only declared is found`() {
        val schema =
            """
            |object A : BodySchema("A") {
            |    val used = required("used", TEXT)
            |    val lost =
            |        optional("lost", TEXT)
            |}
            """.trimMargin()
        assertThat(unread(listOf(schema, "body[A.used]; body[B.lost]"))).containsExactly("A.lost")
    }

    private companion object {
        val FIELD =
            Regex(
                """^    (?:override )?val (\w+)(?:: [^=]+)? =\s+(?:required|nullable|optional|withDefault|changeable)\(""",
                RegexOption.MULTILINE,
            )
        val DECLARATION =
            Regex(
                """^(?:\w+ )*(?:object|class) (\w+)(?:\([^{]*?\))? : (\w+)\([^\n]*?(?:\{$.*?^}$|$)""",
                setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL),
            )

        fun fieldsIn(text: String) = FIELD.findAll(text).map { it.groupValues[1] }.toList()
    }
}
