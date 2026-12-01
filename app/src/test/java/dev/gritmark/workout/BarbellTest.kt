package dev.gritmark.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.workout.data.BarbellMath
import dev.gritmark.workout.data.BarbellSetup
import dev.gritmark.workout.data.PersonalRecordCalculator
import dev.gritmark.workout.data.Progression
import dev.gritmark.workout.data.WarmupStep
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Issue #15: warm-up ramps and plate maths. */
@RunWith(RobolectricTestRunner::class)
class BarbellTest {
    private val lb = Progression.LB
    private val kgPlates = BarbellSetup.KG_PLATES
    private val lbPlates = BarbellSetup.LB_PLATES.map { it * lb }

    @Test fun plates() {
        assertEquals(listOf(25.0, 15.0, 1.25), BarbellMath.plates(102.5, 20.0, kgPlates).perSide)
        assertEquals(listOf(45.0, 45.0), BarbellMath.plates(225 * lb, 45 * lb, lbPlates).perSide.map { Math.round(it / lb).toDouble() })
        val odd = BarbellMath.plates(101.0, 20.0, kgPlates)
        assertFalse(odd.exact); assertEquals(100.0, odd.totalKg, 1e-9)
        assertTrue(BarbellMath.plates(20.0, 20.0, kgPlates).perSide.isEmpty())
        // A limited inventory: no 2.5s or 1.25s.
        assertEquals(listOf(20.0, 10.0), BarbellMath.plates(82.5, 20.0, listOf(20.0, 10.0, 5.0)).perSide.take(2))
    }

    @Test fun warmupRamp() {
        val kg = BarbellMath.warmups(100.0, BarbellSetup.DEFAULT_WARMUPS, 20.0, kgPlates, 2.5)
        assertEquals(listOf(20.0 to 10, 40.0 to 5, 60.0 to 3, 80.0 to 1), kg)
        val pounds = BarbellMath.warmups(225 * lb, BarbellSetup.DEFAULT_WARMUPS, 45 * lb, lbPlates, 5 * lb).map { Math.round(it.first / lb) to it.second }
        assertEquals(listOf(45L to 10, 90L to 5, 135L to 3, 180L to 1), pounds)
        // Light work weight: steps that land on the bar or don't climb are skipped.
        assertEquals(listOf(20.0 to 10, 25.0 to 1), BarbellMath.warmups(30.0, BarbellSetup.DEFAULT_WARMUPS, 20.0, kgPlates, 2.5))
        // Dumbbells: no bar, rounded to 2.5 kg.
        assertEquals(listOf(10.0 to 5, 15.0 to 3, 20.0 to 1), BarbellMath.warmups(25.0, BarbellSetup.DEFAULT_WARMUPS, null, kgPlates, 2.5))
        assertTrue(BarbellMath.warmups(0.0, BarbellSetup.DEFAULT_WARMUPS, 20.0, kgPlates, 2.5).isEmpty())
    }

    @Test fun schemeText() {
        assertEquals("bar×10, 40%×5, 60%×3, 80%×1", BarbellMath.schemeText(BarbellSetup.DEFAULT_WARMUPS))
        assertEquals(listOf(WarmupStep(0.0, 8), WarmupStep(0.5, 5), WarmupStep(0.75, 2)), BarbellMath.parseScheme("Bar x8; 50% x 5, 75%×2"))
        assertNull(BarbellMath.parseScheme("50% for 5"))
        assertNull(BarbellMath.parseScheme("120%×1"))
        assertEquals(BarbellSetup(barKg = 15.0), BarbellSetup.decode(BarbellSetup.encode(BarbellSetup(barKg = 15.0))))
        assertEquals(20.0, BarbellSetup().bar(imperial = false), 0.0)
        assertEquals(45 * lb, BarbellSetup().bar(imperial = true), 1e-9)
    }

    @Test fun addWarmupsToAWorkout() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        val settings = SettingsRepository(ctx)
        settings.setUnitSystem(UnitSystem.METRIC); settings.setBarbell(BarbellSetup())
        val repo = WorkoutRepository(db, HealthConnectManager(ctx), settings)
        repo.ensureSeeded()
        val bench = repo.observeExercises().first().first { it.name == "Bench Press" }
        val wid = repo.startWorkout(null)
        repo.addExercise(wid, bench.id)
        val we = repo.observeWorkout(wid).first()!!.exercises.single()
        we.sets.forEach { repo.setWeightReps(it.id, 100.0, 5) }
        assertEquals(4, repo.addWarmups(we.item.id))
        assertEquals(4, repo.addWarmups(we.item.id)) // again: replaces, doesn't stack
        val sets = repo.observeWorkout(wid).first()!!.ordered.single().sets
        assertEquals(listOf(20.0, 40.0, 60.0, 80.0) + List(we.sets.size) { 100.0 }, sets.map { it.weightKg })
        assertEquals(List(4) { true } + List(we.sets.size) { false }, sets.map { it.isWarmup })
        // Warm-ups never count for records.
        sets.forEach { repo.setCompleted(it.id, 1) }
        repo.finishWorkout(wid)
        val prs = PersonalRecordCalculator.compute(repo.observeExerciseHistory(bench.id).first().filter { !it.isWarmup })
        assertEquals(100.0, prs.heaviest!!.weightKg, 0.0)
        db.close()
    }
}
