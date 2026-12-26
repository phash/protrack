package org.protrack.common

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

class ValuesTest {
    @Test
    fun `a day has the form YYYY-MM-DD from year 1 on`() {
        assertThat(dateOf("2026-12-26")).isEqualTo(LocalDate.of(2026, 12, 26))
        assertThat(dateOf("0001-01-01")).isEqualTo(LocalDate.of(1, 1, 1))
        listOf("", "0000-01-01", "2026-02-30", "2026-2-3", "+2026-02-03", "2026-12-26 ", "2026-12-26T00:00").forEach {
            assertThat(dateOf(it)).describedAs(it).isNull()
        }
    }

    @Test
    fun `a number is written out without exponent and trailing zeros`() {
        mapOf("1e2" to "100", "1.50" to "1.5", "-0.0" to "0", "999999999999999" to "999999999999999", "0.000001" to "0.000001").forEach {
            assertThat(normalized(BigDecimal(it.key))).describedAs(it.key).isEqualTo(BigDecimal(it.value))
        }
        listOf("1e15", "0.0000001", "1234567890.1234567", "1e999999999", "1e-999999999").forEach {
            assertThat(normalized(BigDecimal(it))).describedAs(it).isNull()
        }
    }
}
