package dev.gritmark.workout.data

import kotlin.math.max

/** Pure math for strength stats. All weights in kg. */
object StrengthMath {
    /** Epley estimated one-rep max. 1 rep → the weight itself; 0 reps → 0. */
    fun epley1Rm(weightKg: Double, reps: Int): Double = when {
        reps <= 0 || weightKg <= 0 -> 0.0
        reps == 1 -> weightKg
        else -> weightKg * (1 + reps / 30.0)
    }

    fun volume(sets: List<ExerciseSetRow>): Double =
        sets.filter { !it.isWarmup }.sumOf { it.weightKg * it.reps }
}

data class PrSet(val weightKg: Double, val reps: Int, val atMillis: Long, val workoutId: Long)

data class PersonalRecords(
    val heaviest: PrSet?,
    val best1Rm: Pair<Double, PrSet>?,
    val bestSetVolume: PrSet?,
    val bestWorkoutVolume: Pair<Double, Long>?, // kg, startedAt
    /** Most reps achieved at each weight (rounded to 0.01 kg), heaviest first. */
    val mostRepsByWeight: List<PrSet>,
)

/** One point per workout for charts. */
data class ExerciseSessionPoint(val atMillis: Long, val best1RmKg: Double, val volumeKg: Double, val topWeightKg: Double)

object PersonalRecordCalculator {
    fun compute(rows: List<ExerciseSetRow>): PersonalRecords {
        val work = rows.filter { !it.isWarmup && it.reps > 0 }
        fun PrSetOf(r: ExerciseSetRow) = PrSet(r.weightKg, r.reps, r.workoutStartedAt, r.workoutId)

        // Ties go to the earliest set: that's when the record was set.
        val heaviest = work.filter { it.weightKg > 0 }
            .maxWithOrNull(compareBy<ExerciseSetRow> { it.weightKg }.thenBy { it.reps }.thenByDescending { it.workoutStartedAt })
        val best1Rm = work.maxWithOrNull(
            compareBy<ExerciseSetRow> { StrengthMath.epley1Rm(it.weightKg, it.reps) }.thenByDescending { it.workoutStartedAt }
        )?.takeIf { StrengthMath.epley1Rm(it.weightKg, it.reps) > 0 }
        val bestSetVol = work.maxWithOrNull(
            compareBy<ExerciseSetRow> { it.weightKg * it.reps }.thenByDescending { it.workoutStartedAt }
        )?.takeIf { it.weightKg * it.reps > 0 }
        val bestWorkout = sessions(rows).maxByOrNull { it.volumeKg }?.takeIf { it.volumeKg > 0 }

        val byWeight = work.groupBy { Math.round(it.weightKg * 100) }
            .map { (_, sets) -> sets.maxWith(compareBy<ExerciseSetRow> { it.reps }.thenByDescending { it.workoutStartedAt }) }
            .sortedByDescending { it.weightKg }

        return PersonalRecords(
            heaviest = heaviest?.let(::PrSetOf),
            best1Rm = best1Rm?.let { StrengthMath.epley1Rm(it.weightKg, it.reps) to PrSetOf(it) },
            bestSetVolume = bestSetVol?.let(::PrSetOf),
            bestWorkoutVolume = bestWorkout?.let { it.volumeKg to it.atMillis },
            mostRepsByWeight = byWeight.map(::PrSetOf),
        )
    }

    fun sessions(rows: List<ExerciseSetRow>): List<ExerciseSessionPoint> =
        rows.groupBy { it.workoutId }.values.map { sets ->
            val work = sets.filter { !it.isWarmup }
            ExerciseSessionPoint(
                atMillis = sets.first().workoutStartedAt,
                best1RmKg = work.maxOfOrNull { StrengthMath.epley1Rm(it.weightKg, it.reps) } ?: 0.0,
                volumeKg = StrengthMath.volume(sets),
                topWeightKg = work.maxOfOrNull { it.weightKg } ?: 0.0,
            )
        }.sortedBy { it.atMillis }

    /** Labels for PRs a just-finished workout set, comparing against all earlier history. */
    fun newRecords(history: List<ExerciseSetRow>, workoutId: Long): List<String> {
        val before = history.filter { it.workoutId != workoutId }
        val now = history.filter { it.workoutId == workoutId && !it.isWarmup && it.reps > 0 }
        if (now.isEmpty() || before.none { !it.isWarmup && it.reps > 0 }) return emptyList()
        val old = compute(before)
        val out = mutableListOf<String>()
        val nowMaxW = now.maxOf { it.weightKg }
        if (nowMaxW > (old.heaviest?.weightKg ?: 0.0)) out += "Heaviest weight"
        val now1Rm = now.maxOf { StrengthMath.epley1Rm(it.weightKg, it.reps) }
        if (now1Rm > (old.best1Rm?.first ?: 0.0) + 1e-9) out += "Best est. 1RM"
        val nowVol = StrengthMath.volume(now)
        if (nowVol > (old.bestWorkoutVolume?.first ?: 0.0) + 1e-9) out += "Most volume"
        return out
    }
}

/** Builds the "same as last time" sets for a new workout exercise. */
object Prefill {
    fun fromLast(last: List<WorkoutSet>, targetSets: Int?, targetReps: Int?): List<Pair<Double, Int>> {
        val work = last.filter { !it.isWarmup }
        if (work.isEmpty()) {
            return List(max(targetSets ?: 3, 1)) { 0.0 to (targetReps ?: 0) }
        }
        val n = targetSets ?: work.size
        return List(max(n, 1)) { i -> work.getOrElse(i) { work.last() }.let { it.weightKg to it.reps } }
    }
}
