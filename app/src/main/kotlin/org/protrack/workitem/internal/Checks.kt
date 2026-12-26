package org.protrack.workitem.internal

import org.protrack.common.isStorable
import org.protrack.workitem.WorkItemException

/** 400 `request.invalid`, wenn der Text nicht [isStorable] ist. */
internal fun checkStorable(text: String) {
    if (!isStorable(text)) throw requestInvalid()
}

/** Einträge je Seite, für jede Liste. */
private const val MAX_PAGE = 100

internal fun checkPage(limit: Int) {
    if (limit !in 1..MAX_PAGE) throw requestInvalid()
}

/** Zeichen wie `char_length` in PostgreSQL, nicht UTF-16-Einheiten. */
internal fun codePoints(text: String) = text.codePointCount(0, text.length)

internal fun forbidden() = WorkItemException("auth.forbidden", 403)

internal fun requestInvalid() = WorkItemException("request.invalid", 400)

internal fun valueInvalid() = WorkItemException("field.valueInvalid", 400)
