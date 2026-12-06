package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class HardwareProfileTest {
    private val mib = 1024L * 1024

    @Test
    fun `profiles carry the limits of measuring rule 2`() {
        assertThat(HardwareProfile.S.jvmArgs).containsExactly("-XX:ActiveProcessorCount=1", "-Xmx1536m")
        assertThat(HardwareProfile.M.jvmArgs).containsExactly("-XX:ActiveProcessorCount=2", "-Xmx3g")
        assertThat(HardwareProfile.S.environment("testbox", "postgres:x", 25)).containsAllEntriesOf(
            mapOf(
                "host" to "testbox",
                "cpuLimit" to "pg=1;jvm=1",
                "memoryLimit" to "pg=2g;jvm=1536m",
                "postgresImage" to "postgres:x",
                "sharedBuffers" to "512MB",
                "virtualUsers" to "25",
            ),
        )
        assertThat(HardwareProfile.M.environment("testbox", "postgres:x", 100))
            .containsAllEntriesOf(mapOf("cpuLimit" to "pg=2;jvm=2", "memoryLimit" to "pg=5g;jvm=3g"))
    }

    @Test
    fun `a jvm started without the profile flags is refused`() {
        assertThatCode { HardwareProfile.S.verifyJvm(1, 1536 * mib) }.doesNotThrowAnyException()
        assertThatCode { HardwareProfile.S.verifyJvm(1, 1400 * mib) }.doesNotThrowAnyException()
        assertThatThrownBy { HardwareProfile.S.verifyJvm(6, 1536 * mib) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("ActiveProcessorCount")
        assertThatThrownBy { HardwareProfile.S.verifyJvm(1, 4 * 1024 * mib) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("Xmx")
        assertThatThrownBy { HardwareProfile.S.verifyJvm(1, 1300 * mib) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("Xmx")
    }
}
