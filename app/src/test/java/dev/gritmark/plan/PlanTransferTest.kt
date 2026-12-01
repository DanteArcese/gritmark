package dev.gritmark.plan

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.plan.data.PlanTransfer
import dev.gritmark.plan.data.SessionKind
import dev.gritmark.plan.data.SessionStatus
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class PlanTransferTest {
    private val example = javaClass.classLoader!!.getResource("fixtures/plan_example.json")!!.readText()

    @Test fun parsesExample() {
        val r = PlanTransfer.parse(example)
        assertTrue(r.problems.toString(), r.problems.isEmpty())
        val p = r.plan!!
        assertEquals(LocalDate.of(2026, 12, 7), p.start); assertEquals(12, p.weeks)
        assertEquals(3, p.routines.size)
        val lifts = p.sessions.filter { it.kind == SessionKind.LIFT && it.week == null }
        assertEquals(listOf(1, 3, 5), lifts.map { it.weekday })
        // "weeks": "1-4" expands to four week-specific sessions
        assertEquals(listOf(1, 2, 3, 4), p.sessions.filter { it.title == "Intervals: 6 x 400 m" }.map { it.week })
        assertTrue(p.sessions.any { it.week == 7 && it.title == "5K time trial" })
    }

    @Test fun forgiving() {
        val r = PlanTransfer.parse("""Here you go: ```json {"plan": {"name": "X", "sessions": [{"day": "monday", "lift": "Push"}, {"day": "Funday", "run": "?"}, {"day": "Sat", "run": "Long run"}]}} ```""", today = LocalDate.of(2026, 11, 30))
        val p = r.plan!!
        assertEquals(LocalDate.of(2026, 12, 7), p.start) // next Monday
        assertEquals(2, p.sessions.size)
        assertEquals(SessionKind.LIFT, p.sessions[0].kind); assertEquals("Push", p.sessions[0].routine)
        assertEquals(6, p.sessions[1].weekday)
        assertTrue(r.problems.any { "Funday" in it })
        assertEquals(1, PlanTransfer.weekday("Mon")); assertEquals(7, PlanTransfer.weekday("sunday")); assertEquals(4, PlanTransfer.weekday("4"))
    }

    @Test fun importExportAndWeekView() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        val hc = HealthConnectManager(ctx)
        val settings = dev.gritmark.core.settings.SettingsRepository(ctx)
        val workouts = WorkoutRepository(db, hc, settings)
        val acts = ActivityRepository(db, hc)
        val runs = dev.gritmark.activity.workout.RunWorkoutRepository(db, acts, settings)
        val repo = PlanRepository(db, workouts, acts, runs, settings)
        val res = repo.importPlan(PlanTransfer.parse(example).plan!!)
        assertTrue(res.unresolved.toString(), res.unresolved.isEmpty())
        assertEquals(3, res.newRoutines)

        // Week 1 has 6 sessions (3 lifts + 3 runs); log Monday's lift from its routine.
        val week1 = repo.observeWeek(res.planId) { 1 }.filterNotNull().first()
        assertEquals(6, week1.days.sumOf { it.sessions.size })
        val liftA = workouts.observeRoutines().first().first { it.name == "Lift A" }
        val wid = workouts.startWorkout(liftA.id, now = dev.gritmark.core.time.Dates.startOfDay(LocalDate.of(2026, 12, 7)) + 3_600_000)
        val set = workouts.observeWorkout(wid).first()!!.exercises.first().sets.first()
        workouts.updateSet(set.copy(weightKg = 60.0, reps = 5, completedAt = 1))
        workouts.finishWorkout(wid, now = dev.gritmark.core.time.Dates.startOfDay(LocalDate.of(2026, 12, 7)) + 7_200_000)
        val after = repo.observeWeek(res.planId) { 1 }.filterNotNull().first()
        assertEquals(SessionStatus.DONE, after.days[0].sessions.single().second)

        // Export → parse again: same schedule.
        val exported = repo.exportPlan(res.planId)!!
        val again = PlanTransfer.parse(exported).plan!!
        val orig = PlanTransfer.parse(example).plan!!
        assertEquals(orig.sessions.map { Triple(it.week, it.weekday, it.kind) }.toSet(), again.sessions.map { Triple(it.week, it.weekday, it.kind) }.toSet())
        assertNotNull(again.routines.firstOrNull { it.name == "Lift A" })
        // Run workouts: imported, linked from the sessions, and exported again.
        val w = runs.all().single()
        assertEquals("6 x 400", w.name)
        assertEquals(1, repo.observeWeek(res.planId) { 1 }.filterNotNull().first().days.flatMap { it.sessions }.count { it.first.runWorkoutId == w.id })
        assertEquals("6 x 400", again.sessions.first { it.workout != null }.workout)
        assertEquals(1, again.runWorkouts.size)
        db.close()
    }
}
