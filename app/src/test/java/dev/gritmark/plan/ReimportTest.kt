package dev.gritmark.plan

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.workout.RunWorkoutRepository
import dev.gritmark.activity.workout.RunWorkoutTransfer
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.plan.data.MarkStatus
import dev.gritmark.plan.data.PlanDiff
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.plan.data.PlanTransfer
import dev.gritmark.workout.data.ImportMode
import dev.gritmark.workout.data.ImportStatus
import dev.gritmark.workout.data.RoutineTransfer
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** Issue #16: re-importing a routine or plan file updates it instead of duplicating it. */
@RunWith(RobolectricTestRunner::class)
class ReimportTest {
    private lateinit var db: GritmarkDatabase
    private lateinit var workouts: WorkoutRepository
    private lateinit var runs: RunWorkoutRepository
    private lateinit var plans: PlanRepository

    @Before fun setUp() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        val hc = HealthConnectManager(ctx)
        val settings = SettingsRepository(ctx).also { it.setUnitSystem(UnitSystem.METRIC) }
        workouts = WorkoutRepository(db, hc, settings)
        val acts = ActivityRepository(db, hc)
        runs = RunWorkoutRepository(db, acts, settings)
        plans = PlanRepository(db, workouts, acts, runs, settings)
    }
    @After fun tearDown() = db.close()

    private val routineV1 = """{"routines": [{"name": "Lift A", "exercises": [
        {"name": "Barbell Bench Press", "sets": 3, "reps": "6-8", "rest": 150},
        {"name": "Lat Pulldown", "sets": 3, "reps": "10-12"}]}]}"""
    private val routineV2 = """{"routines": [{"name": "lift a", "exercises": [
        {"name": "Bench Press", "sets": 4, "reps": "6-8", "rest": 150, "weight": 80},
        {"name": "Face Pull", "sets": 3, "reps": 15}]}]}"""

    @Test fun routinesUpdateInPlace() = runBlocking {
        val first = workouts.importRoutines(RoutineTransfer.parse(routineV1).routines)
        assertEquals(1, first.routines)
        val id = workouts.observeRoutines().first().single().id
        val wid = workouts.startWorkout(id) // history pointing at the routine

        // Same file again: nothing new, reported unchanged.
        assertEquals(ImportStatus.UNCHANGED, workouts.previewRoutines(RoutineTransfer.parse(routineV1).routines).single().status)
        val again = workouts.importRoutines(RoutineTransfer.parse(routineV1).routines)
        assertEquals(0, again.routines); assertEquals(1, again.unchanged)
        assertEquals(1, workouts.observeRoutines().first().size)

        // Edited file (different case, synonym name for bench): updates the same routine.
        val p = workouts.previewRoutines(RoutineTransfer.parse(routineV2).routines).single()
        assertEquals(ImportStatus.UPDATE, p.status)
        assertTrue(p.changes.toString(), p.changes.any { it.startsWith("Bench Press: 3 × 6–8 → 4 × 6–8") && it.contains("weight none → 80 kg") })
        assertTrue(p.changes.contains("+ Face Pull")); assertTrue(p.changes.contains("− Lat Pulldown"))
        val up = workouts.importRoutines(RoutineTransfer.parse(routineV2).routines)
        assertEquals(1, up.updated)
        val r = workouts.observeRoutines().first().single()
        assertEquals(id, r.id)
        assertEquals(listOf("Bench Press", "Face Pull"), workouts.routineItemsFull(id).map { it.exercise.name })
        assertEquals(id, workouts.observeWorkout(wid).first()!!.workout.routineId)

        // Copy keeps today's behaviour.
        workouts.importRoutines(RoutineTransfer.parse(routineV2).routines, mapOf("lift a" to ImportMode.COPY))
        assertEquals(2, workouts.observeRoutines().first().size)
    }

    private fun plan(tue: String, extra: String = "") = """{"name": "Base", "start": "2026-12-07", "weeks": 4, "sessions": [
        {"day": "Mon", "routine": "Lift A"},
        {"day": "$tue", "type": "run", "title": "Easy run"}$extra
    ], "routines": [{"name": "Lift A", "exercises": [{"name": "Bench Press", "sets": 3, "reps": "6-8"}]}]}"""

    @Test fun plansUpdateInPlaceAndKeepMarks() = runBlocking {
        val v1 = PlanTransfer.parse(plan("Tue")).plan!!
        val first = plans.importPlan(v1)
        assertEquals(ImportStatus.NEW, first.status)
        val sessions = db.planDao().sessions(first.planId)
        val monday = sessions.first { it.weekday == 1 }
        plans.mark(monday.id, LocalDate.of(2026, 12, 7), MarkStatus.DONE)

        // Unchanged file: nothing new.
        assertEquals(ImportStatus.UNCHANGED, plans.previewPlan(v1).plan.status)
        assertEquals(ImportStatus.UNCHANGED, plans.importPlan(v1).status)
        assertEquals(1, db.planDao().plans().size)

        // Run moved to Wednesday, a Friday run added.
        val v2 = PlanTransfer.parse(plan("Wed", """, {"day": "Fri", "type": "run", "title": "Tempo"}""")).plan!!
        val pv = plans.previewPlan(v2).plan
        assertEquals(ImportStatus.UPDATE, pv.status)
        assertTrue(pv.changes.toString(), pv.changes.any { it.startsWith("moved Tue run Easy run → Wed") })
        assertTrue(pv.changes.toString(), pv.changes.contains("+ Fri run Tempo"))
        val r = plans.importPlan(v2)
        assertEquals(ImportStatus.UPDATE, r.status)
        assertEquals(first.planId, r.planId)
        assertEquals(1, db.planDao().plans().size)
        assertTrue(db.planDao().plan(first.planId)!!.active)
        val after = db.planDao().sessions(first.planId)
        assertEquals(3, after.size)
        assertEquals(monday.id, after.first { it.weekday == 1 }.id) // Monday's done mark survives
        val marks = db.planDao().observeMarks(first.planId, LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 13)).first()
        assertEquals(listOf(monday.id), marks.map { it.sessionId })

        // Copy: a second plan.
        plans.importPlan(v2, ImportMode.COPY)
        assertEquals(2, db.planDao().plans().size)
    }

    @Test fun runWorkoutLabelsAndPlanDiffWords() = runBlocking {
        val defs = RunWorkoutTransfer.parse("""{"name": "Tempo", "steps": [{"type": "work", "time": "20:00", "pace": "tempo"}]}""").workouts
        assertEquals(ImportStatus.NEW, runs.preview(defs).single().status)
        runs.import(defs)
        assertEquals(ImportStatus.UNCHANGED, runs.preview(defs).single().status)
        val longer = RunWorkoutTransfer.parse("""{"name": "Tempo", "steps": [{"type": "work", "time": "25:00", "pace": "tempo"}]}""").workouts
        assertEquals(ImportStatus.UPDATE, runs.preview(longer).single().status)

        val s = PlanDiff.Sig(2, 3, dev.gritmark.plan.data.SessionKind.RUN, "Intervals", null, "Intervals", "")
        assertEquals("Wed run Intervals (week 2)", s.describe())
    }
}
