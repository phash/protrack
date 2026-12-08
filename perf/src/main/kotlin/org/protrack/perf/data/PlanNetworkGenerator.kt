package org.protrack.perf.data

import org.protrack.planning.core.DependencyType
import org.protrack.planning.core.PlanDependency
import org.protrack.planning.core.PlanInput
import org.protrack.planning.core.PlanTask
import org.protrack.planning.core.ProjectCalendar
import org.protrack.planning.core.WorkWindow
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.MonthDay
import java.time.ZoneId
import java.util.Random
import java.util.UUID

/**
 * Networks for measuring the planning kernel (plan, task 31): office hours in Europe/Berlin, ten holidays per year from 2027 to 2226,
 * finish-to-start dependencies to at most 50 preceding tasks, randomness only from java.util.Random(seed).
 */
object PlanNetworkGenerator {
    private const val MAX_DISTANCE = 50
    private val LAGS = longArrayOf(0, 60, 480)
    private val PROJECT_START: Instant = Instant.parse("2027-01-04T07:00:00Z")
    private val HOLIDAYS =
        listOf("01-01", "01-06", "05-01", "08-15", "10-03", "11-01", "12-24", "12-25", "12-26", "12-31").map { MonthDay.parse("--$it") }
    private val YEARS = 2027..2226

    /** Monday to Friday 8 to 12 and 13 to 17 o'clock in Europe/Berlin with the fixed holiday list. */
    val CALENDAR: ProjectCalendar =
        ProjectCalendar(
            zone = ZoneId.of("Europe/Berlin"),
            week =
                listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
                    .associateWith { listOf(WorkWindow(8 * 60, 12 * 60), WorkWindow(13 * 60, 17 * 60)) },
            holidays = YEARS.flatMap { year -> HOLIDAYS.map { it.atYear(year) } }.toSet(),
        )

    /** taskCount Aufgaben und genau taskCount * 3 / 2 Abhängigkeiten (FS), zyklenfrei, für gleiche Argumente gleich. */
    fun generate(
        taskCount: Int,
        seed: Long,
    ): PlanInput {
        require(taskCount >= 4) {
            "a net needs at least 4 tasks to hold taskCount * 3 / 2 distinct dependencies but taskCount was $taskCount"
        }
        val random = Random(seed)
        val tasks = List(taskCount) { i -> PlanTask(UUID(0, i.toLong()), random.nextInt(41) * 60L) }
        val target = taskCount * 3 / 2
        val pairs = LinkedHashSet<Long>()
        val dependencies = ArrayList<PlanDependency>(target)

        fun add(
            predecessor: Int,
            successor: Int,
        ): Boolean {
            if (!pairs.add(predecessor.toLong() * taskCount + successor)) return false
            dependencies += PlanDependency(tasks[predecessor].id, tasks[successor].id, DependencyType.FS, LAGS[random.nextInt(LAGS.size)])
            return true
        }
        for (i in 1 until taskCount) add(i - 1 - random.nextInt(minOf(i, MAX_DISTANCE)), i)
        while (dependencies.size < target) {
            val successor = 1 + random.nextInt(taskCount - 1)
            add(successor - 1 - random.nextInt(minOf(successor, MAX_DISTANCE)), successor)
        }
        return PlanInput(calendar = CALENDAR, projectStart = PROJECT_START, tasks = tasks, dependencies = dependencies)
    }
}

private fun MonthDay.atYear(year: Int): LocalDate = LocalDate.of(year, month, dayOfMonth)
