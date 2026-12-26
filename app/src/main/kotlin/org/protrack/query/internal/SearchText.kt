package org.protrack.query.internal

/** Wort mit `://`, wahlweise mit `-` davor. */
private val ADDRESS = Regex("(?U)(?<!\\S)(-?)(\\S*://\\S*)")
private val WORD_END = charArrayOf('.', ',', ';', ':', '!', '?', ')', '>')

/**
 * Suchtext für `websearch_to_tsquery` passend zum Volltext aus V0027. `<` wird wie dort Leerraum, sonst fehlte in einer Wortfolge
 * jedes `<Wort>`. Eine Adresse außerhalb von Anführungszeichen kommt in solche: PostgreSQL läse dort das Schema als eigenes Wort,
 * das im Volltext nie steht.
 */
internal fun searchText(text: String): String =
    text
        .replace('<', ' ')
        .split('"')
        .mapIndexed { i, part -> if (i % 2 == 0) quoteAddresses(part) else part }
        .joinToString("\"")

private fun quoteAddresses(text: String): String =
    ADDRESS.replace(text) { match ->
        val (minus, address) = match.destructured
        "$minus\"${address.trimEnd(*WORD_END)}\""
    }
