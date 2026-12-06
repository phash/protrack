package org.protrack.perf

import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.nio.file.Path

class PerfMainTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))

    @Test
    fun `comparison suites are refused before a JVM check or a Spring context`() {
        listOf("runtime-a", "runtime-b").forEach { s ->
            listOf(
                listOf("measure", "--suite=$s", "--dataset=ci-small", "--profile=S", "--state=cold", "--run=1"),
                listOf("generate", "--suite=$s", "--dataset=ci-small"),
            ).forEach { args ->
                assertThatThrownBy { PerfMain.run(args, repo) }
                    .isInstanceOf(IllegalArgumentException::class.java)
                    .hasMessage("suite $s is not available before task 16")
            }
        }
    }

    @Test
    fun `a missing image property stops the run before the JVM check`() {
        val image = System.getProperty("protrack.postgres.image")
        System.clearProperty("protrack.postgres.image")
        try {
            assertThatThrownBy {
                PerfMain.run(listOf("measure", "--suite=baseline", "--dataset=ci-small", "--profile=S", "--state=cold", "--run=1"), repo)
            }.isInstanceOf(IllegalStateException::class.java)
                .hasMessage("protrack.postgres.image is not set")
        } finally {
            if (image != null) System.setProperty("protrack.postgres.image", image)
        }
    }
}
