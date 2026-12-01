package dev.gritmark.workout.data

import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

enum class ProgressionRule(val title: String) {
    NONE("Same as last time"),
    DOUBLE("Double progression"),
    TOP_SET("Top set + back-offs"),
}

/** What one working set should be. [percentOfFirst] e.g. 0.875 for a back-off at 87.5 % of set 1. */
data class SetTarget(
    val repsMin: Int,
    val repsMax: Int,
    val rpeMin: Double? = null,
    val rpeMax: Double? = null,
    val amrap: Boolean = false,
    val percentOfFirst: Double? = null,
    /** Starting weight when there's no history yet: kg, or a fraction of estimated 1RM. */
    val weightKg: Double? = null,
    val pct1Rm: Double? = null,
) {
    val label: String get() = buildString {
        append(if (repsMin == repsMax) "$repsMin" else "$repsMin–$repsMax")
        if (amrap) append("+")
        when {
            rpeMin != null && rpeMax != null && rpeMin != rpeMax -> append(" @${fmt(rpeMin)}–${fmt(rpeMax)}")
            rpeMax != null -> append(" @${fmt(rpeMax)}")
        }
        percentOfFirst?.let { append(" · ${(it * 100).roundToInt()}%") }
    }
}

/** A set from last time (working sets only, in order). */
data class DoneSet(val weightKg: Double, val reps: Int, val rpe: Double?)

data class Suggestion(
    /** Weight and reps to pre-fill for each target set. */
    val sets: List<Pair<Double, Int>>,
    /** Why ("+2.5 kg: you hit 12, 12, 12 last time"), or null when there's nothing to say. */
    val reason: String?,
    val increased: Boolean,
)

/**
 * Pure progression rules. Weights in kg. Increments are added exactly; [unitStepKg] (2.5 kg, or
 * 5 lb = 2.268 kg) rounds only percentage-based back-offs. [show] formats a weight for the reason.
 */
object Progression {
    private val lowerBodyMuscles = setOf("Quads", "Hamstrings", "Glutes", "Calves")
    private val lowerBodyWords = listOf("squat", "deadlift", "leg press", "hip thrust", "lunge")

    fun isLowerBody(e: Exercise) =
        e.primaryMuscle in lowerBodyMuscles || lowerBodyWords.any { e.name.contains(it, ignoreCase = true) }

    /** Default jump: +5 kg / 10 lb lower body, +2.5 kg / 5 lb upper body. */
    fun defaultIncrementKg(e: Exercise, imperial: Boolean): Double = when {
        imperial && isLowerBody(e) -> 10 * LB
        imperial -> 5 * LB
        isLowerBody(e) -> 5.0
        else -> 2.5
    }

    fun roundTo(kg: Double, stepKg: Double): Double = if (stepKg <= 0) kg else (kg / stepKg).roundToInt() * stepKg

    /** Expands the simple "N × min–max" form when no per-set targets are stored. */
    fun targets(sets: Int, repsMin: Int, repsMax: Int, perSet: List<SetTarget>): List<SetTarget> =
        perSet.ifEmpty { List(max(sets, 1)) { SetTarget(repsMin, repsMax) } }

    fun suggest(
        rule: ProgressionRule,
        targets: List<SetTarget>,
        last: List<DoneSet>,
        incrementKg: Double,
        unitStepKg: Double,
        show: (Double) -> String,
    ): Suggestion {
        if (last.isEmpty()) return Suggestion(targets.map { 0.0 to it.repsMin }, null, false)
        fun lastAt(i: Int) = last.getOrElse(i) { last.last() }
        return when (rule) {
            ProgressionRule.NONE -> Suggestion(targets.indices.map { i -> lastAt(i).let { it.weightKg to it.reps } }, null, false)

            ProgressionRule.DOUBLE -> {
                val compared = targets.indices.map { i -> lastAt(i) to targets[i] }
                val allTop = last.size >= targets.size && compared.all { (d, t) -> d.reps >= t.repsMax }
                val reps = last.take(targets.size).joinToString(", ") { it.reps.toString() }
                if (allTop) Suggestion(
                    // The jump is added exactly (your weights may not sit on a 2.5 kg grid, e.g. 12 kg dumbbells).
                    targets.indices.map { i -> lastAt(i).weightKg + incrementKg to targets[i].repsMin },
                    "+${show(incrementKg)}: you hit $reps last time", true,
                ) else Suggestion(
                    targets.indices.map { i -> lastAt(i).weightKg to lastAt(i).reps },
                    "Stay at ${show(last.first().weightKg)} until every set reaches ${targets.first().repsMax} (last: $reps)", false,
                )
            }

            ProgressionRule.TOP_SET -> {
                val top = targets.first()
                val lastTop = last.first()
                val hitReps = lastTop.reps >= top.repsMin
                val easyEnough = top.rpeMax == null || lastTop.rpe == null || lastTop.rpe <= top.rpeMax
                // An AMRAP back-off that beat its target by 3+ reps also earns the jump.
                val amrapBeat = targets.indices.drop(1).firstOrNull { i -> targets[i].amrap && i < last.size && last[i].reps >= targets[i].repsMax + 3 }
                val up = (hitReps && easyEnough) || amrapBeat != null
                val topKg = if (up) lastTop.weightKg + incrementKg else lastTop.weightKg
                val sets = targets.mapIndexed { i, t ->
                    val kg = when {
                        i == 0 -> topKg
                        // Only computed percentages are rounded to loadable plates.
                        t.percentOfFirst != null -> roundTo(topKg * t.percentOfFirst, unitStepKg)
                        else -> if (up) lastAt(i).weightKg + incrementKg else lastAt(i).weightKg
                    }
                    kg to t.repsMin
                }
                val why = when {
                    up && amrapBeat != null && !(hitReps && easyEnough) -> "+${show(incrementKg)}: AMRAP set hit ${last[amrapBeat].reps} (target ${targets[amrapBeat].repsMax})"
                    up -> "+${show(incrementKg)}: top set ${lastTop.reps} reps" + (lastTop.rpe?.let { " @ RPE ${fmt(it)}" } ?: "") + " last time"
                    !hitReps -> "Repeat ${show(lastTop.weightKg)}: top set got ${lastTop.reps} of ${top.repsMin}"
                    else -> "Repeat ${show(lastTop.weightKg)}: top set was RPE ${fmt(lastTop.rpe ?: 0.0)} (target ≤ ${fmt(top.rpeMax ?: 10.0)})"
                }
                Suggestion(sets, why, up)
            }
        }
    }

    /**
     * Weights for the first time a routine exercise is done (no history to progress from).
     * Per set: its own weight, else its % of 1RM, else its % of set 1 (rounded to [unitStepKg]),
     * else the exercise's weight or % of 1RM, else 0. % of 1RM needs [e1RmKg] and is rounded.
     */
    fun firstSession(targets: List<SetTarget>, exerciseKg: Double?, exercisePct1Rm: Double?, e1RmKg: Double?, unitStepKg: Double): List<Pair<Double, Int>> {
        fun ofMax(p: Double?) = if (p != null && e1RmKg != null && e1RmKg > 0) roundTo(e1RmKg * p, unitStepKg) else null
        val exercise = exerciseKg ?: ofMax(exercisePct1Rm)
        val out = mutableListOf<Pair<Double, Int>>()
        targets.forEachIndexed { i, t ->
            val first = out.firstOrNull()?.first
            val kg = t.weightKg ?: ofMax(t.pct1Rm)
                ?: (if (i > 0 && t.percentOfFirst != null && first != null && first > 0) roundTo(first * t.percentOfFirst, unitStepKg) else null)
                ?: exercise ?: 0.0
            out += kg to t.repsMin
        }
        return out
    }

    /** True when the routine gives any starting weight. */
    fun hasStartWeights(targets: List<SetTarget>, exerciseKg: Double?, exercisePct1Rm: Double?) =
        exerciseKg != null || exercisePct1Rm != null || targets.any { it.weightKg != null || it.pct1Rm != null }

    /**
     * Deload when the last two sessions didn't beat the best estimated 1RM from before them
     * (needs at least three sessions). [best1Rm] is per session, oldest first.
     */
    fun shouldDeload(best1Rm: List<Double>): Boolean {
        if (best1Rm.size < 3) return false
        val before = best1Rm.dropLast(2).max()
        return best1Rm.takeLast(2).all { it <= before + 1e-9 }
    }

    /** Deload: same weights, half the working sets (rounded down, at least one). */
    fun deloadSetCount(sets: Int) = max(1, floor(sets / 2.0).toInt())

    /** "1-2" RIR → RPE 8–9. */
    fun rirToRpe(rirMin: Double, rirMax: Double) = (10 - rirMax) to (10 - rirMin)

    const val LB = 0.45359237
}

private fun fmt(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.US, "%.1f", v)
