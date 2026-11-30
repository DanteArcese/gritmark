package dev.gritmark.progress

import dev.gritmark.activity.track.ActivityType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Rough energy estimates. Labelled "estimated" in the UI; good for trends, not precision. */
object EnergyMath {
    /** Resting burn without height/age/sex: ~24 kcal per kg per day. */
    fun restingPerDay(weightKg: Double) = 24.0 * weightKg

    /**
     * Activity burn. Foot sports use a per-kg-per-km cost (running ≈ 1.0, walking ≈ 0.5,
     * hiking ≈ 0.6 plus climbing); rides use METs by average speed.
     */
    fun activity(type: ActivityType, weightKg: Double, meters: Double, movingSeconds: Long, climbM: Double): Double {
        val km = meters / 1000
        return when (type) {
            ActivityType.RUN -> 1.0 * weightKg * km
            ActivityType.WALK -> 0.5 * weightKg * km
            ActivityType.HIKE -> 0.6 * weightKg * km + weightKg * climbM * 9.81 / 4184 / 0.2 // 20% efficient climbing
            ActivityType.RIDE -> {
                val hours = movingSeconds / 3600.0
                val kmh = if (hours > 0) km / hours else 0.0
                val met = when { kmh < 16 -> 4.0; kmh < 19 -> 6.0; kmh < 22 -> 8.0; kmh < 25 -> 10.0; else -> 12.0 }
                met * weightKg * hours
            }
        }
    }

    /** Strength training ≈ 5 METs for the workout's duration. */
    fun strength(weightKg: Double, seconds: Long) = 5.0 * weightKg * seconds / 3600.0
}

object Trends {
    /** Exponentially smoothed trend (α = 0.1 per day, adjusted for gaps), one value per input. */
    fun weightTrend(points: List<Pair<LocalDate, Double>>, alphaPerDay: Double = 0.1): List<Pair<LocalDate, Double>> {
        val sorted = points.sortedBy { it.first }
        var trend: Double? = null
        var lastDay: LocalDate? = null
        return sorted.map { (d, w) ->
            val t = trend
            trend = if (t == null) w else {
                val days = java.time.temporal.ChronoUnit.DAYS.between(lastDay, d).coerceAtLeast(1)
                val a = 1 - Math.pow(1 - alphaPerDay, days.toDouble())
                t + a * (w - t)
            }
            lastDay = d
            d to trend!!
        }
    }

    /** Consecutive days (ending today, or yesterday if today isn't logged yet) present in [days]. */
    fun streak(days: Set<LocalDate>, today: LocalDate): Int {
        var d = if (today in days) today else today.minusDays(1)
        var n = 0
        while (d in days) { n++; d = d.minusDays(1) }
        return n
    }

    fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Sums [value] into the last [weeks] Monday-based weeks, oldest first (empty weeks = 0). */
    fun <T> weekly(items: List<T>, date: (T) -> LocalDate, value: (T) -> Double, weeks: Int, today: LocalDate): List<Pair<LocalDate, Double>> {
        val start = weekStart(today).minusWeeks(weeks - 1L)
        val sums = items.filter { !date(it).isBefore(start) && !date(it).isAfter(today) }
            .groupBy { weekStart(date(it)) }.mapValues { (_, v) -> v.sumOf(value) }
        return (0 until weeks).map { i -> start.plusWeeks(i.toLong()).let { it to (sums[it] ?: 0.0) } }
    }
}
