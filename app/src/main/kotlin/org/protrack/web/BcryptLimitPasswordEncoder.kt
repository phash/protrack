package org.protrack.web

import org.springframework.security.crypto.password.PasswordEncoder

/** bcrypt verarbeitet höchstens 72 Byte UTF-8; längere Eingaben passen nie und erreichen den Encoder nicht. */
internal class BcryptLimitPasswordEncoder(
    private val delegate: PasswordEncoder,
) : PasswordEncoder {
    override fun encode(rawPassword: CharSequence?): String? = delegate.encode(rawPassword)

    override fun matches(
        rawPassword: CharSequence?,
        encodedPassword: String?,
    ): Boolean {
        if (rawPassword == null || rawPassword.toString().toByteArray(Charsets.UTF_8).size > MAX_BYTES) return false
        return delegate.matches(rawPassword, encodedPassword)
    }

    override fun upgradeEncoding(encodedPassword: String?): Boolean = delegate.upgradeEncoding(encodedPassword)

    private companion object {
        const val MAX_BYTES = 72
    }
}
