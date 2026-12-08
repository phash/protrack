package org.protrack.perf.data

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.planning.core.DependencyType
import org.protrack.planning.core.PlanResult
import org.protrack.planning.core.computePlan
import java.time.Instant
import java.time.LocalDate

class PlanNetworkGeneratorTest {
    @ParameterizedTest
    @ValueSource(ints = [1_000, 5_000])
    fun `net has n tasks and one and a half times as many dependencies`(n: Int) {
        val net = PlanNetworkGenerator.generate(n, 1)
        assertThat(net.tasks).hasSize(n)
        assertThat(net.dependencies).hasSize(n * 3 / 2)
        assertThat(net.dependencies.map { it.predecessor to it.successor }).doesNotHaveDuplicates()
        assertThat(net.dependencies).allMatch { it.type == DependencyType.FS }
        assertThat(net.dependencies.map { it.lagMin }.toSet()).isSubsetOf(0L, 60L, 480L)
        assertThat(net.projectStart).isEqualTo(Instant.parse("2027-01-04T07:00:00Z"))
    }

    @Test
    fun `the calendar has ten holidays in every year`() {
        val holidays = PlanNetworkGenerator.generate(1_000, 1).calendar.holidays
        assertThat(holidays).hasSize(2_000)
        assertThat(holidays.count { it.year == 2027 }).isEqualTo(10)
        assertThat(holidays).contains(LocalDate.parse("2027-10-03"))
    }

    @Test
    fun `same arguments give the same net, another seed gives another`() {
        assertThat(PlanNetworkGenerator.generate(1_000, 1)).isEqualTo(PlanNetworkGenerator.generate(1_000, 1))
        assertThat(PlanNetworkGenerator.generate(1_000, 2)).isNotEqualTo(PlanNetworkGenerator.generate(1_000, 1))
    }

    @Test
    fun `the net can be planned and every task except the first has a predecessor`() {
        val net = PlanNetworkGenerator.generate(2_000, 1)
        val result = computePlan(net)
        assertThat(result).isInstanceOf(PlanResult.Planned::class.java)
        assertThat((result as PlanResult.Planned).tasks).hasSize(2_000)
        assertThat(net.dependencies.map { it.successor }.toSet()).hasSize(1_999)
    }

    @Test
    fun `the largest net ends inside the holiday range`() {
        val result = computePlan(PlanNetworkGenerator.generate(50_000, 1)) as PlanResult.Planned
        assertThat(result.projectEnd).isBefore(Instant.parse("2227-01-01T00:00:00Z"))
    }
}
