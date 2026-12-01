package dev.gritmark.progress

import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.core.body.BodyRepository
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.time.Dates
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import dev.gritmark.nutrition.ui.nutrients
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** The weekly check-in (#14): what you ate, what the scale did, and what to aim for. */
data class CheckIn(
    val estimate: MaintenanceEstimate,
    val goal: BodyGoal,
    val suggestion: TargetSuggestion,
    val currentKcal: Double?,
    val currentProteinG: Double?,
    val tooFast: Boolean,
    /** Show the suggestion prominently (new week or clearly different from the target). */
    val resuggest: Boolean,
    val weightKg: Double,
)

@Singleton
class EnergyCheckIn @Inject constructor(
    private val settings: SettingsRepository,
    private val nutrition: NutritionRepository,
    private val body: BodyRepository,
    private val activities: ActivityRepository,
    private val workouts: WorkoutRepository,
) {
    fun observe(today: LocalDate = LocalDate.now()): Flow<CheckIn> {
        val from = today.minusDays(Maintenance.MAX_DAYS.toLong())
        val start = Dates.startOfDay(from); val end = Dates.startOfDay(today) - 1
        return combine(
            settings.settings,
            nutrition.observeRange(from, today),
            body.observe(),
            nutrition.observeTargets(),
            combine(activities.observeBetween(start, end), workouts.observeHistory(start, end)) { a, w -> a to w },
        ) { s, entries, weights, targets, (acts, ws) ->
            val intake = entries.groupBy { it.entry.date }.mapValues { (_, day) -> day.sumOf { it.nutrients()[Nutrients.ENERGY] ?: 0.0 } }
            val weighIns = weights.map { Dates.toDate(it.timestamp) to it.weightKg }
            val weight = Trends.weightTrend(weighIns).lastOrNull()?.second ?: s.bodyWeightKg
            // Formula fallback: resting burn + your average logged exercise per day.
            val exercise = acts.sumOf { EnergyMath.activity(it.type, weight, it.distanceMeters, it.movingSeconds, it.elevationGainMeters) } +
                ws.sumOf { EnergyMath.strength(weight, ((it.endedAt ?: it.startedAt) - it.startedAt) / 1000) }
            val formula = EnergyMath.restingPerDay(weight) + exercise / Maintenance.MAX_DAYS
            val est = Maintenance.estimate(intake, weighIns, today, formula)
            val suggestion = Maintenance.suggest(est.kcal, s.bodyGoal, weight)
            val applied = s.targetsAppliedOn.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            CheckIn(
                est, s.bodyGoal, suggestion, targets[Nutrients.ENERGY], targets[Nutrients.PROTEIN],
                est.trendReliable && Maintenance.tooFast(est.trendKgPerWeek, s.bodyGoal),
                est.fromData && Maintenance.shouldResuggest(applied, today, targets[Nutrients.ENERGY], suggestion.kcal),
                weight,
            )
        }
    }

    /** Applies the suggestion to the calorie and protein targets (only when the user taps Apply). */
    suspend fun apply(today: LocalDate = LocalDate.now()) {
        val c = observe(today).first()
        nutrition.setTarget(Nutrients.ENERGY, c.suggestion.kcal.toDouble())
        nutrition.setTarget(Nutrients.PROTEIN, c.suggestion.proteinG.toDouble())
        settings.setTargetsAppliedOn(today.toString())
    }
}
