package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class KeysetPageTest {
    @ParameterizedTest
    @ValueSource(ints = [0, -1, 201])
    fun `size outside 1 to 200 is rejected`(size: Int) {
        assertThatThrownBy { KeysetPage(size) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `sizes 1 and 200 are accepted`() {
        assertThat(KeysetPage(1).size).isEqualTo(1)
        assertThat(KeysetPage(200).size).isEqualTo(200)
    }
}
