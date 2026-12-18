package org.protrack.identity.internal

import org.protrack.identity.IdentityException

/** Passwortregeln: 12 bis 64 Zeichen und höchstens 72 Byte UTF-8 (bcrypt schneidet sonst still ab). */
object PasswordPolicy {
    const val MIN_CHARS = 12
    const val MAX_CHARS = 64
    const val MAX_BYTES = 72

    fun check(password: String) {
        val chars = password.codePointCount(0, password.length)
        if (chars < MIN_CHARS) throw IdentityException("password.tooShort", 400)
        if (chars > MAX_CHARS || password.toByteArray(Charsets.UTF_8).size > MAX_BYTES) throw IdentityException("password.tooLong", 400)
    }
}
