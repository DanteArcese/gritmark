package dev.gritmark.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WorkoutRepositoryTest {
    private lateinit var db: GritmarkDatabase
    private lateinit var repo: WorkoutRepository

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).allowMainThreadQueries().build()
        repo = WorkoutRepository(db, HealthConnectManager(ctx), dev.gritmark.core.settings.SettingsRepository(ctx))
    }

    @After fun tearDown() = db.close()

    @Test fun fullWorkoutFlow() = runTest {
        repo.ensureSeeded(); repo.ensureSeeded()
        val exercises = repo.observeExercises().first()
        assertTrue(exercises.size >= 100)
        val bench = exercises.first { it.name == "Bench Press" }

        // Routine with targets
        val routineId = repo.createRoutine("Push")
        repo.addToRoutine(routineId, bench.id)
        val item = repo.observeRoutineItems(routineId).first().single().item
        repo.updateRoutineItem(item.copy(targetSets = 2, targetRepsMin = 5))

        // First workout: 2 empty sets at target reps
        val w1 = repo.startWorkout(routineId, now = 1_000)
        assertEquals(w1, repo.startWorkout(null)) // only one active
        var full = repo.observeWorkout(w1).first()!!
        val sets = full.exercises.single().sets.sortedBy { it.setIndex }
        assertEquals(listOf(0.0 to 5, 0.0 to 5), sets.map { it.weightKg to it.reps })
        repo.updateSet(sets[0].copy(weightKg = 80.0, reps = 5, completedAt = 1_500))
        // sets[1] stays unticked and must be dropped on finish
        assertTrue(repo.finishWorkout(w1, now = 2_000))
        full = repo.observeWorkout(w1).first()!!
        assertEquals(1, full.exercises.single().sets.size)
        assertNull(repo.observeActiveWorkout().first())

        // Second workout prefills from the first ("same as last time")
        val w2 = repo.startWorkout(routineId, now = 10_000)
        val s2 = repo.observeWorkout(w2).first()!!.exercises.single().sets.sortedBy { it.setIndex }
        assertEquals(listOf(80.0 to 5, 80.0 to 5), s2.map { it.weightKg to it.reps })
        s2.forEach { repo.updateSet(it.copy(completedAt = 11_000)) }
        repo.finishWorkout(w2, now = 12_000)

        val history = repo.observeHistory().first()
        assertEquals(listOf(w2, w1), history.map { it.id })
        assertEquals(800.0, history.first().volumeKg, 1e-9)
        assertEquals(3, repo.observeExerciseHistory(bench.id).first().size)
    }

    @Test fun emptyWorkoutIsDeletedOnFinish() = runTest {
        val id = repo.startWorkout(null)
        assertFalse(repo.finishWorkout(id))
        assertNull(repo.observeWorkout(id).first())
    }

    @Test fun routineReorder() = runTest {
        repo.ensureSeeded()
        val ex = repo.observeExercises().first().take(3)
        val r = repo.createRoutine("A")
        ex.forEach { repo.addToRoutine(r, it.id) }
        repo.moveRoutineItem(r, 2, 0)
        assertEquals(listOf(ex[2].id, ex[0].id, ex[1].id), repo.observeRoutineItems(r).first().map { it.exercise.id })
        repo.removeRoutineItem(repo.observeRoutineItems(r).first()[1].item)
        assertEquals(listOf(0, 1), repo.observeRoutineItems(r).first().map { it.item.sortOrder })
    }
}
