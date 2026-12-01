package dev.gritmark.progress

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

enum class GoalDirection(val title: String) { LOSE("Lose"), MAINTAIN("Maintain"), GAIN("Gain") }

/** What the body goal is (#14): direction, weekly rate in kg and protein per kg of body weight. */
data class BodyGoal(val direction: GoalDirection = GoalDirection.MAINTAIN, val rateKgPerWeek: Double = 0.25, val proteinGPerKg: Double = 1.8)

enum class Confidence { LOW, MEDIUM, HIGH }

/**
 * Maintenance estimate. [fromData] is false when there wasn't enough logging and [kcal] is the
 * formula fallback instead.
 */
data class MaintenanceEstimate(
    val kcal: Double,
    val fromData: Boolean,
    val confidence: Confidence,
    val avgIntake: Double?,
    val loggedDays: Int,
    val windowDays: Int,
    /** Weight-trend change per week over the window (kg), when known. */
    val trendKgPerWeek: Double?,
    /** Enough weigh-ins over enough days for the trend to mean something. */
    val trendReliable: Boolean = false,
)

data class TargetSuggestion(val kcal: Int, val proteinG: Int)

/**
 * Energy balance from your own numbers:
 *   maintenance ≈ average intake − (trend change in kg × 7700 kcal/kg ÷ days)
 * over the last [MAX_DAYS] days (yesterday back; today isn't finished). Needs at least
 * [MIN_LOGGED] fully logged days (≥ [MIN_DAY_KCAL] kcal) and a weight trend spanning [MIN_SPAN]
 * days with [MIN_WEIGHINS] weigh-ins; otherwise the formula estimate is used.
 */
object Maintenance {
    const val KCAL_PER_KG = 7700.0
    const val MAX_DAYS = 28
    const val MIN_LOGGED = 10
    const val MIN_SPAN = 10
    const val MIN_WEIGHINS = 4
    const val MIN_DAY_KCAL = 800.0
    /** Faster loss than this per week during a recomp/maintain or slow cut gets a warning. */
    const val FAST_LOSS_KG = 0.4536 // 1 lb

    fun estimate(
        intakeByDay: Map<LocalDate, Double>,
        weighIns: List<Pair<LocalDate, Double>>,
        today: LocalDate,
        formulaKcal: Double,
    ): MaintenanceEstimate {
        val from = today.minusDays(MAX_DAYS.toLong())
        val to = today.minusDays(1)
        val logged = intakeByDay.filter { (d, k) -> !d.isBefore(from) && !d.isAfter(to) && k >= MIN_DAY_KCAL }
        val avg = logged.values.takeIf { it.isNotEmpty() }?.average()
        val inWindow = weighIns.filter { !it.first.isBefore(from) && !it.first.isAfter(today) }.sortedBy { it.first }
        // Smooth over all weigh-ins so the window's start isn't a single noisy reading.
        val trend = Trends.weightTrend(weighIns).filter { !it.first.isBefore(from) && !it.first.isAfter(today) }
        val span = if (trend.size >= 2) ChronoUnit.DAYS.between(trend.first().first, trend.last().first).toInt() else 0
        val perWeek = if (span >= 7) (trend.last().second - trend.first().second) / span * 7 else null
        val reliable = span >= MIN_SPAN && inWindow.size >= MIN_WEIGHINS
        val enough = avg != null && logged.size >= MIN_LOGGED && reliable
        if (!enough) return MaintenanceEstimate(formulaKcal, false, Confidence.LOW, avg, logged.size, MAX_DAYS, perWeek, reliable)
        val change = trend.last().second - trend.first().second
        val kcal = avg!! - change * KCAL_PER_KG / span
        val confidence = if (logged.size >= 0.8 * MAX_DAYS && inWindow.size >= 8 && span >= 21) Confidence.HIGH else Confidence.MEDIUM
        return MaintenanceEstimate(kcal, true, confidence, avg, logged.size, MAX_DAYS, perWeek, true)
    }

    /** Calories for the goal's weekly rate (rounded to 10) and protein from trend weight (to 5 g). */
    fun suggest(maintenanceKcal: Double, goal: BodyGoal, weightKg: Double): TargetSuggestion {
        val delta = goal.rateKgPerWeek * KCAL_PER_KG / 7
        val kcal = when (goal.direction) {
            GoalDirection.LOSE -> maintenanceKcal - delta
            GoalDirection.MAINTAIN -> maintenanceKcal
            GoalDirection.GAIN -> maintenanceKcal + delta
        }
        return TargetSuggestion((kcal / 10).roundToInt() * 10, (goal.proteinGPerKg * weightKg / 5).roundToInt() * 5)
    }

    /** "Eat more": losing faster than 1 lb a week while maintaining/recomposing or on a slow cut. */
    fun tooFast(trendKgPerWeek: Double?, goal: BodyGoal): Boolean {
        val w = trendKgPerWeek ?: return false
        if (w >= 0) return false
        return when (goal.direction) {
            GoalDirection.GAIN, GoalDirection.MAINTAIN -> -w > FAST_LOSS_KG
            GoalDirection.LOSE -> goal.rateKgPerWeek <= FAST_LOSS_KG + 1e-9 && -w > maxOf(FAST_LOSS_KG, goal.rateKgPerWeek * 1.5)
        }
    }

    /** Whether a new suggestion is worth showing again: a week since the last apply, or >100 kcal off. */
    fun shouldResuggest(lastAppliedAt: LocalDate?, today: LocalDate, current: Double?, suggested: Int): Boolean =
        current == null || abs(current - suggested) > 100 || lastAppliedAt == null || ChronoUnit.DAYS.between(lastAppliedAt, today) >= 7
}
