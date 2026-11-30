package dev.gritmark.plan

import dev.gritmark.plan.data.Completed
import dev.gritmark.plan.data.MarkStatus
import dev.gritmark.plan.data.PlanMark
import dev.gritmark.plan.data.PlanSchedule
import dev.gritmark.plan.data.PlanSession
import dev.gritmark.plan.data.SessionKind
import dev.gritmark.plan.data.SessionStatus
import dev.gritmark.plan.data.TrainingPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PlanScheduleTest {
    private val start = LocalDate.of(2026, 12, 7) // Monday
    private val plan = TrainingPlan(id = 1, name = "5K", startDate = start, weeks = 12)
    private var nextId = 1L
    private fun s(day: Int, kind: SessionKind, week: Int? = null, routine: Long? = null, title: String = "") =
        PlanSession(id = nextId++, planId = 1, week = week, weekday = day, kind = kind, routineId = routine, title = title)

    private val liftA = s(1, SessionKind.LIFT, routine = 10)
    private val quality = s(2, SessionKind.RUN, title = "Quality")
    private val liftB = s(3, SessionKind.LIFT, routine = 11)
    private val tuesdayLift = s(2, SessionKind.LIFT, routine = 12)
    private val timeTrial = s(2, SessionKind.RUN, week = 7, title = "5K time trial")
    private val all = listOf(liftA, quality, liftB, tuesdayLift, timeTrial)

    @Test fun weeks() {
        assertEquals(1, PlanSchedule.weekOf(plan, start))
        assertEquals(1, PlanSchedule.weekOf(plan, start.plusDays(6)))
        assertEquals(2, PlanSchedule.weekOf(plan, start.plusDays(7)))
        assertEquals(12, PlanSchedule.weekOf(plan, start.plusWeeks(12).minusDays(1)))
        assertNull(PlanSchedule.weekOf(plan, start.minusDays(1)))
        assertNull(PlanSchedule.weekOf(plan, start.plusWeeks(12)))
    }

    @Test fun weekOverrideReplacesSameKindOnly() {
        val tueWeek1 = start.plusDays(1)
        assertEquals(listOf(tuesdayLift, quality), PlanSchedule.sessionsOn(plan, all, tueWeek1))
        val tueWeek7 = start.plusWeeks(6).plusDays(1)
        assertEquals(listOf(tuesdayLift, timeTrial), PlanSchedule.sessionsOn(plan, all, tueWeek7))
        assertEquals(emptyList<PlanSession>(), PlanSchedule.sessionsOn(plan, all, start.plusDays(3))) // Thursday: nothing
    }

    @Test fun statuses() {
        val mon = start; val tue = start.plusDays(1); val wed = start.plusDays(2)
        val done = listOf(
            Completed.Workout(mon, 1, routineId = 10),
            Completed.Workout(tue, 2, routineId = null), // started empty: still counts for Tuesday's lift
            Completed.Run(tue, 3),
        )
        fun st(d: LocalDate, marks: List<PlanMark> = emptyList()) =
            PlanSchedule.statuses(PlanSchedule.sessionsOn(plan, all, d), d, today = wed, completed = done, marks = marks).map { it.second }
        assertEquals(listOf(SessionStatus.DONE), st(mon))
        assertEquals(listOf(SessionStatus.DONE, SessionStatus.DONE), st(tue))
        assertEquals(listOf(SessionStatus.TODAY), st(wed))
        assertEquals(listOf(SessionStatus.UPCOMING), st(start.plusDays(7)))
        // A workout only satisfies one session; a missed past session shows as missed.
        val twoLifts = listOf(s(1, SessionKind.LIFT, routine = 10), s(1, SessionKind.LIFT, title = "Abs"))
        val r = PlanSchedule.statuses(twoLifts, mon, wed, listOf(Completed.Workout(mon, 9, 10)), emptyList())
        assertEquals(listOf(SessionStatus.DONE, SessionStatus.MISSED), r.map { it.second })
        // Manual marks win.
        assertEquals(listOf(SessionStatus.SKIPPED), st(wed, listOf(PlanMark(liftB.id, wed, MarkStatus.SKIPPED))))
    }
}
