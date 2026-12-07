package org.protrack.perf.load

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class OperationPickerTest {
    @Test
    fun `baseline mix adds up to 100 and names exactly the eight kernel operations`() {
        assertThat(LoadProfile.BASELINE_MIX.values.sum()).isEqualTo(100)
        assertThat(LoadProfile.BASELINE_MIX.keys).containsExactlyInAnyOrder(
            "workitem.get",
            "workitem.list",
            "workitem.count",
            "workitem.create",
            "workitem.update_title",
            "board.load",
            "agile.rerank",
            "gantt.load",
        )
    }

    @Test
    fun `profiles S and M carry the numbers of the plan`() {
        assertThat(LoadProfile.S).isEqualTo(LoadProfile("S", 25, 0.8, 1_000, 120, 300, LoadProfile.BASELINE_MIX))
        assertThat(LoadProfile.M.virtualUsers).isEqualTo(100)
    }

    @Test
    fun `same seed gives the same sequence and shares follow the weights`() {
        val a = OperationPicker(mapOf("x" to 90, "y" to 10), 7)
        val b = OperationPicker(mapOf("x" to 90, "y" to 10), 7)
        val first = List(10_000) { a.next() }
        val second = List(10_000) { b.next() }
        assertThat(first).isEqualTo(second)
        assertThat(first.count { it == "y" }).isBetween(900, 1_100)
    }

    @Test
    fun `empty mix and non-positive weight are rejected`() {
        assertThatThrownBy { OperationPicker(emptyMap(), 1) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { OperationPicker(mapOf("x" to 0), 1) }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
