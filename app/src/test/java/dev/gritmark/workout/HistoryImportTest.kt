package dev.gritmark.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.workout.data.WorkoutRepository
import dev.gritmark.workout.history.Csv
import dev.gritmark.workout.history.HistoryFormat
import dev.gritmark.workout.history.HistoryFormats
import dev.gritmark.workout.history.HistoryImporter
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
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class HistoryImportTest {
    private fun fixture(n: String) = javaClass.classLoader!!.getResource("fixtures/$n")!!.readText()
    private lateinit var db: GritmarkDatabase
    private lateinit var repo: WorkoutRepository
    private lateinit var importer: HistoryImporter
    private val zone = ZoneId.of("UTC")

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        repo = WorkoutRepository(db, HealthConnectManager(ctx), SettingsRepository(ctx))
        importer = HistoryImporter(db, repo)
    }
    @After fun tearDown() = db.close()

    @Test fun csvReader() {
        assertEquals(listOf(listOf("a", "b,c", "say \"hi\""), listOf("1", "", "x\ny")), Csv.parse("a,\"b,c\",\"say \"\"hi\"\"\"\r\n1,,\"x\ny\"\n"))
        assertEquals(listOf(listOf("a", "b"), listOf("1", "2")), Csv.parse("a;b\n1;2"))
    }

    @Test fun strong() {
        val p = HistoryFormats.parse(fixture("history_strong.csv"), weightsInLb = true)
        assertEquals(HistoryFormat.STRONG, p.format)
        assertTrue(p.unitAmbiguous)
        assertEquals(2, p.workouts.size)
        val a = p.workouts[0]
        assertEquals(LocalDateTime.of(2026, 11, 2, 7, 15), a.start)
        assertEquals(3900L, a.durationSeconds)
        assertEquals("Felt good", a.notes)
        assertEquals(listOf("Squat (Barbell)", "Bench Press (Dumbbell)", "Bicep Curl (Barbell)", "Zercher Carry"), a.exercises.map { it.name })
        assertEquals(185 * HistoryFormats.LB, a.exercises[0].sets[1].weightKg, 1e-9)
        assertEquals(8.5, a.exercises[0].sets[2].rpe!!, 1e-9)
        assertEquals(0, a.exercises[3].sets.single().reps) // carry: weight, no reps
        // Pull-ups: bodyweight sets with reps only.
        assertEquals(listOf(8, 7), p.workouts[1].exercises.last().sets.map { it.reps })
        // Same file, kg.
        assertEquals(185.0, HistoryFormats.parse(fixture("history_strong.csv"), false).workouts[0].exercises[0].sets[1].weightKg, 1e-9)
    }

    @Test fun hevyAndGeneric() {
        val h = HistoryFormats.parse(fixture("history_hevy.csv"), weightsInLb = true)
        assertEquals(HistoryFormat.HEVY, h.format)
        assertFalse(h.unitAmbiguous) // weight_kg says so; the lb choice is ignored
        val w = h.workouts.single()
        assertEquals(3900L, w.durationSeconds)
        assertTrue(w.exercises[0].sets[0].warmup)
        assertEquals(82.5, w.exercises[0].sets[2].weightKg, 1e-9)

        val g = HistoryFormats.parse(fixture("history_generic.csv"), weightsInLb = false)
        assertEquals(HistoryFormat.GENERIC, g.format)
        assertEquals(2, g.workouts.size)
        val up = g.workouts[0]
        assertTrue(up.exercises[0].sets[0].warmup)
        assertEquals(135 * HistoryFormats.LB, up.exercises[1].sets[0].weightKg, 1e-9) // per-row unit
        assertEquals("grip, then pull", up.exercises[1].notes)
        assertEquals(100.5, g.workouts[1].exercises[0].sets[0].weightKg, 1e-9)    // decimal comma
        assertEquals(12, g.workouts[1].start.hour)                                  // date only → noon

        assertNull(HistoryFormats.parse("foo,bar\n1,2", false).format)
    }

    @Test fun importMatchesDedupesAndFeedsHistory() = runBlocking {
        val p = HistoryFormats.parse(fixture("history_strong.csv"), weightsInLb = true)
        val pv = importer.preview(p, zone)
        assertEquals("Back Squat", pv.matches["Squat (Barbell)"]!!.name)
        assertEquals("Dumbbell Bench Press", pv.matches["Bench Press (Dumbbell)"]!!.name)
        assertEquals("Barbell Curl", pv.matches["Bicep Curl (Barbell)"]!!.name)
        assertEquals("Deadlift", pv.matches["Deadlift (Barbell)"]!!.name)
        assertEquals("Pull-Up", pv.matches["Pull Up"]!!.name)
        assertNull(pv.matches["Zercher Carry"])
        assertEquals(0, pv.duplicates)

        val r = importer.import(p, pv.matches.mapValues { it.value?.id }, zone)
        assertEquals(2, r.workouts); assertEquals(9, r.sets); assertEquals(1, r.created); assertEquals(0, r.skipped)
        val history = repo.observeHistory().first()
        assertEquals(2, history.size)
        assertTrue(history.all { it.endedAt != null })
        // "Last time" for squats comes from the import.
        val squat = pv.matches["Squat (Barbell)"]!!
        assertEquals(listOf(135, 185, 185).map { it * HistoryFormats.LB }, repo.lastSets(squat.id).map { it.weightKg })
        assertTrue(repo.lastSets(squat.id).all { it.completedAt != null })
        assertEquals(3, repo.observeExerciseHistory(squat.id).first().size) // charts and records see every set

        // Importing the same file again adds nothing.
        assertEquals(2, importer.preview(p, zone).duplicates)
        val again = importer.import(p, pv.matches.mapValues { it.value?.id }, zone)
        assertEquals(0, again.workouts); assertEquals(2, again.skipped)
        assertEquals(2, repo.observeHistory().first().size)
    }
}
