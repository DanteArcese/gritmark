package dev.gritmark.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Issue #14: maintenance from intake + weight trend, and the suggestions built on it. */
class MaintenanceTest {
    private val today = LocalDate.of(2026, 12, 1)
    private fun days(n: Int, kcal: Double) = (1..n).associate { today.minusDays(it.toLong()) to kcal }
    private fun weighIns(n: Int, start: Double, perDay: Double) = (0 until n).map { i -> today.minusDays((n - 1 - i).toLong() * 2) to start + perDay * (n - 1 - i) * -2 }

    @Test fun stableWeightMeansIntakeIsMaintenance() {
        val e = Maintenance.estimate(days(21, 2300.0), weighIns(11, 80.0, 0.0), today, formulaKcal = 2000.0)
        assertTrue(e.fromData)
        assertEquals(2300.0, e.kcal, 1e-6)
        assertEquals(21, e.loggedDays)
        assertEquals(0.0, e.trendKgPerWeek!!, 1e-9)
    }

    @Test fun losingWeightMeansMaintenanceIsAboveIntake() {
        // Losing ~0.5 kg/week on 2000 kcal → maintenance ≈ 2000 + 0.5 × 7700 / 7 ≈ 2550 (trend smoothing lags a little).
        val e = Maintenance.estimate(days(28, 2000.0), weighIns(14, 80.0, -0.5 / 7), today, 1800.0)
        assertTrue(e.fromData)
        assertTrue("${e.kcal}", e.kcal in 2300.0..2600.0)
        assertTrue(e.trendKgPerWeek!! < 0)
    }

    @Test fun fallsBackWithoutEnoughData() {
        val e = Maintenance.estimate(days(6, 2300.0), weighIns(11, 80.0, 0.0), today, formulaKcal = 2100.0)
        assertFalse(e.fromData); assertEquals(2100.0, e.kcal, 0.0)
        // Partial days (under 800 kcal) don't count as logged.
        val partial = days(21, 2300.0) + (1..21).associate { today.minusDays(it.toLong() + 21) to 500.0 }
        assertEquals(21, Maintenance.estimate(partial, weighIns(11, 80.0, 0.0), today, 0.0).loggedDays)
        // Too few weigh-ins.
        val few = Maintenance.estimate(days(21, 2300.0), weighIns(3, 80.0, 0.0), today, 2100.0)
        assertFalse(few.fromData); assertFalse(few.trendReliable) // no "losing too fast" warning from 3 weigh-ins
    }

    @Test fun suggestionsAndWarnings() {
        assertEquals(TargetSuggestion(2230, 145), Maintenance.suggest(2500.0, BodyGoal(GoalDirection.LOSE, 0.25, 1.8), 80.0)) // 2225 rounds up
        assertEquals(TargetSuggestion(2500, 160), Maintenance.suggest(2500.0, BodyGoal(GoalDirection.MAINTAIN, 0.25, 2.0), 80.0))
        assertEquals(TargetSuggestion(2780, 145), Maintenance.suggest(2500.0, BodyGoal(GoalDirection.GAIN, 0.25, 1.8), 80.0))
        assertTrue(Maintenance.tooFast(-0.6, BodyGoal(GoalDirection.MAINTAIN)))
        assertFalse(Maintenance.tooFast(-0.3, BodyGoal(GoalDirection.MAINTAIN)))
        assertTrue(Maintenance.tooFast(-0.6, BodyGoal(GoalDirection.LOSE, 0.25)))
        assertFalse(Maintenance.tooFast(-0.9, BodyGoal(GoalDirection.LOSE, 0.9))) // an aggressive cut on purpose
        assertFalse(Maintenance.tooFast(0.2, BodyGoal(GoalDirection.LOSE, 0.25)))
        assertTrue(Maintenance.shouldResuggest(null, today, 2000.0, 2010))
        assertFalse(Maintenance.shouldResuggest(today.minusDays(3), today, 2000.0, 2050))
        assertTrue(Maintenance.shouldResuggest(today.minusDays(3), today, 2000.0, 2200))
        assertTrue(Maintenance.shouldResuggest(today.minusDays(7), today, 2000.0, 2000))
    }
}
