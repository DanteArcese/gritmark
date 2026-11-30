package dev.gritmark.core.units

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnitsTest {
    @Test fun kgLbRoundTrip() {
        assertEquals(220.462, Units.kgToLb(100.0), 0.001)
        assertEquals(100.0, Units.lbToKg(Units.kgToLb(100.0)), 1e-9)
        assertEquals(45.359, Units.weightToKg(100.0, UnitSystem.IMPERIAL), 0.001)
    }

    @Test fun distance() {
        assertEquals(1.0, Units.distanceFromMeters(1609.344, UnitSystem.IMPERIAL), 1e-9)
        assertEquals(5.0, Units.distanceFromMeters(5000.0, UnitSystem.METRIC), 1e-9)
        assertEquals(3.2808, Units.elevationFromMeters(1.0, UnitSystem.IMPERIAL), 1e-4)
    }

    @Test fun speedAndPace() {
        // 3.333 m/s = 12 km/h = 5:00 /km
        assertEquals(12.0, Units.speedFromMps(10.0 / 3.0, UnitSystem.METRIC), 1e-9)
        assertEquals(300.0, Units.paceSecondsPerUnit(10.0 / 3.0, UnitSystem.METRIC)!!, 1e-9)
        assertEquals("5:00 /km", Format.pace(10.0 / 3.0, UnitSystem.METRIC))
        assertEquals("8:03 /mi", Format.pace(10.0 / 3.0, UnitSystem.IMPERIAL))
        assertNull(Units.paceSecondsPerUnit(0.0, UnitSystem.METRIC))
    }

    @Test fun formatting() {
        assertEquals("1:15", Format.clock(75))
        assertEquals("1:02:05", Format.clock(3725))
        assertEquals("100", Format.number(100.0))
        assertEquals("102.5", Format.number(102.5))
        assertEquals("100 kg", Format.weight(100.0, UnitSystem.METRIC))
    }
}
