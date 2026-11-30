package dev.gritmark.progress

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.body.BodyMeasurement
import dev.gritmark.core.body.Measure
import dev.gritmark.core.body.MeasurementRepository
import dev.gritmark.core.body.NavyBodyFat
import dev.gritmark.core.body.Recomp
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.core.units.Units
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class MeasurementsTest {
    @Test fun navyFormula() {
        assertEquals(16.436, NavyBodyFat.estimate("M", 1.78, 0.85, 0.38, null)!!, 0.001)
        assertEquals(27.426, NavyBodyFat.estimate("F", 1.65, 0.72, 0.32, 0.98)!!, 0.001)
        assertNull(NavyBodyFat.estimate("F", 1.65, 0.72, 0.32, null)) // women need hips
        assertNull(NavyBodyFat.estimate("", 1.78, 0.85, 0.38, null))   // sex not set
        assertNull(NavyBodyFat.estimate("M", null, 0.85, 0.38, null))  // height not set
        assertNull(NavyBodyFat.estimate("M", 1.78, 0.38, 0.40, null))  // nonsense input
    }

    @Test fun unitsAndFields() {
        assertEquals(34.0, Units.bodyLengthFromMeters(Units.bodyLengthToMeters(34.0, UnitSystem.IMPERIAL), UnitSystem.IMPERIAL), 1e-9)
        assertEquals(0.8636, Units.bodyLengthToMeters(34.0, UnitSystem.IMPERIAL), 1e-9)
        assertEquals(85.0, Units.bodyLengthFromMeters(0.85, UnitSystem.METRIC), 1e-9)
        val m = Measure.HIPS.set(BodyMeasurement(timestamp = 0), 0.98)
        assertEquals(0.98, Measure.HIPS.get(m)!!, 0.0)
    }

    @Test fun recompVerdict() {
        val today = LocalDate.of(2026, 11, 30)
        fun d(n: Long) = today.minusDays(n)
        val weight = listOf(d(27) to 80.0, d(14) to 80.1, d(0) to 80.2)
        val waist = listOf(d(26) to 0.90, d(12) to 0.89, d(1) to 0.88)
        val c = Recomp.change(weight, waist, today)
        assertEquals(0.2, c.weightKg!!, 1e-9); assertEquals(-0.02, c.waistM!!, 1e-9)
        assertEquals("Waist down while weight holds: recomposition on track", c.verdict())
        assertEquals("Losing weight and waist", Recomp.change(listOf(d(20) to 82.0, d(0) to 80.0), waist, today).verdict())
        // One waist measurement in the window isn't a trend.
        assertNull(Recomp.change(weight, listOf(d(40) to 0.9, d(3) to 0.88), today).waistM)
    }

    @Test fun saveEditDelete() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        val repo = MeasurementRepository(db.bodyMeasurementDao(), HealthConnectManager(ctx))
        val id = repo.save(BodyMeasurement(timestamp = 1000, waistM = 0.9, bodyFatPct = 20.0))
        repo.save(repo.get(id)!!.copy(waistM = 0.89))
        assertEquals(listOf(0.89), repo.observe().first().map { it.waistM })
        repo.delete(repo.get(id)!!)
        assertEquals(0, repo.observe().first().size)
        db.close()
    }
}
