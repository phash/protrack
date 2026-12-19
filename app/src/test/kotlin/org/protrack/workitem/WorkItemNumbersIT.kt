package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class WorkItemNumbersIT : PostgresTestBase() {
    @Autowired lateinit var numbers: WorkItemNumbers

    @Test
    fun `numbers start at 1 per project and count independently`() {
        val p = data.projectWithLevels("PT").id
        val q = data.projectWithLevels("QQ").id
        assertThat(listOf(numbers.next(p), numbers.next(p), numbers.next(q), numbers.next(p))).containsExactly(1L, 2L, 1L, 3L)
    }

    @Test
    fun `8 threads drawing 50 numbers each get 1 to 400 without duplicate or gap`() {
        val p = data.projectWithLevels("PT").id
        val pool = Executors.newFixedThreadPool(8)
        val drawn = (1..8).map { pool.submit<List<Long>> { (1..50).map { numbers.next(p) } } }.flatMap { it.get(60, TimeUnit.SECONDS) }
        pool.shutdown()
        assertThat(drawn.sorted()).isEqualTo((1L..400L).toList())
    }
}
