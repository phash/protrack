package org.protrack.workitem.internal

import org.protrack.workitem.WorkItemException
import java.util.UUID

private val ID = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

/** ID in der Form 8-4-4-4-12 oder null; `UUID.fromString` nähme auch `1-1-1-1-1`. */
internal fun idOf(raw: String): UUID? = raw.takeIf(ID::matches)?.let(UUID::fromString)

/** U+0000 und halbe Ersatzpaare speichert PostgreSQL nicht. */
internal fun isStorable(text: String) = text.codePoints().noneMatch { it == 0 || it in Char.MIN_SURROGATE.code..Char.MAX_SURROGATE.code }

/** 400 `request.invalid`, wenn der Text nicht [isStorable] ist. */
internal fun checkStorable(text: String) {
    if (!isStorable(text)) throw requestInvalid()
}

/** Zeichen wie `char_length` in PostgreSQL, nicht UTF-16-Einheiten. */
internal fun codePoints(text: String) = text.codePointCount(0, text.length)

/** Leer ist auch ein Text nur aus Leerraum und Steuerzeichen. */
internal fun isEmptyText(text: String) = text.all { it.isWhitespace() || it.isISOControl() }

internal fun forbidden() = WorkItemException("auth.forbidden", 403)

internal fun requestInvalid() = WorkItemException("request.invalid", 400)

internal fun valueInvalid() = WorkItemException("field.valueInvalid", 400)
