package dev.gritmark.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.workout.data.Exercise
import dev.gritmark.workout.data.ExerciseMatcher
import dev.gritmark.workout.data.RoutineTransfer
import dev.gritmark.workout.data.SeedExercises
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoutineTransferTest {
    private val doc = javaClass.classLoader!!.getResource("fixtures/routines_example.json")?.readText()

    @Test fun parsesLenientInput() {
        val text = """
            Sure! Here are your routines:
            ```json
            [{"name": "Push", "exercises": [
               {"name": "Bench Press", "sets": "4", "reps": "6–8", "rest": "2:30"},
               "Dips",
               {"name": "Cable Fly", "reps": 15, "rest": "1 min",},
               {"sets": 3}
            ]}]
            ```
            Let me know if you want changes.
        """.trimIndent()
        val r = RoutineTransfer.parse(text)
        assertEquals(1, r.routines.size)
        val ex = r.routines[0].exercises
        assertEquals(listOf("Bench Press", "Dips", "Cable Fly"), ex.map { it.name })
        assertEquals(4, ex[0].sets); assertEquals(6, ex[0].repsMin); assertEquals(8, ex[0].repsMax); assertEquals(150, ex[0].restSeconds)
        assertEquals(3, ex[1].sets); assertEquals(8, ex[1].repsMin); assertEquals(12, ex[1].repsMax); assertEquals(90, ex[1].restSeconds)
        assertEquals(15, ex[2].repsMin); assertEquals(60, ex[2].restSeconds)
        assertTrue(r.problems.single().contains("no name"))
    }

    @Test fun reportsGarbage() {
        assertTrue(RoutineTransfer.parse("hello").problems.single().startsWith("No JSON"))
        assertTrue(RoutineTransfer.parse("{\"name\": ").problems.single().startsWith("That isn't valid JSON"))
        assertEquals(90, RoutineTransfer.rest("90s")); assertEquals(120, RoutineTransfer.rest("2 min")); assertEquals(90, RoutineTransfer.rest("1:30"))
    }

    @Test fun matchesLikeAPerson() {
        val lib = SeedExercises.all.mapIndexed { i, e -> e.copy(id = i + 1L) }
        fun m(n: String, eq: String? = null) = ExerciseMatcher.match(n, eq, lib)?.name
        assertEquals("Bench Press", m("bench press"))
        assertEquals("Bench Press", m("Barbell Bench Press"))
        assertEquals("Pull-Up", m("pull ups"))
        assertEquals("Dip", m("Dips"))
        assertEquals("Dumbbell Row", m("DB row"))
        assertEquals("Dumbbell Row", m("Row", "Dumbbell"))
        assertNull(m("Sled Push"))
    }

    @Test fun importExportRoundTrip() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).allowMainThreadQueries().build()
        val repo = WorkoutRepository(db, HealthConnectManager(ctx), dev.gritmark.core.settings.SettingsRepository(ctx))
        val plan = RoutineTransfer.parse(doc!!).routines
        assertEquals(setOf("Sled Push"), repo.unmatchedExercises(plan))
        val res = repo.importRoutines(plan)
        assertEquals(2, res.routines); assertEquals(7, res.exercises); assertEquals(listOf("Sled Push"), res.newExercises)
        val sled = repo.observeExercises().first().single { it.name == "Sled Push" }
        assertEquals("Quads", sled.primaryMuscle); assertTrue(sled.isCustom)

        // Export → import again gives identical routines (and no new custom exercises).
        val exported = repo.exportRoutines()
        val again = RoutineTransfer.parse(exported).routines
        assertEquals(plan.map { it.name }, again.map { it.name })
        assertEquals(plan.flatMap { r -> r.exercises.map { listOf(it.sets, it.repsMin, it.repsMax, it.restSeconds) } },
            again.flatMap { r -> r.exercises.map { listOf(it.sets, it.repsMin, it.repsMax, it.restSeconds) } })
        assertTrue(repo.unmatchedExercises(again).isEmpty())
        db.close()
    }

    @Suppress("unused") private val keep: Exercise? = null
}
