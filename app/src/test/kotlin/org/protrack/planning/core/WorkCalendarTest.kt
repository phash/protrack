package org.protrack.planning.core

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.protrack.planning.core.Calendars.berlin
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

class WorkCalendarTest {
    private val cal = Calendars.office()

    private fun ProjectCalendar.add(
        from: String,
        minutes: Long,
    ): Instant = addWorkMinutes(berlin(from), minutes)

    private fun ProjectCalendar.sub(
        from: String,
        minutes: Long,
    ): Instant = subtractWorkMinutes(berlin(from), minutes)

    private fun ProjectCalendar.next(at: String): Instant = nextWorkStart(berlin(at))

    private fun ProjectCalendar.between(
        from: String,
        to: String,
    ): Long = workMinutesBetween(berlin(from), berlin(to))

    @Test
    fun `a full work day ends at closing time, one minute more lands on the next morning`() {
        assertThat(cal.add("2027-01-04T08:00", 480)).isEqualTo(berlin("2027-01-04T17:00"))
        assertThat(cal.add("2027-01-04T08:00", 481)).isEqualTo(berlin("2027-01-05T08:01"))
        assertThat(cal.add("2027-01-04T11:30", 60)).isEqualTo(berlin("2027-01-04T13:30"))
    }

    @Test
    fun `adding skips the weekend`() {
        assertThat(cal.add("2027-01-08T16:00", 120)).isEqualTo(berlin("2027-01-11T09:00"))
    }

    @Test
    fun `adding skips a holiday`() {
        val withHoliday = Calendars.office(holidays = setOf(LocalDate.of(2027, 1, 6)))
        assertThat(withHoliday.add("2027-01-05T16:00", 120)).isEqualTo(berlin("2027-01-07T09:00"))
    }

    @Test
    fun `zero minutes change nothing, even outside work time`() {
        assertThat(cal.add("2027-01-09T10:00", 0)).isEqualTo(berlin("2027-01-09T10:00"))
        assertThat(cal.sub("2027-01-09T10:00", 0)).isEqualTo(berlin("2027-01-09T10:00"))
    }

    @Test
    fun `nextWorkStart keeps a work instant and moves everything else to the next window`() {
        assertThat(cal.next("2027-01-04T09:15")).isEqualTo(berlin("2027-01-04T09:15"))
        assertThat(cal.next("2027-01-04T07:00")).isEqualTo(berlin("2027-01-04T08:00"))
        assertThat(cal.next("2027-01-04T12:00")).isEqualTo(berlin("2027-01-04T13:00"))
        assertThat(cal.next("2027-01-04T17:00")).isEqualTo(berlin("2027-01-05T08:00"))
        assertThat(cal.next("2027-01-09T10:00")).isEqualTo(berlin("2027-01-11T08:00"))
    }

    @Test
    fun `subtracting goes back over the weekend and lands on a window start`() {
        assertThat(cal.sub("2027-01-11T09:00", 120)).isEqualTo(berlin("2027-01-08T16:00"))
        assertThat(cal.sub("2027-01-11T08:00", 480)).isEqualTo(berlin("2027-01-08T08:00"))
    }

    @Test
    fun `work minutes between two instants, in both directions`() {
        assertThat(cal.between("2027-01-08T16:00", "2027-01-11T09:00")).isEqualTo(120)
        assertThat(cal.between("2027-01-11T09:00", "2027-01-08T16:00")).isEqualTo(-120)
        assertThat(cal.between("2027-01-08T17:00", "2027-01-11T08:00")).isEqualTo(0)
    }

    @Test
    fun `office hours are unaffected by the switch`() {
        assertThat(cal.add("2027-03-26T16:00", 120)).isEqualTo(berlin("2027-03-29T09:00"))
        assertThat(cal.between("2027-03-26T08:00", "2027-03-29T17:00")).isEqualTo(960)
    }

    @Test
    fun `a calendar without work time fails fast instead of searching forever`() {
        val none = ProjectCalendar(Calendars.BERLIN, emptyMap(), emptySet())
        assertTimeoutPreemptively(Duration.ofSeconds(1)) {
            assertThatThrownBy { none.add("2027-01-04T08:00", 1) }.isInstanceOf(IllegalStateException::class.java)
            assertThatThrownBy { none.next("2027-01-04T08:00") }.isInstanceOf(IllegalStateException::class.java)
            assertThatThrownBy { none.sub("2027-01-04T08:00", 1) }.isInstanceOf(IllegalStateException::class.java)
        }
    }

    @Test
    fun `invalid windows, negative minutes and instants with seconds are refused`() {
        assertThatThrownBy { WorkWindow(600, 600) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { WorkWindow(-1, 60) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { WorkWindow(0, 1441) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy {
            ProjectCalendar(
                Calendars.BERLIN,
                mapOf(DayOfWeek.MONDAY to listOf(WorkWindow(480, 720), WorkWindow(700, 800))),
                emptySet(),
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { cal.add("2027-01-04T08:00", -1) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { cal.addWorkMinutes(berlin("2027-01-04T08:00").plusSeconds(30), 1) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }
}
