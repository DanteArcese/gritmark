package dev.gritmark.plan

import dev.gritmark.activity.workout.PacePlans
import dev.gritmark.activity.workout.PaceTarget
import dev.gritmark.activity.workout.RunStep
import dev.gritmark.activity.workout.RunWorkoutDef
import dev.gritmark.activity.workout.StepLength
import dev.gritmark.activity.workout.StepType
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.plan.calendar.CalendarPrefs
import dev.gritmark.plan.calendar.CalendarSlot
import dev.gritmark.plan.calendar.CalendarSyncPlan
import dev.gritmark.plan.calendar.KnownEvent
import dev.gritmark.plan.calendar.PlanEvent
import dev.gritmark.plan.calendar.PlanEvents
import dev.gritmark.plan.calendar.PlanIcs
import dev.gritmark.plan.calendar.RunInfo
import dev.gritmark.plan.calendar.RunInfos
import dev.gritmark.plan.data.Completed
import dev.gritmark.plan.data.MarkStatus
import dev.gritmark.plan.data.PlanMark
import dev.gritmark.plan.data.PlanSession
import dev.gritmark.plan.data.SessionKind
import dev.gritmark.plan.data.TrainingPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class PlanCalendarTest {
    private val start = LocalDate.of(2026, 12, 7) // Monday
    private val plan = TrainingPlan(id = 1, name = "Base block", startDate = start, weeks = 4)
    private var nextId = 1L
    private fun s(day: Int, kind: SessionKind, week: Int? = null, routine: Long? = null, title: String = "", run: Long? = null, desc: String = "") =
        PlanSession(id = nextId++, planId = 1, week = week, weekday = day, kind = kind, routineId = routine, title = title, runWorkoutId = run, description = desc)

    private val push = s(1, SessionKind.LIFT, routine = 10)
    private val intervals = s(2, SessionKind.RUN, run = 20)
    private val pull = s(4, SessionKind.LIFT, routine = 11)
    private val deloadPush = s(1, SessionKind.LIFT, week = 4, routine = 10, title = "Deload")
    private val race = s(6, SessionKind.RUN, week = 4, title = "5K race", run = 21, desc = "Parkrun")
    private val sessions = listOf(push, intervals, pull, deloadPush, race)
    private val names = mapOf(10L to "Push", 11L to "Pull")
    private val lines = mapOf(10L to listOf("Bench press · 3 × 5", "Overhead press · 3 × 8–12"))
    private val runs = mapOf(
        20L to RunInfo("Intervals: 4 × 1000", "Warm-up 10:00 · 4× (Work 1 km, Recovery 2:00) · Cool-down 10:00", 50 * 60.0),
        21L to RunInfo("5K race", "Pace plan: 5 km in 25:00", 25 * 60.0),
    )
    private val prefs = CalendarPrefs(enabled = true, calendarId = 3)
    private val today = start.plusDays(10)

    private fun gen(p: CalendarPrefs = prefs, marks: List<PlanMark> = emptyList(), done: List<Completed> = emptyList(), ss: List<PlanSession> = sessions) =
        PlanEvents.generate(plan, ss, p, today, marks, done, names, lines, runs)

    @Test fun oneEventPerSessionPerDateForTheWholePlan() {
        val events = gen()
        // 3 every-week sessions × 4 weeks + the race (week 4 Monday's push is replaced, not added)
        assertEquals(13, events.size)
        assertEquals(events.size, events.map { it.key }.toSet().size)
        assertEquals(start, events.first().date)
        assertTrue(events.all { !it.date.isBefore(start) && it.date.isBefore(start.plusWeeks(4)) })
    }

    @Test fun weekOverridesAndDeloads() {
        val week4Monday = start.plusWeeks(3)
        val monday = gen().filter { it.date == week4Monday }
        assertEquals(listOf("Push · Deload"), monday.map { it.title })
        assertEquals(deloadPush.id, monday.single().sessionId)
        assertEquals(listOf("Push"), gen().filter { it.date == start }.map { it.title })
        val sat = gen().single { it.date == start.plusWeeks(3).plusDays(5) }
        assertEquals("5K race", sat.title)
        assertTrue(sat.description.startsWith("Parkrun"))
        assertTrue(sat.description.contains("Week 4 of 4 · Base block"))
    }

    @Test fun timesDurationsAndWeekdayOverrides() {
        val p = prefs.copy(lift = CalendarSlot(18 * 60, 45)).withOverride(SessionKind.LIFT, 4, 6 * 60 + 30)
        val e = gen(p)
        val mon = e.first { it.sessionId == push.id }
        assertEquals(LocalTime.of(18, 0), mon.start.toLocalTime()); assertEquals(45, mon.durationMin)
        val thu = e.first { it.sessionId == pull.id }
        assertEquals(LocalTime.of(6, 30), thu.start.toLocalTime())
        // Runs take their workout's length, rounded up to 5 minutes, or the default when off.
        val tue = e.first { it.sessionId == intervals.id }
        assertEquals(LocalTime.of(7, 0), tue.start.toLocalTime()); assertEquals(50, tue.durationMin)
        assertEquals(30, gen(p.copy(runLengthFromWorkout = false)).first { it.sessionId == intervals.id }.durationMin)
    }

    @Test fun descriptionHasDetailsAndLink() {
        val mon = gen().first { it.sessionId == push.id }
        assertTrue(mon.description.contains("Bench press · 3 × 5\nOverhead press · 3 × 8–12"))
        assertTrue(mon.description.endsWith("Open in Gritmark: gritmark://plan/session/${push.id}?date=$start"))
        assertEquals(mon.uri, PlanEvents.link(push.id, start))
        val tue = gen().first { it.sessionId == intervals.id }
        assertEquals("Intervals: 4 × 1000", tue.title)
        assertTrue(tue.description.contains("4× (Work 1 km"))
    }

    @Test fun skippedSessionsDropOutAndDoneOnesAreTicked() {
        val tue = start.plusDays(1)
        val marks = listOf(PlanMark(intervals.id, tue, MarkStatus.SKIPPED))
        val done = listOf(Completed.Workout(start, 99, 10))
        val e = gen(marks = marks, done = done)
        assertTrue(e.none { it.key == PlanEvents.key(intervals.id, tue) })
        assertEquals("✓ Push", e.first { it.key == PlanEvents.key(push.id, start) }.title)
        assertEquals("Push", gen(prefs.copy(markDone = false), marks, done).first { it.key == PlanEvents.key(push.id, start) }.title)
    }

    @Test fun sameKindSessionsOnADayFollowEachOther() {
        val extra = s(1, SessionKind.LIFT, routine = 11)
        val mon = gen(ss = sessions + extra).filter { it.date == start }
        assertEquals(2, mon.size)
        assertEquals(mon[0].end, mon[1].start)
    }

    @Test fun keysAndLinksRoundTrip() {
        val d = LocalDate.of(2027, 2, 27)
        assertEquals(PlanEvents.key(42, d), PlanEvents.keyFrom(PlanEvents.link(42, d)))
        assertEquals(42L, PlanEvents.sessionIdFrom(PlanEvents.link(42, d)))
        assertNull(PlanEvents.keyFrom("https://example.com/plan/session/42?date=2027-02-27"))
        assertNull(PlanEvents.sessionIdFrom(null))
    }

    @Test fun prefsSurviveJson() {
        val p = prefs.copy(run = CalendarSlot(6 * 60, 40)).withOverride(SessionKind.RUN, 6, 8 * 60)
        assertEquals(p, CalendarPrefs.decode(CalendarPrefs.encode(p)))
        assertEquals(CalendarPrefs(), CalendarPrefs.decode("not json"))
        assertFalse(CalendarPrefs(enabled = true).active) // no calendar picked yet
    }

    @Test fun runInfoFromPacePlanAndSteps() {
        val pp = PacePlans.toDef("Race plan", PacePlans.generate(5000.0, 25 * 60.0, 1000.0))
        assertEquals(25 * 60.0, RunInfos.of(pp, pp, UnitSystem.METRIC).seconds!!, 1.0)
        val steps = RunWorkoutDef("Intervals", listOf(
            RunStep.Single(StepType.WARMUP, StepLength(seconds = 600.0)),
            RunStep.Repeat(4, listOf(RunStep.Single(StepType.WORK, StepLength(meters = 1000.0), PaceTarget(fast = 240.0, slow = 260.0)), RunStep.Single(StepType.RECOVERY, StepLength(seconds = 120.0)))),
        ))
        // 10 min + 4 × (1 km at 4:10/km + 2 min)
        assertEquals(600 + 4 * (250 + 120.0), RunInfos.of(steps, steps, UnitSystem.METRIC).seconds!!, 1.0)
        val noPace = steps.copy(steps = listOf(RunStep.Single(StepType.WORK, StepLength(meters = 5000.0))))
        assertNull(RunInfos.of(noPace, noPace, UnitSystem.METRIC).seconds)
    }

    // ---- sync reconciliation

    /** A calendar in memory that applies sync plans like CalendarSync does. */
    private class FakeCalendar {
        val events = LinkedHashMap<Long, Pair<Long, PlanEvent>>() // id → (calendar, event)
        val hashes = HashMap<Long, String>()
        val others = mutableMapOf(1000L to "Dentist") // not Gritmark's
        var next = 1L
        fun known() = events.map { (id, v) -> KnownEvent(v.second.key, id, v.first, hashes[id] ?: "") }
        fun sync(wanted: List<PlanEvent>, cal: Long): Int {
            val ops = CalendarSyncPlan.plan(wanted, known(), cal, "UTC")
            ops.delete.forEach { events.remove(it); hashes.remove(it) }
            ops.update.forEach { (id, e) -> events[id] = cal to e; hashes[id] = e.hash(cal, "UTC") }
            ops.insert.forEach { e -> val id = next++; events[id] = cal to e; hashes[id] = e.hash(cal, "UTC") }
            return ops.changes
        }
    }

    @Test fun repeatedSyncsMakeNoDuplicates() {
        val cal = FakeCalendar()
        val wanted = gen()
        assertEquals(13, cal.sync(wanted, 3))
        assertEquals(0, cal.sync(wanted, 3))
        assertEquals(0, cal.sync(gen(), 3))
        assertEquals(13, cal.events.size)
        assertEquals(mapOf(1000L to "Dentist"), cal.others)
    }

    @Test fun editsMovesAndPlanSwitchesUpdateOrRemove() {
        val cal = FakeCalendar()
        cal.sync(gen(), 3)
        // A time change rewrites events in place (same ids).
        val ids = cal.events.keys.toSet()
        // 4 Push (one a deload) + 4 Pull
        assertEquals(8, cal.sync(gen(prefs.copy(lift = CalendarSlot(17 * 60, 60))), 3))
        assertEquals(ids, cal.events.keys.toSet())
        // Moving pull from Thursday to Friday: old dates go, new ones come.
        val moved = sessions.map { if (it.id == pull.id) it.copy(weekday = 5) else it }
        cal.sync(gen(ss = moved), 3)
        assertTrue(cal.events.values.filter { it.second.sessionId == pull.id }.all { it.second.date.dayOfWeek.value == 5 })
        assertEquals(13, cal.events.size)
        // Switching calendars moves everything; no active plan removes everything.
        cal.sync(gen(ss = moved), 4)
        assertTrue(cal.events.values.all { it.first == 4L })
        assertEquals(13, cal.events.size)
        cal.sync(emptyList(), 4)
        assertTrue(cal.events.isEmpty())
    }

    @Test fun duplicateKeysAreCleanedUp() {
        val e = gen().first()
        val known = listOf(KnownEvent(e.key, 1, 3, ""), KnownEvent(e.key, 2, 3, e.hash(3, "UTC")))
        val ops = CalendarSyncPlan.plan(listOf(e), known, 3, "UTC")
        assertEquals(listOf(2L to e), ops.keep)
        assertEquals(listOf(1L), ops.delete)
        assertTrue(ops.insert.isEmpty() && ops.update.isEmpty())
    }

    // ---- .ics

    @Test fun icsExport() {
        val events = gen().take(2)
        val ics = PlanIcs.build("Base, block", events, ZoneId.of("America/New_York"), Instant.parse("2026-12-01T00:00:00Z"))
        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n"))
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"))
        assertEquals(2, Regex("BEGIN:VEVENT").findAll(ics).count())
        assertTrue(ics.contains("X-WR-CALNAME:Base\\, block"))
        // Monday 18:00 in New York is 23:00 UTC.
        assertTrue(ics.contains("DTSTART:20261207T230000Z\r\nDTEND:20261208T000000Z"))
        assertTrue(ics.contains("UID:${events[0].key}@gritmark"))
        ics.split("\r\n").forEach { assertTrue("line too long: $it", it.toByteArray().size <= 75) }
        // Unfolding gives back the escaped description.
        val unfolded = ics.replace("\r\n ", "")
        assertTrue(unfolded.contains("DESCRIPTION:" + PlanIcs.escape(events[0].description)))
        assertEquals("a\\;b\\,c\\\\d\\ne", PlanIcs.escape("a;b,c\\d\ne"))
    }
}
