package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.protrack.perf.load.LoadProfile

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

    @Test
    fun `the pool covers every virtual user plus the engine reserve and fits into max_connections`() {
        assertThat(HardwareProfile.S.dbPoolSize).isEqualTo(30)
        assertThat(HardwareProfile.M.dbPoolSize).isEqualTo(105)
        assertThat(HardwareProfile.S.pgMaxConnections).isEqualTo(100)
        assertThat(HardwareProfile.M.pgMaxConnections).isEqualTo(150)
        mapOf(HardwareProfile.S to LoadProfile.S, HardwareProfile.M to LoadProfile.M).forEach { (hardware, load) ->
            assertThat(
                hardware.dbPoolSize,
            ).describedAs("$hardware pool").isGreaterThanOrEqualTo(load.virtualUsers + HardwareProfile.POOL_RESERVE)
            // pool, the lock wait sampler outside the pool, superuser_reserved_connections (3, default)
            assertThat(
                hardware.pgMaxConnections,
            ).describedAs("$hardware max_connections").isGreaterThanOrEqualTo(hardware.dbPoolSize + 1 + 3)
        }
        assertThat(HardwareProfile.S.environment("testbox", "postgres:x", 25))
            .containsAllEntriesOf(mapOf("dbPoolSize" to "30", "pgMaxConnections" to "100"))
        assertThat(HardwareProfile.M.environment("testbox", "postgres:x", 100))
            .containsAllEntriesOf(mapOf("dbPoolSize" to "105", "pgMaxConnections" to "150"))
    }
}
