package org.protrack.planning.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Arbeitsfenster eines Tages in Minuten ab Mitternacht, Beginn eingeschlossen, Ende ausgeschlossen. */
data class WorkWindow(
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
) {
    init {
        require(startMinuteOfDay in 0 until endMinuteOfDay && endMinuteOfDay <= MINUTES_PER_DAY) {
            "Work window must satisfy 0 <= start < end <= $MINUTES_PER_DAY: $startMinuteOfDay to $endMinuteOfDay"
        }
    }

    internal companion object {
        const val MINUTES_PER_DAY = 1440
    }
}

/**
 * Projektkalender aus Wochenfenstern, Zeitzone und Feiertagen. Alle Rechnungen gehen tageweise vor;
 * Arbeitsminuten sind die tatsächlich vergangenen Minuten innerhalb der Fenster.
 */
data class ProjectCalendar(
    val zone: ZoneId,
    val week: Map<DayOfWeek, List<WorkWindow>>,
    val holidays: Set<LocalDate>,
) {
    init {
        week.forEach { (day, windows) ->
            require(windows.zipWithNext().all { (a, b) -> a.endMinuteOfDay <= b.startMinuteOfDay }) {
                "Windows on $day must be ascending and must not overlap: $windows"
            }
        }
    }

    private val hasWorkTime: Boolean = week.values.any { it.isNotEmpty() }

    fun addWorkMinutes(
        from: Instant,
        minutes: Long,
    ): Instant {
        requireWholeMinute(from)
        require(minutes >= 0) { "Minutes must not be negative: $minutes" }
        if (minutes == 0L) return from
        checkWorkTime()
        var remaining = minutes
        var date = localDate(from)
        while (true) {
            for ((windowStart, windowEnd) in windowsOn(date)) {
                val start = maxOf(windowStart, from)
                if (start >= windowEnd) continue
                val available = minutesBetween(start, windowEnd)
                if (remaining <= available) return start.plus(Duration.ofMinutes(remaining))
                remaining -= available
            }
            date = date.plusDays(1)
        }
    }

    fun subtractWorkMinutes(
        from: Instant,
        minutes: Long,
    ): Instant {
        requireWholeMinute(from)
        require(minutes >= 0) { "Minutes must not be negative: $minutes" }
        if (minutes == 0L) return from
        checkWorkTime()
        var remaining = minutes
        var date = localDate(from)
        while (true) {
            for ((windowStart, windowEnd) in windowsOn(date).asReversed()) {
                val end = minOf(windowEnd, from)
                if (end <= windowStart) continue
                val available = minutesBetween(windowStart, end)
                if (remaining <= available) return end.minus(Duration.ofMinutes(remaining))
                remaining -= available
            }
            date = date.minusDays(1)
        }
    }

    fun workMinutesBetween(
        from: Instant,
        to: Instant,
    ): Long {
        requireWholeMinute(from)
        requireWholeMinute(to)
        if (from > to) return -workMinutesBetween(to, from)
        var total = 0L
        var date = localDate(from)
        val last = localDate(to)
        while (date <= last) {
            for ((windowStart, windowEnd) in windowsOn(date)) {
                val start = maxOf(windowStart, from)
                val end = minOf(windowEnd, to)
                if (end > start) total += minutesBetween(start, end)
            }
            date = date.plusDays(1)
        }
        return total
    }

    fun nextWorkStart(at: Instant): Instant {
        requireWholeMinute(at)
        checkWorkTime()
        var date = localDate(at)
        while (true) {
            for ((windowStart, windowEnd) in windowsOn(date)) {
                if (at < windowEnd) return maxOf(windowStart, at)
            }
            date = date.plusDays(1)
        }
    }

    private fun windowsOn(date: LocalDate): List<Pair<Instant, Instant>> {
        if (date in holidays) return emptyList()
        return week[date.dayOfWeek]
            .orEmpty()
            .map { instantOf(date, it.startMinuteOfDay) to instantOf(date, it.endMinuteOfDay) }
            .filter { (start, end) -> start < end }
    }

    private fun instantOf(
        date: LocalDate,
        minuteOfDay: Int,
    ): Instant =
        if (minuteOfDay == WorkWindow.MINUTES_PER_DAY) {
            date.plusDays(1).atStartOfDay(zone).toInstant()
        } else {
            date.atTime(minuteOfDay / 60, minuteOfDay % 60).atZone(zone).toInstant()
        }

    private fun localDate(instant: Instant): LocalDate = instant.atZone(zone).toLocalDate()

    private fun minutesBetween(
        start: Instant,
        end: Instant,
    ): Long = Duration.between(start, end).toMinutes()

    private fun checkWorkTime() = check(hasWorkTime) { "The calendar has no work window on any day of the week" }

    private fun requireWholeMinute(instant: Instant) =
        require(Math.floorMod(instant.epochSecond, 60L) == 0L && instant.nano == 0) {
            "Instant must not have a seconds or nanoseconds part: $instant"
        }
}
