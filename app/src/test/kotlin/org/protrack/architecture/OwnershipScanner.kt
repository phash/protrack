package org.protrack.architecture

import org.protrack.architecture.OwnershipViolation.Rule
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.relativeTo

data class OwnershipViolation(
    val file: String,
    val rule: Rule,
    val module: String,
    val objectName: String,
) {
    enum class Rule {
        WRITE_FOREIGN_TABLE,
        READ_FOREIGN_TABLE,
        READ_FOREIGN_VIEW,
        SQL_OUTSIDE_INTERNAL,
        ENGINE_TABLE,
        FOREIGN_KEY_WITHOUT_RESTRICT,
    }
}

/**
 * Checks table ownership (plan, section "Besitzprüfung"): the folder `db/migration/<module>/` that creates a table
 * or view determines its owner; no module writes or reads foreign tables, only `query` reads foreign views.
 */
class OwnershipScanner(
    private val kotlinRoot: Path,
    private val migrationRoot: Path,
    // project -> v_identity_group_member_v1: ProjectAccess liest dieselben Views wie die Rechteprüfung in SQL (Plan S1-1b,
    // Aufgabe 4).
    private val viewReadExceptions: Set<String> =
        setOf(
            "workitem -> v_project_security_level_v1",
            "workflow -> v_workitem_item_v1",
            "project -> v_identity_group_member_v1",
        ),
) {
    private data class Created(
        val name: String,
        val module: String,
        val isView: Boolean,
    )

    private data class Source(
        val file: String,
        val module: String,
        val sql: String,
    )

    /** Name of the table or view -> owning module. Throws IllegalStateException if two modules create the same name. */
    fun owners(): Map<String, String> {
        val owners = linkedMapOf<String, String>()
        for (created in created()) {
            val previous = owners.putIfAbsent(created.name, created.module)
            check(previous == null || previous == created.module) {
                "Table or view '${created.name}' is created by modules $previous and ${created.module}"
            }
        }
        return owners
    }

    fun views(): Set<String> = created().filter { it.isView }.map { it.name }.toSet()

    fun violations(): List<OwnershipViolation> {
        val owners = owners()
        val views = views()
        val result = linkedSetOf<OwnershipViolation>()
        for (source in migrationSources() + kotlinSources(result)) {
            for (identifier in IDENTIFIER.findAll(source.sql)) {
                val name = identifier.value.lowercase()
                val rule =
                    if (name.startsWith("act_") || name.startsWith("flw_")) {
                        Rule.ENGINE_TABLE
                    } else {
                        foreignRule(source, identifier, name, owners, views) ?: continue
                    }
                result += OwnershipViolation(source.file, rule, source.module, name)
            }
        }
        return result.toList()
    }

    private fun foreignRule(
        source: Source,
        identifier: MatchResult,
        name: String,
        owners: Map<String, String>,
        views: Set<String>,
    ): Rule? {
        val owner = owners[name] ?: return null
        if (owner == source.module) return null
        val start = identifier.range.first
        val end = identifier.range.last + 1
        val before = source.sql.substring(maxOf(0, start - CONTEXT), start)
        val after = source.sql.substring(end, minOf(source.sql.length, end + CONTEXT))
        return when {
            REFERENCES_BEFORE.containsMatchIn(before) -> {
                if (ON_DELETE_RESTRICT_AFTER.containsMatchIn(after)) null else Rule.FOREIGN_KEY_WITHOUT_RESTRICT
            }

            name in views -> {
                if (source.module == "query" || "${source.module} -> $name" in viewReadExceptions) null else Rule.READ_FOREIGN_VIEW
            }

            WRITE_BEFORE.containsMatchIn(before) -> {
                Rule.WRITE_FOREIGN_TABLE
            }

            else -> {
                Rule.READ_FOREIGN_TABLE
            }
        }
    }

    private fun created(): List<Created> =
        migrationSources().flatMap { source ->
            CREATE.findAll(source.sql).map {
                Created(it.groupValues[2].lowercase(), source.module, it.groupValues[1].equals("VIEW", ignoreCase = true))
            }
        }

    private fun migrationSources(): List<Source> =
        files(migrationRoot, "sql").map { (relative, file) ->
            Source(relative, moduleOf(relative), stripSqlComments(file.readText()))
        }

    private fun kotlinSources(result: MutableSet<OwnershipViolation>): List<Source> =
        files(kotlinRoot, "kt").mapNotNull { (relative, file) ->
            val sqlLiterals = stringLiterals(file.readText()).filter { SQL_LITERAL.containsMatchIn(it) }
            if (sqlLiterals.isEmpty()) return@mapNotNull null
            val module = moduleOf(relative)
            if ("internal" !in relative.split('/').dropLast(1)) {
                result += OwnershipViolation(relative, Rule.SQL_OUTSIDE_INTERNAL, module, "")
            }
            Source(relative, module, sqlLiterals.joinToString(" "))
        }

    private fun files(
        base: Path,
        extension: String,
    ): List<Pair<String, Path>> {
        if (!base.isDirectory()) return emptyList()
        return Files.walk(base).use { paths ->
            paths
                .filter { it.isRegularFile() && it.extension == extension }
                .map { it.relativeTo(base).invariantSeparatorsPathString to it }
                .toList()
                .sortedBy { it.first }
        }
    }

    private fun moduleOf(relative: String): String = if ('/' in relative) relative.substringBefore('/') else ""

    private companion object {
        const val CONTEXT = 200
        val IDENTIFIER = Regex("[A-Za-z_][A-Za-z0-9_]*")
        val CREATE =
            Regex(
                """\bCREATE\s+(?:OR\s+REPLACE\s+)?(TABLE|VIEW)\s+(?:IF\s+NOT\s+EXISTS\s+)?([A-Za-z_][A-Za-z0-9_]*)""",
                RegexOption.IGNORE_CASE,
            )
        val SQL_LITERAL =
            Regex(
                """\b(SELECT\b[\s\S]*\bFROM\b|INSERT\s+INTO|UPDATE\s+\w+\s+SET|DELETE\s+FROM|MERGE\s+INTO|TRUNCATE\b|""" +
                    """CREATE\s+(TABLE|VIEW|INDEX)|ALTER\s+TABLE|DROP\s+(TABLE|VIEW))""",
                RegexOption.IGNORE_CASE,
            )
        val REFERENCES_BEFORE = Regex("""\bREFERENCES\s+$""", RegexOption.IGNORE_CASE)
        val ON_DELETE_RESTRICT_AFTER = Regex("""^\s*(\([^)]*\))?\s*ON\s+DELETE\s+RESTRICT\b""", RegexOption.IGNORE_CASE)
        val WRITE_BEFORE =
            Regex(
                """\b(INSERT\s+INTO|UPDATE|DELETE\s+FROM|MERGE\s+INTO|TRUNCATE(\s+TABLE)?|""" +
                    """ALTER\s+TABLE(\s+IF\s+EXISTS)?(\s+ONLY)?|DROP\s+TABLE(\s+IF\s+EXISTS)?)\s+$""",
                RegexOption.IGNORE_CASE,
            )

        /** Removes `-- …` and `/* … */` comments; single-quoted string literals stay untouched. */
        fun stripSqlComments(text: String): String {
            val out = StringBuilder(text.length)
            var i = 0
            while (i < text.length) {
                when {
                    text.startsWith("--", i) -> {
                        val end = text.indexOf('\n', i)
                        i = if (end < 0) text.length else end
                    }

                    text.startsWith("/*", i) -> {
                        val end = text.indexOf("*/", i + 2)
                        i = if (end < 0) text.length else end + 2
                        out.append(' ')
                    }

                    text[i] == '\'' -> {
                        val end = text.indexOf('\'', i + 1)
                        val stop = if (end < 0) text.length else end + 1
                        out.append(text, i, stop)
                        i = stop
                    }

                    else -> {
                        out.append(text[i++])
                    }
                }
            }
            return out.toString()
        }

        /** Contents of the string literals (`"…"` and `"""…"""`) of a Kotlin file, skipping comments and char literals. */
        fun stringLiterals(text: String): List<String> {
            val literals = mutableListOf<String>()
            var i = 0
            while (i < text.length) {
                when {
                    text.startsWith("//", i) -> {
                        val end = text.indexOf('\n', i)
                        i = if (end < 0) text.length else end
                    }

                    text.startsWith("/*", i) -> {
                        val end = text.indexOf("*/", i + 2)
                        i = if (end < 0) text.length else end + 2
                    }

                    text.startsWith("\"\"\"", i) -> {
                        val end = text.indexOf("\"\"\"", i + 3)
                        val stop = if (end < 0) text.length else end
                        literals += text.substring(i + 3, stop)
                        i = if (end < 0) text.length else end + 3
                    }

                    text[i] == '"' -> {
                        var j = i + 1
                        while (j < text.length && text[j] != '"' && text[j] != '\n') {
                            j += if (text[j] == '\\') 2 else 1
                        }
                        literals += text.substring(i + 1, minOf(j, text.length))
                        i = j + 1
                    }

                    text[i] == '\'' -> {
                        var j = i + 1
                        while (j < text.length && text[j] != '\'' && text[j] != '\n') {
                            j += if (text[j] == '\\') 2 else 1
                        }
                        i = j + 1
                    }

                    else -> {
                        i++
                    }
                }
            }
            return literals
        }
    }
}
