package org.protrack.planning.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

object Calendars {
    val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")

    /** "2027-01-04T08:00" -> Instant in Europe/Berlin */
    fun berlin(local: String): Instant = LocalDateTime.parse(local).atZone(BERLIN).toInstant()

    /** Montag bis Freitag 8 bis 12 und 13 bis 17 Uhr, Samstag und Sonntag ohne Eintrag. */
    fun office(holidays: Set<LocalDate> = emptySet()): ProjectCalendar {
        val day = listOf(WorkWindow(480, 720), WorkWindow(780, 1020))
        val week =
            listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
                .associateWith { day }
        return ProjectCalendar(BERLIN, week, holidays)
    }
}
