package dev.gritmark.progress

import dev.gritmark.activity.track.ActivityType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ProgressMathTest {
    private val today = LocalDate.of(2026, 11, 30) // a Monday

    @Test fun energy() {
        assertEquals(1800.0, EnergyMath.restingPerDay(75.0), 1e-9)
        assertEquals(750.0, EnergyMath.activity(ActivityType.RUN, 75.0, 10_000.0, 3000, 0.0), 1e-9)
        assertEquals(375.0, EnergyMath.activity(ActivityType.WALK, 75.0, 10_000.0, 7200, 0.0), 1e-9)
        // 20 km in 1 h = 20 km/h → 8 METs
        assertEquals(600.0, EnergyMath.activity(ActivityType.RIDE, 75.0, 20_000.0, 3600, 0.0), 1e-9)
        val hikeFlat = EnergyMath.activity(ActivityType.HIKE, 75.0, 10_000.0, 10_000, 0.0)
        val hikeClimb = EnergyMath.activity(ActivityType.HIKE, 75.0, 10_000.0, 10_000, 500.0)
        assertEquals(450.0, hikeFlat, 1e-9)
        assertEquals(439.6, hikeClimb - hikeFlat, 0.5) // 75 kg × 500 m at 20 % efficiency
        assertEquals(375.0, EnergyMath.strength(75.0, 3600), 1e-9)
    }

    @Test fun trend() {
        val t = Trends.weightTrend(listOf(today to 80.0, today.plusDays(1) to 90.0, today.plusDays(11) to 90.0))
        assertEquals(80.0, t[0].second, 1e-9)
        assertEquals(81.0, t[1].second, 1e-9)                  // 10 % of the way
        assertEquals(90 - 9 * Math.pow(0.9, 10.0), t[2].second, 1e-9) // 10-day gap counts as 10 steps
    }

    @Test fun streak() {
        val days = setOf(today, today.minusDays(1), today.minusDays(2), today.minusDays(4))
        assertEquals(3, Trends.streak(days, today))
        assertEquals(4, Trends.streak(days - today + today.minusDays(3), today)) // today not logged yet: -1..-4 counts
        assertEquals(0, Trends.streak(emptySet(), today))
    }

    @Test fun weekly() {
        val items = listOf(today to 5.0, today.minusDays(1) to 2.0, today.minusDays(7) to 3.0, today.minusWeeks(10) to 99.0)
        val w = Trends.weekly(items, { it.first }, { it.second }, 3, today.plusDays(2))
        assertEquals(listOf(today.minusWeeks(2), today.minusWeeks(1), today), w.map { it.first })
        assertEquals(listOf(0.0, 5.0, 5.0), w.map { it.second }) // Sun 29th & Mon 23rd in last week
    }
}
