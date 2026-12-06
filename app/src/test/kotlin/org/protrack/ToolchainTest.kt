package org.protrack

import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ToolchainTest {
    @Test
    fun `runs on JDK 25`() {
        assertThat(Runtime.version().feature()).isEqualTo(25)
    }

    @Test
    fun `kotlin standard library matches the catalog`() {
        assertThat(KotlinVersion.CURRENT.toString()).isEqualTo(System.getProperty("protrack.kotlin.version"))
    }

    @Test
    fun `kotest property runs inside a jupiter test`() {
        var runs = 0
        runBlocking<Unit> {
            checkAll(50, Arb.int()) { runs++ }
        }
        assertThat(runs).isEqualTo(50)
    }
}
