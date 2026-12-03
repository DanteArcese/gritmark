package dev.gritmark.activity.workout

import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.roundToLong

/**
 * A pace plan (#26): a distance, a goal time and the target time for each split (km or mile; the
 * last one may be partial). Stored on [RunWorkoutDef.plan]; its steps are one distance step per
 * split, so step tracking, indoor conversion and per-step results all work as for any workout.
 */
@Serializable
data class PacePlan(
    val distanceM: Double,
    val goalSeconds: Double,
    /** Split length: 1000 m or 1609.344 m. */
    val splitM: Double,
    /** Target seconds for each split, in order; the last covers what's left of [distanceM]. */
    val splitSeconds: List<Double>,
    val strategy: String = PacePlans.EVEN,
) {
    /** Length of split [i] (the last one can be shorter). */
    fun lengthOf(i: Int) = if (i < splitSeconds.lastIndex) splitM else distanceM - splitM * splitSeconds.lastIndex
    val plannedSeconds get() = splitSeconds.sum()
}

/** Live position against a plan. [aheadSeconds] > 0 means ahead of plan. */
data class PlanStatus(val split: Int, val targetSplitSeconds: Double, val aheadSeconds: Double, val aheadMeters: Double, val projectedSeconds: Double)

object PacePlans {
    const val EVEN = "even"
    const val NEGATIVE = "negative"
    const val CUSTOM = "custom"

    fun splitCount(distanceM: Double, splitM: Double) = ceil(distanceM / splitM - 1e-6).toInt().coerceAtLeast(1)

    /**
     * Target splits for [distanceM] in [goalSeconds]. Even: one pace throughout. Negative: each
     * full split [stepSeconds] faster than the one before, still adding up to the goal.
     */
    fun generate(distanceM: Double, goalSeconds: Double, splitM: Double, strategy: String = EVEN, stepSeconds: Double = 5.0): PacePlan {
        val n = splitCount(distanceM, splitM)
        val fractions = List(n) { i -> if (i < n - 1) 1.0 else (distanceM - splitM * (n - 1)) / splitM }
        // Per-full-split pace p_i = a − i·step, weighted by each split's fraction, must sum to the goal.
        val step = if (strategy == NEGATIVE) stepSeconds else 0.0
        val a = (goalSeconds + step * fractions.indices.sumOf { it * fractions[it] }) / fractions.sum()
        val splits = fractions.mapIndexed { i, f -> (a - i * step) * f }
        return PacePlan(distanceM, goalSeconds, splitM, splits, if (strategy == NEGATIVE) NEGATIVE else EVEN)
    }

    /** A plan from typed split times (custom); total time is their sum. */
    fun custom(splitSeconds: List<Double>, splitM: Double, distanceM: Double? = null): PacePlan {
        val d = distanceM ?: (splitM * splitSeconds.size)
        return PacePlan(d, splitSeconds.sum(), splitM, splitSeconds, CUSTOM)
    }

    /** Planned elapsed time at [meters] (linear within each split). */
    fun plannedAt(p: PacePlan, meters: Double): Double {
        var t = 0.0; var start = 0.0
        p.splitSeconds.forEachIndexed { i, s ->
            val len = p.lengthOf(i)
            if (meters <= start + len || i == p.splitSeconds.lastIndex) {
                val f = ((meters - start) / len).coerceIn(0.0, if (i == p.splitSeconds.lastIndex) Double.MAX_VALUE else 1.0)
                return t + s * f
            }
            t += s; start += len
        }
        return t
    }

    /** Finish time estimate at the end: elapsed, scaled to the plan distance if slightly off. */
    fun finishSeconds(p: PacePlan, meters: Double, elapsed: Double): Double =
        if (meters > p.distanceM * 0.97 && meters > 0) elapsed * p.distanceM / meters else elapsed

    fun status(p: PacePlan, meters: Double, elapsed: Double): PlanStatus {
        val split = (meters / p.splitM).toInt().coerceIn(0, p.splitSeconds.lastIndex)
        val ahead = plannedAt(p, meters) - elapsed
        val secPerM = p.splitSeconds[split] / p.lengthOf(split)
        // Projected finish if you run the rest of the plan as written.
        return PlanStatus(split, p.splitSeconds[split], ahead, ahead / secPerM, p.plannedSeconds - ahead)
    }

    /** One distance step per split with a narrow pace band (±3 s/km) around its target. */
    fun toDef(name: String, p: PacePlan, notes: String = ""): RunWorkoutDef = RunWorkoutDef(
        name,
        p.splitSeconds.mapIndexed { i, s ->
            val len = p.lengthOf(i)
            val secPerKm = s / (len / 1000)
            RunStep.Single(StepType.WORK, StepLength(meters = (len * 10).roundToLong() / 10.0), PaceTarget(secPerKm - 3, secPerKm + 3))
        },
        notes, p,
    )
}

/**
 * Off-pace alerts (#26): when the rolling pace stays outside a step's target range (plus a small
 * tolerance) for [holdSeconds], one "speed up" / "ease off" cue, then quiet for [cooldownSeconds].
 */
class OffPaceMonitor(private val holdSeconds: Long = 20, private val cooldownSeconds: Long = 60, private val toleranceSecPerKm: Double = 5.0) {
    private var outSince: Long? = null
    private var outSide = 0
    private var lastAlert: Long? = null

    /** Returns -1 (too fast → ease off), 1 (too slow → speed up) when an alert is due, else 0. */
    fun feed(target: PaceTarget?, currentSecPerKm: Double?, movingSeconds: Long): Int {
        val b = target?.bounds
        if (b == null || currentSecPerKm == null) { outSince = null; return 0 }
        val (fast, slow) = b
        // One-sided targets (#35) only ever alert on their own side.
        val side = when {
            fast != null && currentSecPerKm < fast - toleranceSecPerKm -> -1
            slow != null && currentSecPerKm > slow + toleranceSecPerKm -> 1
            else -> 0
        }
        if (side == 0) { outSince = null; return 0 }
        if (side != outSide || outSince == null) { outSince = movingSeconds; outSide = side }
        val cooled = lastAlert?.let { movingSeconds - it >= cooldownSeconds } ?: true
        if (movingSeconds - outSince!! >= holdSeconds && cooled) { lastAlert = movingSeconds; outSince = movingSeconds; return side }
        return 0
    }
}
