package dev.gritmark.activity

import dev.gritmark.activity.goal.RunningMath
import dev.gritmark.activity.track.BestEffortDistance
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RunningMathTest {
    @Test fun goalPace() {
        // 25:00 5K = 5:00/km = 8:03/mi
        val secKm = RunningMath.secPerKm(1500.0, 5000.0)
        assertEquals(300.0, secKm, 1e-9)
        val mps = 5000.0 / 1500.0
        assertEquals("5:00 /km", Format.pace(mps, UnitSystem.METRIC))
        assertEquals("8:03 /mi", Format.pace(mps, UnitSystem.IMPERIAL))
    }

    @Test fun riegelAndEstimate() {
        // A 31:00 5K predicts ~64:37 for 10K (31:00 × 2^1.06)
        assertEquals(3877.0, RunningMath.riegel(1860.0, 5000.0, 10000.0), 1.0)
        val bests = mapOf(BestEffortDistance.MILE to 540.0, BestEffortDistance.K1 to 330.0)
        val (est, predicted) = RunningMath.estimate(BestEffortDistance.K5, bests)!!
        assertTrue(predicted)
        assertEquals(minOf(RunningMath.riegel(540.0, 1609.344, 5000.0), RunningMath.riegel(330.0, 1000.0, 5000.0)), est, 1e-9)
        assertEquals(1860.0 to false, RunningMath.estimate(BestEffortDistance.K5, mapOf(BestEffortDistance.K5 to 1860.0)))
        assertNull(RunningMath.estimate(BestEffortDistance.K5, emptyMap()))
    }

    @Test fun zones() {
        val z = RunningMath.zones(1500.0).associateBy { it.name } // 5:00/km 5K
        assertEquals(375.0, z.getValue("Easy").fastSecPerKm, 1e-9)       // 6:15
        assertEquals(420.0, z.getValue("Easy").slowSecPerKm, 1e-9)       // 7:00
        assertEquals(324.0, z.getValue("Tempo").fastSecPerKm, 1e-9)      // 5:24
        assertEquals(291.0, z.getValue("Interval").fastSecPerKm, 1e-9)   // 4:51
        assertTrue(z.values.all { it.fastSecPerKm < it.slowSecPerKm })
    }

    @Test fun parsing() {
        assertEquals(1500L, RunningMath.parseTime("25:00"))
        assertEquals(6750L, RunningMath.parseTime("1:52:30"))
        assertEquals(1500L, RunningMath.parseTime("25"))
        assertEquals(1470L, RunningMath.parseTime("24m30s"))
        assertNull(RunningMath.parseTime("fast"))
        assertNull(RunningMath.parseTime(""))
        assertEquals(89L, RunningMath.daysUntil(LocalDate.of(2027, 2, 27), LocalDate.of(2026, 11, 30)))
        assertFalse(RunningMath.goalDistances.contains(BestEffortDistance.K20))
    }
}
