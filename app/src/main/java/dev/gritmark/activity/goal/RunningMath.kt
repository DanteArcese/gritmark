package dev.gritmark.activity.goal

import dev.gritmark.activity.track.BestEffortDistance
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.pow
import kotlin.math.roundToLong

/** A target race: distance, time and optional date. */
data class RunningGoal(val distance: BestEffortDistance, val targetSeconds: Long, val raceDate: LocalDate?)

data class PaceRange(val name: String, val fastSecPerKm: Double, val slowSecPerKm: Double, val purpose: String)

/** Pure running maths: paces, predictions, training zones. Distances in meters, times in seconds. */
object RunningMath {
    /** Distances a running goal can use (those Gritmark records best efforts for). */
    val goalDistances = listOf(BestEffortDistance.K1, BestEffortDistance.MILE, BestEffortDistance.K5, BestEffortDistance.K10, BestEffortDistance.HALF)

    fun secPerKm(seconds: Double, meters: Double) = seconds / (meters / 1000.0)

    /** Riegel: time for [toMeters] predicted from a time over [fromMeters]. */
    fun riegel(seconds: Double, fromMeters: Double, toMeters: Double, exponent: Double = 1.06) =
        seconds * (toMeters / fromMeters).pow(exponent)

    /**
     * Best current estimate for [target]: the real best effort at that distance if there is one,
     * otherwise the fastest Riegel prediction from the other distances you've run.
     */
    fun estimate(target: BestEffortDistance, bests: Map<BestEffortDistance, Double>): Pair<Double, Boolean>? {
        bests[target]?.let { return it to false }
        return bests.filterKeys { it in goalDistances }.minOfOrNull { (d, s) -> riegel(s, d.meters, target.meters) }?.let { it to true }
    }

    /**
     * Training paces as multiples of current 5K race pace (Daniels-style rules of thumb):
     * easy 1.25–1.40×, tempo 1.08–1.12×, interval 0.97–1.00×, repetition 0.92–0.95×.
     */
    fun zones(fiveKSeconds: Double): List<PaceRange> {
        val p = secPerKm(fiveKSeconds, 5000.0)
        return listOf(
            PaceRange("Easy", p * 1.25, p * 1.40, "Easy and long runs; you can talk"),
            PaceRange("Tempo", p * 1.08, p * 1.12, "Comfortably hard, 15–30 min"),
            PaceRange("Interval", p * 0.97, p * 1.00, "400 m–1 km reps at 5K effort"),
            PaceRange("Repetition", p * 0.92, p * 0.95, "Short fast reps, full recovery"),
        )
    }

    fun daysUntil(date: LocalDate, today: LocalDate = LocalDate.now()) = ChronoUnit.DAYS.between(today, date)

    /** "25:00", "1:52:30", "25" (minutes), "24m30s" → seconds; null if unreadable. */
    fun parseTime(s: String): Long? {
        val t = s.trim().lowercase()
        if (t.isEmpty()) return null
        Regex("^(\\d+)m(?:in)?\\s*(\\d+)?s?$").matchEntire(t)?.let { m -> return m.groupValues[1].toLong() * 60 + (m.groupValues[2].toLongOrNull() ?: 0) }
        val parts = t.split(":")
        if (parts.any { it.toDoubleOrNull() == null }) return null
        val n = parts.map { it.toDouble() }
        return when (n.size) {
            1 -> (n[0] * 60).roundToLong()
            2 -> (n[0] * 60 + n[1]).roundToLong()
            3 -> (n[0] * 3600 + n[1] * 60 + n[2]).roundToLong()
            else -> null
        }?.takeIf { it > 0 }
    }
}
