package org.protrack.identity.internal

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.identity.IdentityException

class PasswordPolicyTest {
    private fun key(password: String) = catchThrowableOfType(IdentityException::class.java) { PasswordPolicy.check(password) }

    @Test
    fun `11 characters are too short`() {
        val e = key("a".repeat(11))
        assertThat(e.key).isEqualTo("password.tooShort")
        assertThat(e.status).isEqualTo(400)
    }

    @Test
    fun `12 characters are accepted`() {
        assertThatCode { PasswordPolicy.check("a".repeat(12)) }.doesNotThrowAnyException()
    }

    @Test
    fun `64 ascii characters are accepted`() {
        assertThatCode { PasswordPolicy.check("a".repeat(64)) }.doesNotThrowAnyException()
    }

    @Test
    fun `65 characters are too long`() {
        assertThat(key("a".repeat(65)).key).isEqualTo("password.tooLong")
    }

    @Test
    fun `37 umlauts are 74 bytes and too long`() {
        assertThat(key("ä".repeat(37)).key).isEqualTo("password.tooLong")
    }

    @Test
    fun `36 umlauts are 72 bytes and accepted`() {
        assertThatCode { PasswordPolicy.check("ä".repeat(36)) }.doesNotThrowAnyException()
    }
}
