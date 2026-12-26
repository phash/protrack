package org.protrack.query.internal

/** Wort mit `://`, wahlweise mit `-` davor. */
private val ADDRESS = Regex("(?U)(?<!\\S)(-?)(\\S*://\\S*)")

/** Satz- und Auszeichnungszeichen am Ende eines Worts; dieselbe Regel wie `work_item_search_words` in V0027. */
private val WORD_END = Regex("(?U)([.,;:!?)\\]*_'\"]{1,5})(\\s|$)")

/**
 * Suchtext für `websearch_to_tsquery` passend zum Volltext aus V0027. Wie dort wird `<` Leerraum, `](` geteilt und das Satzzeichen vom
 * Wort getrennt, auch in Anführungszeichen; sonst fände ein Text sich selbst nicht. Eine Adresse außerhalb von Anführungszeichen
 * kommt in solche: PostgreSQL läse dort das Schema als eigenes Wort, das im Volltext nie steht.
 */
internal fun searchText(text: String): String =
    text
        .replace('<', ' ')
        .replace("](", "] (")
        .split('"')
        .mapIndexed { i, part -> WORD_END.replace(part, " $1$2").let { if (i % 2 == 0) quoteAddresses(it) else it } }
        .joinToString("\"")

private fun quoteAddresses(text: String): String =
    ADDRESS.replace(text) { match ->
        val (minus, address) = match.destructured
        "$minus\"${address.trimEnd('>')}\""
    }
