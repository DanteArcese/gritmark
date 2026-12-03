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

    @Test fun runSessionTimeAndDistance() = runBlocking {
        val json = """{ "name": "Easy", "start": "2026-12-07", "weeks": 2, "sessions": [
            { "day": "Tue", "type": "run", "title": "Easy run", "time": "35 min" },
            { "day": "Thu", "type": "run", "title": "Steady", "distance": "5 km" },
            { "day": "Sat", "type": "run", "title": "Bad", "time": "soon" },
            { "day": "Mon", "type": "lift", "routine": "Lift A", "time": "30 min" } ],
          "routines": [ { "name": "Lift A", "exercises": [ { "name": "Squat", "sets": 3, "reps": "5" } ] } ] }"""
        val p = PlanTransfer.parse(json)
        val runs = p.plan!!.sessions.filter { it.kind == SessionKind.RUN }.associateBy { it.title }
        assertEquals(2100.0, runs.getValue("Easy run").seconds!!, 0.0)
        assertEquals(5000.0, runs.getValue("Steady").meters!!, 0.0)
        assertTrue(p.problems.toString(), p.problems.any { "soon" in it })
        assertEquals(null, p.plan!!.sessions.first { it.kind == SessionKind.LIFT }.seconds)

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        val hc = HealthConnectManager(ctx)
        val settings = dev.gritmark.core.settings.SettingsRepository(ctx)
        val workouts = WorkoutRepository(db, hc, settings)
        val acts = ActivityRepository(db, hc)
        val repo = PlanRepository(db, workouts, acts, dev.gritmark.activity.workout.RunWorkoutRepository(db, acts, settings), settings)
        val id = repo.importPlan(p.plan!!).planId
        val stored = db.planDao().sessions(id).filter { it.kind == SessionKind.RUN }.associateBy { it.title }
        assertEquals(2100.0, stored.getValue("Easy run").targetSeconds!!, 0.0)
        assertEquals(5000.0, stored.getValue("Steady").targetMeters!!, 0.0)
        val again = PlanTransfer.parse(repo.exportPlan(id)!!).plan!!.sessions.filter { it.kind == SessionKind.RUN }.associateBy { it.title }
        assertEquals(2100.0, again.getValue("Easy run").seconds!!, 0.0)
        assertEquals(5000.0, again.getValue("Steady").meters!!, 0.0)
        // A changed length shows up as a change on re-import.
        val changed = PlanTransfer.parse(json.replace("35 min", "40 min")).plan!!
        val D = dev.gritmark.plan.data.PlanDiff
        val diff = D.changes(db.planDao().plan(id)!!, db.planDao().sessions(id).map { D.ofStored(it, { "Lift A" }, { null }) }, changed, changed.sessions.map(D::ofDraft))
        assertTrue(diff.toString(), diff.any { "details" in it })
        db.close()
    }

    @Test fun typedRunLengths() {
        assertEquals(1800.0 to null, dev.gritmark.plan.ui.parseRunLength("30 min"))
        assertEquals(1800.0 to null, dev.gritmark.plan.ui.parseRunLength("30"))
        assertEquals(1800.0 to null, dev.gritmark.plan.ui.parseRunLength("30 m"))
        assertEquals(2700.0 to null, dev.gritmark.plan.ui.parseRunLength("45:00"))
        assertEquals(null to 400.0, dev.gritmark.plan.ui.parseRunLength("400 m"))
        assertEquals(null to 5000.0, dev.gritmark.plan.ui.parseRunLength("5 km"))
        assertEquals(3 * 1609.344, dev.gritmark.plan.ui.parseRunLength("3 mi")!!.second!!, 1e-6)
        assertEquals(null, dev.gritmark.plan.ui.parseRunLength("soon"))
        assertEquals("30 min", dev.gritmark.plan.ui.runLengthText(1800.0, null))
        assertEquals("5 km", dev.gritmark.plan.ui.runLengthText(null, 5000.0))
        assertEquals("3.1 mi", dev.gritmark.plan.ui.runLengthText(null, 3.1 * 1609.344))
    }
}
