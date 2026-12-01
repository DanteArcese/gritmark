package dev.gritmark.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.workout.data.ExerciseAlternatives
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

/** Issue #12: swapping an exercise mid-workout. */
@RunWith(RobolectricTestRunner::class)
class SwapExerciseTest {
    private lateinit var db: GritmarkDatabase
    private lateinit var repo: WorkoutRepository

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        repo = WorkoutRepository(db, HealthConnectManager(ctx), SettingsRepository(ctx))
    }
    @After fun tearDown() = db.close()

    private suspend fun ex(name: String) = repo.observeExercises().first().first { it.name == name }

    @Test fun ranksStandIns() = runBlocking {
        repo.ensureSeeded()
        val lib = repo.observeExercises().first()
        val forLegPress = ExerciseAlternatives.rank(ex("Leg Press"), lib).take(5).map { it.first.name }
        assertTrue(forLegPress.toString(), "Hack Squat" in forLegPress)
        val forPullUp = ExerciseAlternatives.rank(ex("Pull-Up"), lib).take(5).map { it.first.name }
        assertTrue(forPullUp.toString(), "Lat Pulldown" in forPullUp)
        assertTrue(ExerciseAlternatives.rank(ex("Pull-Up"), lib).none { it.first.name == "Pull-Up" })
    }

    @Test fun swapKeepsSlotAndUsesNewHistory() = runBlocking {
        repo.ensureSeeded()
        // History for Hack Squat: 3 × 8 @ 100 kg.
        val past = repo.createPastWorkout(null, 1_000_000L)
        repo.addExercise(past, ex("Hack Squat").id)
        repo.observeWorkout(past).first()!!.exercises.single().sets.forEach { repo.setWeightReps(it.id, 100.0, 8) }
        repo.saveEdits(past)

        repo.importRoutines(RoutineTransfer.parse("""{"name": "Legs", "exercises": [
            {"name": "Leg Press", "sets": 3, "reps": "10-12", "rest": 120, "superset": "A"},
            {"name": "Leg Extension", "sets": 3, "reps": "12", "superset": "A"},
            {"name": "Lying Leg Curl", "sets": 3, "reps": "12"}
        ]}""").routines)
        val routine = repo.observeRoutines().first().single()
        val wid = repo.startWorkout(routine.id)
        val slot = repo.observeWorkout(wid).first()!!.ordered[0]
        repo.swapExercise(slot.item.id, ex("Hack Squat").id, updateRoutine = false)

        val after = repo.observeWorkout(wid).first()!!.ordered
        assertEquals(listOf("Hack Squat", "Leg Extension", "Lying Leg Curl"), after.map { it.exercise.name })
        val s = after[0]
        assertEquals(slot.item.id, s.item.id)           // same slot
        assertTrue(s.item.supersetWithNext)             // superset kept
        assertEquals(120, s.item.restSeconds)
        assertEquals(listOf(10, 10, 10), s.sets.map { it.reps }) // rep targets kept
        assertEquals(listOf(100.0, 100.0, 100.0), s.sets.map { it.weightKg }) // new exercise's history
        assertTrue(s.item.suggestion, s.item.suggestion.startsWith("Swapped from Leg Press"))
        // The routine is unchanged unless asked.
        assertEquals("Leg Press", repo.routineItemsFull(routine.id).first().exercise.name)
    }

    @Test fun swapAfterSomeSetsAndUpdateRoutine() = runBlocking {
        repo.ensureSeeded()
        repo.importRoutines(RoutineTransfer.parse("""{"name": "Pull", "exercises": [
            {"name": "Pull-Up", "sets": 3, "reps": "8"}, {"name": "Barbell Row", "sets": 3, "reps": "8"}
        ]}""").routines)
        val routine = repo.observeRoutines().first().single()
        val wid = repo.startWorkout(routine.id)
        val first = repo.observeWorkout(wid).first()!!.ordered[0]
        repo.setCompleted(first.sets[0].id, System.currentTimeMillis()) // one set of pull-ups done
        repo.swapExercise(first.item.id, ex("Lat Pulldown").id, updateRoutine = true)

        val after = repo.observeWorkout(wid).first()!!.ordered
        assertEquals(listOf("Pull-Up", "Lat Pulldown", "Barbell Row"), after.map { it.exercise.name })
        assertEquals(1, after[0].sets.size)  // the done set stays with pull-ups
        assertEquals(2, after[1].sets.size)  // the rest moved to the new exercise
        assertEquals("Lat Pulldown", repo.routineItemsFull(routine.id).first().exercise.name) // permanent
    }
}
