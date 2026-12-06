package org.protrack.common

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Random

class UuidV7Test {
    private fun fixed(millis: Long): Clock = Clock.fixed(Instant.ofEpochMilli(millis), ZoneOffset.UTC)

    @Test
    fun `version is 7 and variant is RFC`() {
        val id = UuidV7.generate()

        assertThat(id.version()).isEqualTo(7)
        assertThat(id.variant()).isEqualTo(2)
    }

    @Test
    fun `first 48 bits are the clock in milliseconds`() {
        val id = UuidV7.generate(fixed(1_796_342_400_000), Random(1))

        assertThat(id.mostSignificantBits ushr 16).isEqualTo(1_796_342_400_000)
    }

    @Test
    fun `later clock sorts later as text`() {
        val earlier = UuidV7.generate(fixed(1_796_342_400_000), Random(1)).toString()
        val later = UuidV7.generate(fixed(1_796_342_400_001), Random(1)).toString()

        assertThat(earlier).isLessThan(later)
    }

    @Test
    fun `same clock and same random source give the same id`() {
        assertThat(UuidV7.generate(fixed(5), Random(42))).isEqualTo(UuidV7.generate(fixed(5), Random(42)))
    }
}
