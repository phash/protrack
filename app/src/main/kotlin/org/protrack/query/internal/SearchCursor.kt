package org.protrack.query.internal

import org.protrack.query.QueryException
import java.math.BigDecimal
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

/** Art eines Sortierwerts im Cursor. */
internal enum class SortValue { INTEGER, RANK, TEXT }

/**
 * Cursor einer Trefferliste (Spec S1-5 5.5): Prüfsumme über Geltungsbereich, Bedingung und Sortierung, dann die Sortierwerte der
 * letzten Zeile. Er ist nicht signiert und gibt keine Rechte: Die prüft jede Seite neu. Ein selbst gebauter Cursor verschiebt nur
 * den Anfang der Seite.
 */
internal object SearchCursor {
    private const val CHECKSUM_BYTES = 12

    /** Kommt in keinem Wert vor, denn PostgreSQL speichert das Zeichen nicht. */
    private const val SEPARATOR = '\u0000'
    private const val EMPTY = "-"

    /** Rang mit den sechs Stellen, auf die [QuerySql] rundet. */
    private val RANK = Regex("[0-9]{1,4}\\.[0-9]{6}")

    /** [values] sind die Sortierwerte als Text, in der Reihenfolge von [QuerySql.columns]; null = leeres Feld. */
    fun encode(
        query: CheckedQuery,
        projectId: UUID?,
        values: List<String?>,
    ): String = pack(listOf(checksum(query, projectId)) + values.map { if (it == null) EMPTY else "=$it" })

    /** Werte aus [CheckedQuery.after], null ohne Cursor; `query.cursorInvalid` 400, wenn er unlesbar ist oder nicht zur Abfrage gehört. */
    fun decode(
        query: CheckedQuery,
        projectId: UUID?,
        columns: List<SortColumn>,
    ): List<Any?>? {
        val cursor = query.after ?: return null
        val parts = unpack(cursor)
        if (parts.size != columns.size + 1 || parts[0] != checksum(query, projectId)) throw invalidCursor()
        return columns.zip(parts.drop(1)) { column, part -> value(column, part) }
    }

    private fun value(
        column: SortColumn,
        part: String,
    ): Any? {
        if (part == EMPTY && column.canBeEmpty) return null
        if (!part.startsWith('=')) throw invalidCursor()
        val text = part.substring(1)
        return when (column.value) {
            SortValue.TEXT -> text
            SortValue.INTEGER -> text.toLongOrNull()?.takeIf { "$it" == text }
            SortValue.RANK -> text.takeIf(RANK::matches)?.let(::BigDecimal)
        } ?: throw invalidCursor()
    }

    private fun pack(parts: List<String>): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(parts.joinToString("$SEPARATOR").toByteArray())

    /** Nur die eine Schreibweise, die [pack] erzeugt; Base64 und UTF-8 läsen sonst mehrere als dasselbe. */
    private fun unpack(cursor: String): List<String> {
        val parts =
            try {
                String(Base64.getUrlDecoder().decode(cursor), Charsets.UTF_8).split(SEPARATOR)
            } catch (_: IllegalArgumentException) {
                throw invalidCursor()
            }
        return parts.takeIf { pack(it) == cursor } ?: throw invalidCursor()
    }

    /** Hängt an der Schreibweise der geprüften Knoten; ein Cursor überlebt eine neue Version des Servers also nicht immer. */
    private fun checksum(
        query: CheckedQuery,
        projectId: UUID?,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$projectId\n${query.sort}\n${query.where}".toByteArray())
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.copyOf(CHECKSUM_BYTES))
    }

    private fun invalidCursor() = QueryException("query.cursorInvalid", 400, "after")
}
