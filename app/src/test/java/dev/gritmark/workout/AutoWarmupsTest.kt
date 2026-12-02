package dev.gritmark.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.workout.data.BarbellSetup
import dev.gritmark.workout.data.Exercise
import dev.gritmark.workout.data.ImportStatus
import dev.gritmark.workout.data.RoutineTransfer
import dev.gritmark.workout.data.Warmups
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

/** Issue #28: warm-ups set per routine exercise, Smith machine bars, JSON. */
@RunWith(RobolectricTestRunner::class)
class AutoWarmupsTest {
    private lateinit var db: GritmarkDatabase
    private lateinit var repo: WorkoutRepository

    @Before fun setUp() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        val settings = SettingsRepository(ctx)
        settings.setUnitSystem(UnitSystem.METRIC); settings.setBarbell(BarbellSetup())
        repo = WorkoutRepository(db, HealthConnectManager(ctx), settings)
    }
    @After fun tearDown() = db.close()

    private val file = """{"name": "Lift A", "exercises": [
        {"name": "Bench Press", "sets": 2, "reps": 5, "weight": 100, "warmups": true},
        {"name": "Smith Machine Squat", "sets": 2, "reps": 5, "weight": 100, "warmups": "bar×10, 60%×5, 80%×2"},
        {"name": "Lat Pulldown", "sets": 2, "reps": 10, "weight": 50},
        {"name": "Leg Curl", "sets": 2, "reps": 10, "warmups": "lots"}
    ]}"""

    @Test fun parsing() {
        assertEquals(Warmups.DEFAULT to true, Warmups.normalize("true"))
        assertEquals(null to true, Warmups.normalize("false"))
        assertEquals("bar×10, 60%×5, 80%×2" to true, Warmups.normalize("Bar x10; 60% x5, 80%×2"))
        assertEquals(null to false, Warmups.normalize("lots"))
        val r = RoutineTransfer.parse(file)
        val ex = r.routines.single().exercises
        assertEquals(Warmups.DEFAULT, ex[0].warmups)
        assertEquals("bar×10, 60%×5, 80%×2", ex[1].warmups)
        assertNull(ex[2].warmups)
        assertTrue(r.problems.toString(), r.problems.single().contains("couldn't read warmups \"lots\""))
        assertTrue(Warmups.usesBar(Exercise(name = "Smith squat", primaryMuscle = "Quads", equipment = "Machine")))
        assertFalse(Warmups.usesBar(Exercise(name = "Leg Press", primaryMuscle = "Quads", equipment = "Machine")))
    }

    @Test fun startingARoutineAddsThem() = runBlocking {
        repo.importRoutines(RoutineTransfer.parse(file).routines)
        val routine = repo.observeRoutines().first().single()
        val w = repo.observeWorkout(repo.startWorkout(routine.id)).first()!!.ordered
        // Bench: Settings ramp, barbell → bar×10, 40%, 60%, 80% of 100 kg, then the work sets.
        assertEquals(listOf(20.0, 40.0, 60.0, 80.0, 100.0, 100.0), w[0].sets.map { it.weightKg })
        assertEquals(listOf(true, true, true, true, false, false), w[0].sets.map { it.isWarmup })
        // Smith squat ("Machine"): its custom ramp still starts with the empty bar and rounds to plates.
        assertEquals("Smith Machine Squat", w[1].exercise.name)
        assertEquals(listOf(20.0 to 10, 60.0 to 5, 80.0 to 2), w[1].sets.filter { it.isWarmup }.map { it.weightKg to it.reps })
        assertTrue(w[2].sets.none { it.isWarmup }) // no warm-ups asked for

        // Changing set 1's weight redoes the ramp; once a warm-up is done it stays put.
        val first = w[0].sets.first { !it.isWarmup }
        repo.setWeight(first.id, 60.0); repo.refreshWarmups(first.id, first.workoutExerciseId)
        assertEquals(listOf(20.0, 25.0, 35.0, 47.5), repo.observeWorkout(w[0].item.workoutId).first()!!.ordered[0].sets.filter { it.isWarmup }.map { it.weightKg })
        val warm = repo.observeWorkout(w[0].item.workoutId).first()!!.ordered[0].sets.first { it.isWarmup }
        repo.setCompleted(warm.id, 1)
        repo.setWeight(first.id, 80.0); repo.refreshWarmups(first.id, first.workoutExerciseId)
        assertEquals(47.5, repo.observeWorkout(w[0].item.workoutId).first()!!.ordered[0].sets.filter { it.isWarmup }.last().weightKg, 0.0)
    }

    @Test fun ownBarWeightAndSeeds() = runBlocking {
        repo.ensureSeeded()
        val smith = repo.observeExercises().first().first { it.name == "Smith Machine Bench Press" }
        assertTrue(smith.usesBar)
        repo.saveExercise(smith.copy(barKg = 10.0)) // a counterbalanced Smith bar
        val wid = repo.startWorkout(null)
        repo.addExercise(wid, smith.id)
        val we = repo.observeWorkout(wid).first()!!.exercises.single()
        we.sets.forEach { repo.setWeightReps(it.id, 60.0, 5) }
        repo.addWarmups(we.item.id)
        assertEquals(10.0, repo.observeWorkout(wid).first()!!.ordered.single().sets.first().weightKg, 0.0)
    }

    @Test fun existingLibrariesGetTheSmithLifts() = runBlocking {
        db.exerciseDao().insert(Exercise(name = "Bench Press", primaryMuscle = "Chest", equipment = "Barbell"))
        repo.ensureSeeded()
        val names = repo.observeExercises().first().map { it.name }
        assertTrue(names.containsAll(listOf("Smith Machine Squat", "Smith Machine Bench Press", "Smith Machine Romanian Deadlift", "Smith Machine Calf Raise")))
        assertEquals(5, names.size) // only the new seeds were added
    }

    @Test fun exportAndReimport() = runBlocking {
        repo.importRoutines(RoutineTransfer.parse(file).routines)
        val back = RoutineTransfer.parse(repo.exportRoutines()).routines.single().exercises
        assertEquals(Warmups.DEFAULT, back[0].warmups)
        assertEquals("bar×10, 60%×5, 80%×2", back[1].warmups)
        assertEquals(ImportStatus.UNCHANGED, repo.previewRoutines(RoutineTransfer.parse(repo.exportRoutines()).routines).single().status)
        val changed = RoutineTransfer.parse(file.replace("\"warmups\": true", "\"warmups\": false")).routines
        val p = repo.previewRoutines(changed).single()
        assertTrue(p.changes.toString(), p.changes.any { it == "Bench Press: warm-ups default → off" })
        repo.importRoutines(changed)
        assertNull(repo.routineItemsFull(repo.observeRoutines().first().single().id).first().item.warmups)
    }
}
