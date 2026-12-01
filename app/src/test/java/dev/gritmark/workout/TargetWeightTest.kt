package dev.gritmark.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.workout.data.Progression
import dev.gritmark.workout.data.RoutineTransfer
import dev.gritmark.workout.data.SetTarget
import dev.gritmark.workout.data.TargetWeight
import dev.gritmark.workout.data.TargetWeights
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Issue #10: starting weights in routines, their JSON and the prefill order. */
@RunWith(RobolectricTestRunner::class)
class TargetWeightTest {
    private val lb = Progression.LB

    @Test fun parsesWeights() {
        assertEquals(TargetWeight(kg = 100.0), TargetWeights.parse("100"))
        assertEquals(TargetWeight(kg = 102.5), TargetWeights.parse("102,5 kg"))
        assertEquals(225 * lb, TargetWeights.parse("225 lb")!!.kg!!, 1e-9)
        assertEquals(225 * lb, TargetWeights.parse("225lbs")!!.kg!!, 1e-9)
        assertEquals(0.75, TargetWeights.parse("75%1RM")!!.pct1Rm!!, 1e-9)
        assertEquals(0.8, TargetWeights.parse("80% of 1RM")!!.pct1Rm!!, 1e-9)
        assertEquals(TargetWeight(kg = 0.0), TargetWeights.parse("bodyweight"))
        assertNull(TargetWeights.parse("heavy"))
        assertNull(TargetWeights.parse("5 stone"))
        assertNull(TargetWeights.parse("300%"))
        // Editor: plain numbers are in the user's units.
        assertEquals(225 * lb, TargetWeights.fromEditText("225", imperial = true)!!.kg!!, 1e-9)
        assertEquals("225", TargetWeights.editText(225 * lb, null, imperial = true))
        assertEquals("75%", TargetWeights.editText(null, 0.75, imperial = false))
        assertEquals(" @ 225 lb / 75%1RM", TargetWeights.summary(225 * lb, null, listOf(SetTarget(5, 5, pct1Rm = 0.75)), imperial = true))
    }

    @Test fun firstSessionOrder() {
        val targets = listOf(SetTarget(5, 5, weightKg = 100.0), SetTarget(8, 8, percentOfFirst = 0.875), SetTarget(8, 8))
        assertEquals(listOf(100.0 to 5, 87.5 to 8, 60.0 to 8), Progression.firstSession(targets, 60.0, null, null, 2.5))
        // % of 1RM needs an estimate; then it's rounded to loadable plates.
        val pct = listOf(SetTarget(5, 5, pct1Rm = 0.8), SetTarget(5, 5))
        assertEquals(listOf(97.5 to 5, 0.0 to 5), Progression.firstSession(pct, null, null, 121.0, 2.5))
        assertEquals(listOf(0.0 to 5, 0.0 to 5), Progression.firstSession(pct, null, null, null, 2.5))
        assertTrue(Progression.hasStartWeights(pct, null, null))
    }

    @Test fun jsonRoundTripAndProblems() {
        val text = """{"routines": [{"name": "Lift A", "exercises": [
            {"name": "Back Squat", "progression": "top set", "sets": [{"reps": 5, "weight": "225 lb"}, {"reps": 8, "percent": 87.5}]},
            {"name": "Bench Press", "sets": 3, "reps": "6-8", "weight": 80},
            {"name": "Romanian Deadlift", "sets": 3, "reps": 8, "weight": "70%1RM"},
            {"name": "Lat Pulldown", "sets": 3, "reps": 10, "weight": "medium"}
        ]}]}"""
        val r = RoutineTransfer.parse(text)
        val ex = r.routines.single().exercises
        assertEquals(225 * lb, ex[0].perSet[0].weightKg!!, 1e-9)
        assertEquals(80.0, ex[1].weight!!.kg!!, 0.0)
        assertEquals(0.7, ex[2].weight!!.pct1Rm!!, 1e-9)
        assertNull(ex[3].weight)
        assertTrue(r.problems.toString(), r.problems.single().contains("couldn't read weight \"medium\""))
        // Old files: no weights, no problems.
        assertTrue(RoutineTransfer.parse("""{"name": "Old", "exercises": [{"name": "Bench Press", "sets": 3, "reps": "8-12"}]}""").problems.isEmpty())
    }

    @Test fun importPrefillAndExport() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        val repo = WorkoutRepository(db, HealthConnectManager(ctx), SettingsRepository(ctx))
        repo.importRoutines(RoutineTransfer.parse("""{"name": "Lift A", "exercises": [
            {"name": "Back Squat", "progression": "top set", "sets": [{"reps": 5, "weight": "100 kg"}, {"reps": 8, "percent": 87.5}, {"reps": "8+", "percent": 87.5}]},
            {"name": "Bench Press", "sets": 2, "reps": "6-8", "weight": 60}
        ]}""").routines)
        val routine = repo.observeRoutines().first().single()
        val w = repo.observeWorkout(repo.startWorkout(routine.id)).first()!!
        val squat = w.ordered[0]
        assertEquals(listOf(100.0, 87.5, 87.5), squat.sets.map { it.weightKg })
        assertEquals("Starting weights from the routine", squat.item.suggestion)
        assertEquals(listOf(60.0, 60.0), w.ordered[1].sets.map { it.weightKg })

        // Export (metric) keeps the weights; re-import reads them back the same.
        val json = repo.exportRoutines()
        val back = RoutineTransfer.parse(json).routines.single().exercises
        assertEquals(100.0, back[0].perSet[0].weightKg!!, 1e-9)
        assertEquals(60.0, back[1].weight!!.kg!!, 1e-9)

        // Once there's history, the progression suggestion wins over the routine's weights.
        w.ordered.flatMap { it.sets }.forEach { repo.setCompleted(it.id, System.currentTimeMillis()) }
        repo.setWeightReps(w.ordered[1].sets[0].id, 65.0, 8)
        repo.setWeightReps(w.ordered[1].sets[1].id, 65.0, 8)
        repo.finishWorkout(w.workout.id)
        val next = repo.observeWorkout(repo.startWorkout(routine.id)).first()!!
        assertEquals(listOf(65.0, 65.0), next.ordered[1].sets.map { it.weightKg })
        db.close()
    }
}
