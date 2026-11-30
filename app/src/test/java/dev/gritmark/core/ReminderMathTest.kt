package dev.gritmark.core

import dev.gritmark.core.remind.Reminder
import dev.gritmark.core.remind.ReminderMath
import dev.gritmark.core.remind.ReminderType
import dev.gritmark.core.remind.Reminders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderMathTest {
    private val zone = ZoneId.of("America/New_York")
    // Monday 2026-11-30
    private fun at(day: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 11, 30, h, m, 0, 0, zone).plusDays(day.toLong())

    @Test fun nextOccurrence() {
        val r = Reminder(enabled = true, days = setOf(1, 3, 5), minute = 7 * 60 + 30)
        assertEquals(at(0, 7, 30), ReminderMath.next(r, at(0, 6)))      // Mon before → today
        assertEquals(at(2, 7, 30), ReminderMath.next(r, at(0, 7, 30)))  // Mon exactly → Wed
        assertEquals(at(7, 7, 30), ReminderMath.next(r, at(4, 8)))      // Fri after → next Mon
        assertNull(ReminderMath.next(r.copy(enabled = false), at(0, 6)))
        assertNull(ReminderMath.next(r.copy(days = emptySet()), at(0, 6)))
        // Daylight saving: 7:30 local stays 7:30 after the clocks change.
        val spring = ZonedDateTime.of(2027, 3, 13, 12, 0, 0, 0, zone)
        assertEquals(7, ReminderMath.next(r.copy(days = (1..7).toSet()), spring)!!.hour)
    }

    @Test fun streakOnlyWhenEveryRemainingDayIsNeeded() {
        val fri = LocalDate.of(2026, 12, 4) // 3 days left incl. today
        assertNull(ReminderMath.streak(3, 1, false, fri))              // need 2, 3 days left: fine
        assertNotNull(ReminderMath.streak(4, 1, false, fri))           // need 3 in 3 days
        val sun = LocalDate.of(2026, 12, 6)
        val m = ReminderMath.streak(3, 2, false, sun)!!
        assertEquals("2 of 3 sessions this week; today is the last day. One more keeps it.", m.text)
        assertNull(ReminderMath.streak(3, 2, true, sun))               // trained today: nothing left to do today
        assertNull(ReminderMath.streak(3, 3, false, sun))              // goal met
        assertNull(ReminderMath.streak(0, 0, false, sun))              // no goal
        assertNull(ReminderMath.streak(5, 0, false, sun))              // already out of reach
        assertNull(ReminderMath.streak(5, 0, false, fri))
    }

    @Test fun storedAndDefaults() {
        val d = Reminders()
        assertTrue(ReminderType.entries.none { d.of(it).enabled }) // all off by default
        val r = d.with(ReminderType.WEIGH_IN, d.weighIn.copy(enabled = true, minute = 6 * 60)).copy(foodMinEntries = 4)
        val back = Reminders.decode(Reminders.encode(r))
        assertEquals(r, back)
        assertEquals(Reminders(), Reminders.decode("garbage"))
        // The missed nudge follows the training days.
        assertEquals(setOf(2, 4), d.copy(training = d.training.copy(days = setOf(2, 4))).of(ReminderType.MISSED).days)
        assertFalse(ReminderMath.clock(19 * 60 + 5, false) != "7:05 PM")
        assertEquals("07:05", ReminderMath.clock(7 * 60 + 5, true))
    }
}
