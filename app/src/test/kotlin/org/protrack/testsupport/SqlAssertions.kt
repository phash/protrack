package org.protrack.testsupport

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowable
import java.sql.SQLException

/** Führt [block] aus und erwartet eine SQLException mit diesem SQLSTATE in der Ursachenkette. */
fun assertSqlState(
    expected: String,
    block: () -> Unit,
) {
    val thrown = catchThrowable { block() }
    assertThat(thrown).describedAs("expected an exception with SQLSTATE %s", expected).isNotNull()
    val states = generateSequence(thrown) { it.cause }.filterIsInstance<SQLException>().map { it.sqlState }.toList()
    assertThat(states).describedAs("SQLSTATEs in the cause chain of %s", thrown).contains(expected)
}
