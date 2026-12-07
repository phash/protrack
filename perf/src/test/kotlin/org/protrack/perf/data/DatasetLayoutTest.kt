package org.protrack.perf.data

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class DatasetLayoutTest {
    @Test
    fun `profiles carry the numbers of the plan`() {
        assertThat(DatasetProfile.CI_SMALL).isEqualTo(DatasetProfile("ci-small", 1, 50, 5, 10_000, 1_000, 2_000, 10, 500, 750))
        assertThat(DatasetProfile.ARCH_1M)
            .isEqualTo(DatasetProfile("arch-1m", 1, 1_000, 500, 1_000_000, 100_000, 20_000, 200, 5_000, 7_500))
    }

    @Test
    fun `ci-small distributes open and closed items`() {
        val layout = DatasetLayout(DatasetProfile.CI_SMALL)
        assertThat(layout.totalWorkItems).isEqualTo(11_000)
        assertThat(layout.openItemsOfProject(0)).isEqualTo(2_000)
        (1..4).forEach {
            assertThat(layout.openItemsOfProject(it)).isEqualTo(2_000)
            assertThat(layout.closedItemsOfProject(it)).isEqualTo(250)
        }
        assertThat(layout.closedItemsOfProject(0)).isEqualTo(0)
        assertThat(layout.migrationGroups).isEqualTo(4)
        assertThat(layout.migrationGroupSize).isEqualTo(500)
    }

    @Test
    fun `arch-1m keeps one million open items and forty migration groups`() {
        val layout = DatasetLayout(DatasetProfile.ARCH_1M)
        assertThat((0 until 500).sumOf { layout.openItemsOfProject(it) }).isEqualTo(1_000_000)
        assertThat((0 until 500).sumOf { layout.closedItemsOfProject(it) }).isEqualTo(100_000)
        assertThat(layout.openItemsOfProject(1)).isEqualTo(1_964)
        assertThat(layout.openItemsOfProject(499)).isEqualTo(1_963)
        assertThat(layout.migrationGroups).isEqualTo(40)
    }

    @Test
    fun `hot project has editors, one viewer, one lead, and the last user has no group`() {
        val layout = DatasetLayout(DatasetProfile.CI_SMALL)
        (0..9).forEach { assertThat(layout.projectsOfUser(it)).contains(0 to "member") }
        assertThat(layout.projectsOfUser(10)).contains(0 to "viewer")
        assertThat(layout.projectsOfUser(11)).contains(0 to "lead")
        assertThat(layout.projectsOfUser(49)).isEmpty()
    }

    @Test
    fun `ids repeat for the same seed and differ for another`() {
        val first = DeterministicIds(1).let { ids -> List(1_000) { ids.next() } }
        val second = DeterministicIds(1).let { ids -> List(1_000) { ids.next() } }
        val other = DeterministicIds(2).let { ids -> List(1_000) { ids.next() } }
        assertThat(first).isEqualTo(second)
        assertThat(first).doesNotHaveDuplicates()
        assertThat(first).isSorted()
        assertThat(first).isNotEqualTo(other)
        assertThat(first.first().version()).isEqualTo(7)
    }
}
