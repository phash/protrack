package org.protrack.workitem.internal

import org.protrack.workitem.WorkItemException

/** PostgreSQL speichert U+0000 nicht. */
internal fun checkStorable(text: String) {
    if ('\u0000' in text) throw requestInvalid()
}

/** Zeichen wie `char_length` in PostgreSQL, nicht UTF-16-Einheiten. */
internal fun codePoints(text: String) = text.codePointCount(0, text.length)

/** Leer ist auch ein Text nur aus Leerraum und Steuerzeichen. */
internal fun isEmptyText(text: String) = text.all { it.isWhitespace() || it.isISOControl() }

internal fun forbidden() = WorkItemException("auth.forbidden", 403)

internal fun requestInvalid() = WorkItemException("request.invalid", 400)
