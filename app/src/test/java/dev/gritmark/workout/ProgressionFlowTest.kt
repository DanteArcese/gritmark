package dev.gritmark.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.workout.data.ProgressionRule
import dev.gritmark.workout.data.RoutineTransfer
import dev.gritmark.workout.data.SetTarget
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProgressionFlowTest {
    private lateinit var db: GritmarkDatabase
    private lateinit var repo: WorkoutRepository
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        runBlocking { SettingsRepository(ctx).setUnitSystem(UnitSystem.METRIC) }
        repo = WorkoutRepository(db, HealthConnectManager(ctx), SettingsRepository(ctx))
    }
    @After fun tearDown() = db.close()

    /** Logs a session of the routine with these (weight, reps, rpe) per exercise and finishes it. */
    private suspend fun session(routineId: Long, at: Long, sets: Map<String, List<Triple<Double, Int, Double?>>>) {
        val id = repo.startWorkout(routineId, at)
        repo.observeWorkout(id).first()!!.exercises.forEach { e ->
            val plan = sets[e.exercise.name] ?: return@forEach
            e.sets.sortedBy { it.setIndex }.forEachIndexed { i, s ->
                val (kg, reps, rpe) = plan.getOrElse(i) { plan.last() }
                repo.updateSet(s.copy(weightKg = kg, reps = reps, rpe = rpe, completedAt = at + 1))
            }
        }
        repo.finishWorkout(id, at + 3_600_000)
    }

    @Test fun topSetAndSupersetAndDeload() = runBlocking {
        repo.ensureSeeded()
        val ex = repo.observeExercises().first()
        val squat = ex.first { it.name == "Back Squat" }; val curl = ex.first { it.name == "Dumbbell Curl" }; val press = ex.first { it.name == "Triceps Pushdown" }
        val r = repo.createRoutine("Lift A")
        listOf(squat, curl, press).forEach { repo.addToRoutine(r, it.id) }
        val items = repo.observeRoutineItems(r).first()
        repo.saveRoutineItem(items[0].item.copy(progression = ProgressionRule.TOP_SET), listOf(
            SetTarget(5, 5, 8.0, 9.0), SetTarget(8, 8, percentOfFirst = 0.875), SetTarget(8, 8, amrap = true, percentOfFirst = 0.875),
        ))
        repo.saveRoutineItem(items[1].item.copy(progression = ProgressionRule.DOUBLE, targetSets = 3, targetRepsMin = 10, targetRepsMax = 12, supersetWithNext = true), emptyList())

        session(r, 1_000_000, mapOf(
            "Back Squat" to listOf(Triple(100.0, 5, 8.5), Triple(87.5, 8, null), Triple(87.5, 9, null)),
            "Dumbbell Curl" to listOf(Triple(12.0, 12, null)),
        ))

        val w2 = repo.startWorkout(r, 100_000_000)
        val blocks = repo.observeWorkout(w2).first()!!.ordered
        val sq = blocks[0]
        assertEquals(listOf(105.0, 92.5, 92.5), sq.sets.map { it.weightKg })
        assertEquals(listOf("5 @8–9", "8 · 88%", "8+ · 88%"), sq.sets.map { it.targetLabel })
        assertTrue(sq.sets.last().amrap)
        assertEquals("+5 kg: top set 5 reps @ RPE 8.5 last time", sq.item.suggestion)
        val cu = blocks[1]
        assertEquals(List(3) { 14.5 }, cu.sets.map { it.weightKg }) // 12 + 2.5, added exactly (not snapped to 15)
        assertTrue(cu.item.supersetWithNext)
        assertFalse(blocks[2].item.supersetWithNext)

        repo.useLastWeights(sq.item)
        assertEquals(listOf(100.0, 87.5, 87.5), repo.observeWorkout(w2).first()!!.ordered[0].sets.map { it.weightKg })
        repo.discardWorkout(w2)

        // Two more sessions with no progress on the squat → deload offered, halves the sets.
        listOf(200_000_000L, 300_000_000L).forEach { t ->
            session(r, t, mapOf("Back Squat" to listOf(Triple(100.0, 4, 9.5), Triple(87.5, 7, null), Triple(87.5, 7, null))))
        }
        val w4 = repo.startWorkout(r, 400_000_000)
        val sq4 = repo.observeWorkout(w4).first()!!.ordered[0]
        assertTrue(sq4.item.deloadSuggested)
        repo.applyDeload(sq4.item)
        val after = repo.observeWorkout(w4).first()!!.ordered[0]
        assertEquals(1, after.sets.size)
        assertFalse(after.item.deloadSuggested)
    }

    @Test fun routineJsonV2RoundTrip() = runBlocking {
        val json = """{"routines": [{"name": "Lift A", "exercises": [
            {"name": "Back Squat", "sets": [{"reps": 5, "rir": "1-2"}, {"reps": 8, "percent": 87.5}, {"reps": "8+", "percent": 87.5}], "progression": "top set", "increment": "10 lb"},
            {"name": "Dumbbell Curl", "sets": 3, "reps": "10-12", "progression": "double", "superset": "A"},
            {"name": "Triceps Pushdown", "sets": 3, "reps": "10-12", "progression": "double", "superset": "A"},
            {"name": "Plank", "sets": 2, "reps": 1}
        ]}]}"""
        val plan = RoutineTransfer.parse(json)
        assertTrue(plan.problems.toString(), plan.problems.isEmpty())
        val sq = plan.routines[0].exercises[0]
        assertEquals(ProgressionRule.TOP_SET, sq.progression)
        assertEquals(10 * 0.45359237, sq.incrementKg!!, 1e-9)
        assertEquals(listOf(SetTarget(5, 5, 8.0, 9.0), SetTarget(8, 8, percentOfFirst = 0.875), SetTarget(8, 8, amrap = true, percentOfFirst = 0.875)), sq.perSet)

        repo.importRoutines(plan.routines)
        val again = RoutineTransfer.parse(repo.exportRoutines()).routines[0].exercises
        assertEquals(sq.perSet, again[0].perSet)
        assertEquals(sq.incrementKg!!, again[0].incrementKg!!, 1e-3)
        assertEquals(listOf(null, "A", "A", null), again.map { it.superset }) // labels regenerate from links
        assertEquals(ProgressionRule.DOUBLE, again[1].progression)
        // v1 files still parse exactly as before
        val v1 = RoutineTransfer.parse("""[{"name": "X", "exercises": [{"name": "Dips", "sets": 3, "reps": "6-8"}]}]""").routines[0].exercises[0]
        assertEquals(3, v1.sets); assertEquals(6, v1.repsMin); assertTrue(v1.perSet.isEmpty()); assertEquals(ProgressionRule.NONE, v1.progression)
    }
}
