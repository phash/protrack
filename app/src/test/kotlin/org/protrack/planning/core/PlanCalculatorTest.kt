package org.protrack.planning.core

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.protrack.planning.core.Calendars.berlin
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class PlanCalculatorTest {
    private val projectStart = berlin("2027-01-04T08:00")

    private fun id(n: Int): UUID = UUID(0, n.toLong())

    private fun task(
        n: Int,
        dur: Long,
    ) = PlanTask(id(n), dur)

    private fun dep(
        a: Int,
        b: Int,
        lag: Long = 0,
        type: DependencyType = DependencyType.FS,
    ) = PlanDependency(id(a), id(b), type, lag)

    private fun plan(
        tasks: List<PlanTask>,
        deps: List<PlanDependency> = emptyList(),
        projectEnd: Instant? = null,
        calendar: ProjectCalendar = Calendars.office(),
        start: Instant = projectStart,
    ): PlanResult = computePlan(PlanInput(calendar, start, projectEnd, tasks, deps))

    private fun planned(result: PlanResult): PlanResult.Planned = result as PlanResult.Planned

    @Test
    fun `a chain of two days - forward dates, zero float, both critical`() {
        val result = planned(plan(listOf(task(1, 480), task(2, 480)), listOf(dep(1, 2))))
        val (t1, t2) = result.tasks
        assertThat(result.tasks.map { it.id }).containsExactly(id(1), id(2))
        assertThat(t1.start).isEqualTo(berlin("2027-01-04T08:00"))
        assertThat(t1.end).isEqualTo(berlin("2027-01-04T17:00"))
        assertThat(t2.start).isEqualTo(berlin("2027-01-05T08:00"))
        assertThat(t2.end).isEqualTo(berlin("2027-01-05T17:00"))
        assertThat(result.projectEnd).isEqualTo(berlin("2027-01-05T17:00"))
        assertThat(result.tasks.map { it.totalFloatMin }).containsExactly(0L, 0L)
        assertThat(result.tasks.map { it.critical }).containsExactly(true, true)
        assertThat(t1.lateStart).isEqualTo(t1.start)
        assertThat(t2.lateStart).isEqualTo(t2.start)
    }

    @Test
    fun `a short parallel task has float and is not critical`() {
        val result = planned(plan(listOf(task(1, 480), task(2, 480), task(3, 120)), listOf(dep(1, 2))))
        val t3 = result.tasks[2]
        assertThat(t3.start).isEqualTo(berlin("2027-01-04T08:00"))
        assertThat(t3.totalFloatMin).isEqualTo(840L)
        assertThat(t3.critical).isFalse()
    }

    @Test
    fun `lag is counted in work minutes across the weekend`() {
        val result = planned(plan(listOf(task(1, 2400), task(2, 60)), listOf(dep(1, 2, lag = 480))))
        val (t1, t2) = result.tasks
        assertThat(t1.end).isEqualTo(berlin("2027-01-08T17:00"))
        assertThat(t2.start).isEqualTo(berlin("2027-01-12T08:00"))
    }

    @Test
    fun `lag across a holiday`() {
        val calendar = Calendars.office(holidays = setOf(LocalDate.of(2027, 1, 6)))
        val result = planned(plan(listOf(task(1, 960), task(2, 60)), listOf(dep(1, 2, lag = 60)), calendar = calendar))
        assertThat(result.tasks[1].start).isEqualTo(berlin("2027-01-07T09:00"))
    }

    @Test
    fun `a milestone has duration zero and stays at the end of its predecessor`() {
        val result = planned(plan(listOf(task(1, 2400), task(2, 0)), listOf(dep(1, 2))))
        val t2 = result.tasks[1]
        assertThat(t2.start).isEqualTo(berlin("2027-01-08T17:00"))
        assertThat(t2.end).isEqualTo(berlin("2027-01-08T17:00"))
        assertThat(t2.totalFloatMin).isEqualTo(0L)
    }

    @Test
    fun `a project start outside work time moves the first task to the next window`() {
        val result = planned(plan(listOf(task(1, 60)), start = berlin("2027-01-09T10:00")))
        assertThat(result.tasks[0].start).isEqualTo(berlin("2027-01-11T08:00"))
    }

    @Test
    fun `a later project end gives float, an earlier one gives negative float`() {
        val tasks = listOf(task(1, 480), task(2, 480))
        val deps = listOf(dep(1, 2))

        val later = planned(plan(tasks, deps, projectEnd = berlin("2027-01-06T17:00")))
        assertThat(later.tasks.map { it.totalFloatMin }).containsExactly(480L, 480L)
        assertThat(later.tasks.map { it.critical }).containsExactly(false, false)
        assertThat(later.projectEnd).isEqualTo(berlin("2027-01-05T17:00"))

        val earlier = planned(plan(tasks, deps, projectEnd = berlin("2027-01-04T17:00")))
        assertThat(earlier.tasks.map { it.totalFloatMin }).containsExactly(-480L, -480L)
        assertThat(earlier.tasks.map { it.critical }).containsExactly(true, true)
    }

    @Test
    fun `no tasks - the project ends where it starts`() {
        assertThat(plan(emptyList())).isEqualTo(PlanResult.Planned(emptyList(), berlin("2027-01-04T08:00")))
    }

    @Test
    fun `output order follows input order, not dependency order`() {
        val result = planned(plan(listOf(task(2, 60), task(1, 60)), listOf(dep(1, 2))))
        assertThat(result.tasks.map { it.id }).containsExactly(id(2), id(1))
        assertThat(result.tasks[0].start).isEqualTo(berlin("2027-01-04T09:00"))
    }

    @Test
    fun `duplicate dependencies between one pair - the larger lag wins`() {
        val result = planned(plan(listOf(task(1, 60), task(2, 60)), listOf(dep(1, 2, lag = 0), dep(1, 2, lag = 120))))
        assertThat(result.tasks[1].start).isEqualTo(berlin("2027-01-04T11:00"))
    }

    @Test
    fun `a chain of 50 000 tasks is calculated without stack overflow`() {
        val tasks = (1..CHAIN).map { task(it, 60) }
        val deps = (1 until CHAIN).map { dep(it, it + 1) }
        val result = planned(plan(tasks, deps))
        assertThat(result.tasks.last().totalFloatMin).isEqualTo(0L)
        assertThat(Calendars.office().workMinutesBetween(projectStart, result.projectEnd)).isEqualTo(3_000_000L)
    }

    @Test
    fun `invalid inputs are reported with reason and task`() {
        assertThat(plan(listOf(task(1, 60), task(1, 30)))).isEqualTo(PlanResult.Invalid(R.DUPLICATE_TASK, id(1)))
        assertThat(plan(listOf(task(1, -1)))).isEqualTo(PlanResult.Invalid(R.NEGATIVE_DURATION, id(1)))
        assertThat(plan(listOf(task(1, 60)), listOf(dep(1, 9)))).isEqualTo(PlanResult.Invalid(R.UNKNOWN_TASK, id(9)))
        assertThat(plan(listOf(task(1, 60), task(2, 60)), listOf(dep(1, 2, lag = -1))))
            .isEqualTo(PlanResult.Invalid(R.NEGATIVE_LAG, id(2)))
    }

    @ParameterizedTest
    @EnumSource(value = DependencyType::class, names = ["SS", "FF", "SF"])
    fun `dependency types other than FS are not calculated in stage 0`(type: DependencyType) {
        assertThat(plan(listOf(task(1, 60), task(2, 60)), listOf(dep(1, 2, type = type))))
            .isEqualTo(PlanResult.Invalid(R.UNSUPPORTED_DEPENDENCY_TYPE, id(2)))
    }

    @Test
    fun `a calendar without work time is invalid and returns at once`() {
        val none = ProjectCalendar(Calendars.BERLIN, emptyMap(), emptySet())
        val compute = ThrowingSupplier { plan(listOf(task(1, 60)), calendar = none) }
        val result = assertTimeoutPreemptively(Duration.ofSeconds(1), compute)
        assertThat(result).isEqualTo(PlanResult.Invalid(R.CALENDAR_WITHOUT_WORK_TIME, null))
    }

    @Test
    fun `cycles are reported as a path starting at the earliest task of the input`() {
        assertThat(plan(listOf(task(1, 60), task(2, 60)), listOf(dep(1, 2), dep(2, 1))))
            .isEqualTo(PlanResult.Cycle(listOf(id(1), id(2))))
        assertThat(plan(listOf(task(1, 60)), listOf(dep(1, 1)))).isEqualTo(PlanResult.Cycle(listOf(id(1))))
        assertThat(plan((1..4).map { task(it, 60) }, listOf(dep(1, 2), dep(2, 3), dep(3, 4), dep(4, 2))))
            .isEqualTo(PlanResult.Cycle(listOf(id(2), id(3), id(4))))
    }

    @Test
    fun `a cycle at the end of a chain of 50 000 tasks is found without stack overflow`() {
        val tasks = (1..CHAIN).map { task(it, 60) }
        val deps = (1 until CHAIN).map { dep(it, it + 1) } + dep(CHAIN, CHAIN - 1)
        assertThat(plan(tasks, deps)).isEqualTo(PlanResult.Cycle(listOf(id(49_999), id(50_000))))
    }

    private companion object {
        const val CHAIN = 50_000
    }
}

private typealias R = PlanResult.Invalid.Reason
