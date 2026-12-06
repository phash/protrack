package org.protrack.query.internal

import java.util.Base64
import java.util.UUID

/**
 * Cursor einer Keyset-Seite: Base64-URL ohne Füllzeichen über `N|<number>|<id>` oder `R|<rank>|<id>` (UTF-8).
 * Der Cursor trägt keine Rechte; die Bedingung aus AccessPredicate gilt bei jeder Seite neu.
 */
internal sealed interface KeysetCursor {
    val id: UUID

    fun encode(): String

    data class ByNumber(
        val number: Long,
        override val id: UUID,
    ) : KeysetCursor {
        override fun encode(): String = encodeText("$NUMBER_TAG|$number|$id")
    }

    data class ByRank(
        val rank: String,
        override val id: UUID,
    ) : KeysetCursor {
        override fun encode(): String = encodeText("$RANK_TAG|$rank|$id")
    }

    companion object {
        private const val NUMBER_TAG = "N"
        private const val RANK_TAG = "R"

        fun decodeNumber(cursor: String): ByNumber {
            val (value, id) = split(cursor, NUMBER_TAG)
            val number = requireNotNull(value.toLongOrNull()) { "Invalid cursor: number expected" }
            return ByNumber(number, id)
        }

        fun decodeRank(cursor: String): ByRank {
            val (rank, id) = split(cursor, RANK_TAG)
            return ByRank(rank, id)
        }

        private val ENCODER = Base64.getUrlEncoder().withoutPadding()

        private fun encodeText(text: String): String = ENCODER.encodeToString(text.toByteArray(Charsets.UTF_8))

        /** Liefert (Wert, id) oder wirft IllegalArgumentException, wenn der Cursor nicht lesbar ist oder zu einer anderen Sortierung gehört. */
        private fun split(
            cursor: String,
            tag: String,
        ): Pair<String, UUID> {
            require(cursor.isNotEmpty() && '=' !in cursor) { "Invalid cursor: empty or padded" }
            val text =
                try {
                    String(Base64.getUrlDecoder().decode(cursor), Charsets.UTF_8)
                } catch (e: IllegalArgumentException) {
                    throw IllegalArgumentException("Invalid cursor: not base64url", e)
                }
            require(text.startsWith("$tag|")) { "Invalid cursor: wrong sort order or format" }
            val rest = text.substring(tag.length + 1)
            val separator = rest.lastIndexOf('|')
            require(separator >= 0) { "Invalid cursor: id missing" }
            val id =
                try {
                    UUID.fromString(rest.substring(separator + 1))
                } catch (e: IllegalArgumentException) {
                    throw IllegalArgumentException("Invalid cursor: id is not a UUID", e)
                }
            return rest.substring(0, separator) to id
        }
    }
}
