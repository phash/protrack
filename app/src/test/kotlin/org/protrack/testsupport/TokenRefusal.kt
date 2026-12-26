package org.protrack.testsupport

import org.assertj.core.api.Assertions.catchThrowable
import org.protrack.project.PermissionAction
import org.protrack.project.RefusalCause
import org.protrack.project.TokenForbiddenException

/** Ursache und fehlende Aktion, an denen ein Agent scheitert; null ohne Fehler, jeder andere Fehler geht weiter. */
fun tokenRefusal(block: () -> Unit): Pair<RefusalCause, PermissionAction>? =
    when (val e = catchThrowable { block() }) {
        null -> null
        is TokenForbiddenException -> e.reason to e.action
        else -> throw e
    }
