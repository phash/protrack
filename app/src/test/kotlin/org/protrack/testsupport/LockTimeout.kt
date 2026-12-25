package org.protrack.testsupport

import java.sql.Connection

/**
 * Führt [block] mit kurzer Wartezeit auf Sperren aus und setzt sie danach zurück; die Verbindung läuft mit Autocommit. Sie kommt
 * aus dem Pool: Bliebe die Einstellung stehen, erbten sie spätere Tests und scheiterten unter Last an Sperren, auf die sie
 * warten dürfen.
 */
fun <T> Connection.withLockTimeout(
    millis: Int,
    block: () -> T,
): T {
    createStatement().use { it.execute("SET lock_timeout = $millis") }
    try {
        return block()
    } finally {
        createStatement().use { it.execute("RESET lock_timeout") }
    }
}
