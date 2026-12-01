package dev.gritmark.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.workout.data.PersonalRecordCalculator
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Issue #13: fixing a finished workout and logging one after the fact. */
@RunWith(RobolectricTestRunner::class)
class EditWorkoutTest {
    private lateinit var db: GritmarkDatabase
    private lateinit var repo: WorkoutRepository
    private val day = 86_400_000L

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        repo = WorkoutRepository(db, HealthConnectManager(ctx), SettingsRepository(ctx))
    }
    @After fun tearDown() = db.close()

    private suspend fun bench() = repo.observeExercises().first().first { it.name == "Bench Press" }

    /** A finished workout with one bench set of [kg] × [reps] at [start]. */
    private suspend fun logged(start: Long, kg: Double, reps: Int): Long {
        val id = repo.createPastWorkout(null, start)
        repo.addExercise(id, bench().id)
        val we = repo.observeWorkout(id).first()!!.exercises.single()
        we.sets.drop(1).forEach { repo.deleteSet(it) }
        val s = we.sets.firstOrNull() ?: run { repo.addSet(we.item); repo.observeWorkout(id).first()!!.exercises.single().sets.single() }
        repo.setWeightReps(s.id, kg, reps)
        assertTrue(repo.saveEdits(id))
        return id
    }

    @Test fun typoFixUpdatesRecordsAndPrevious() = runBlocking {
        repo.ensureSeeded()
        val t0 = 1_000 * day
        val a = logged(t0, 80.0, 5)
        val typo = logged(t0 + 2 * day, 800.0, 5) // fake PR
        val history = { runBlocking { repo.observeExerciseHistory(bench().id).first() } }
        assertEquals(800.0, PersonalRecordCalculator.compute(history()).heaviest!!.weightKg, 0.0)

        // Fix it: 82.5 kg.
        val set = repo.observeWorkout(typo).first()!!.exercises.single().sets.single()
        repo.setWeight(set.id, 82.5)
        assertTrue(repo.saveEdits(typo))
        assertEquals(82.5, PersonalRecordCalculator.compute(history()).heaviest!!.weightKg, 0.0)
        assertEquals(82.5, repo.lastSets(bench().id).single().weightKg, 0.0) // next session's "previous"
        // Editing the older one shows the session before it as "previous", not itself.
        assertTrue(repo.lastSetsBefore(bench().id, t0).isEmpty())
        assertEquals(80.0, repo.lastSetsBefore(bench().id, t0 + 2 * day).single().weightKg, 0.0)
        assertEquals(2, repo.observeHistory().first().size)
        assertTrue(a > 0)
    }

    @Test fun pastWorkoutTimesAndCleanup() = runBlocking {
        repo.ensureSeeded()
        val id = repo.createPastWorkout(null, 5_000 * day)
        repo.addExercise(id, bench().id)
        val we = repo.observeWorkout(id).first()!!.exercises.single()
        repo.addSet(we.item); repo.addSet(we.item)
        val sets = repo.observeWorkout(id).first()!!.exercises.single().sets
        repo.setWeightReps(sets[0].id, 60.0, 10)
        sets.drop(1).forEach { repo.setWeightReps(it.id, 0.0, 0) } // left empty
        // Logged later: move it to the right day and make it 45 minutes.
        repo.setWorkoutTimes(id, 4_000 * day + 7 * 3_600_000, 45 * 60_000)
        assertTrue(repo.saveEdits(id))
        val w = repo.observeWorkout(id).first()!!
        assertEquals(4_000 * day + 7 * 3_600_000, w.workout.startedAt)
        assertEquals(45 * 60_000L, w.workout.endedAt!! - w.workout.startedAt)
        val kept = w.exercises.single().sets
        assertEquals(1, kept.size)                    // empty sets dropped
        assertTrue(kept.all { it.completedAt != null }) // filled ones count as done
        assertNull(repo.observeActiveWorkout().first()) // never becomes "in progress"

        // Removing everything deletes the workout.
        repo.deleteSet(kept.single())
        assertFalse(repo.saveEdits(id))
        assertNull(repo.observeWorkout(id).first())
    }

    @Test fun pastWorkoutFromRoutine() = runBlocking {
        repo.ensureSeeded()
        val r = repo.createRoutine("Push")
        repo.addToRoutine(r, bench().id)
        val id = repo.createPastWorkout(r, 6_000 * day)
        val w = repo.observeWorkout(id).first()!!
        assertEquals("Push", w.workout.name)
        assertEquals(bench().id, w.exercises.single().exercise.id)
        assertTrue(w.exercises.single().sets.isNotEmpty())
    }
}
