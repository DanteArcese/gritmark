package dev.gritmark.activity.workout

import dev.gritmark.activity.goal.PaceRange

/** Where the run is in a structured workout, derived purely from distance and moving time. */
data class StepProgress(
    val index: Int,               // == steps.size when the workout is complete
    val startMeters: Double,
    val startSeconds: Double,
    /** Seconds or meters left in the current step. */
    val remaining: Double,
    val done: Boolean,
)

data class StepResult(val step: FlatStep, val meters: Double, val seconds: Double) {
    val secPerKm: Double? get() = if (meters > 5) seconds / (meters / 1000) else null
    /** -1 faster than target, 0 within, 1 slower; null without a target. */
    val vsTarget: Int? get() = secPerKm?.let { p -> step.pace?.let { t -> compare(p, t) } }
}

/** -1 faster than the target, 1 slower, 0 within; one-sided targets only judge their side. */
fun compare(secPerKm: Double, t: PaceTarget): Int? {
    val (fast, slow) = t.bounds ?: return null
    return when { fast != null && secPerKm < fast -> -1; slow != null && secPerKm > slow -> 1; else -> 0 }
}

object StepEngine {
    fun flatten(def: RunWorkoutDef): List<FlatStep> {
        val out = mutableListOf<FlatStep>()
        def.steps.forEach { s ->
            when (s) {
                is RunStep.Single -> out += FlatStep(out.size, s.type, s.length, s.pace, s.note, null)
                is RunStep.Repeat -> repeat(s.times.coerceIn(1, 50)) { r ->
                    s.steps.forEach { inner -> out += FlatStep(out.size, inner.type, inner.length, inner.pace, inner.note, "Rep ${r + 1}/${s.times}") }
                }
            }
        }
        return out
    }

    /** Resolves zone names to pace ranges (sec/km) using [zones]; unknown zones drop the target. */
    fun resolve(p: PaceTarget?, zones: List<PaceRange>): PaceTarget? {
        val z = p?.zone ?: return p
        if (p.fast != null || p.slow != null) return p
        return zones.firstOrNull { it.name.equals(z, ignoreCase = true) }?.let { PaceTarget(it.fastSecPerKm, it.slowSecPerKm, z, p.limit) }
    }

    fun resolveDef(def: RunWorkoutDef, zones: List<PaceRange>): RunWorkoutDef = def.copy(steps = def.steps.map { s ->
        when (s) {
            is RunStep.Single -> s.copy(pace = resolve(s.pace, zones))
            is RunStep.Repeat -> s.copy(steps = s.steps.map { it.copy(pace = resolve(it.pace, zones)) })
        }
    })

    /**
     * Indoors there's no GPS distance: distance steps with a pace target become timed steps at
     * the middle of that pace (noted on the step); without a pace they stay as distance and are
     * ended with Skip. Run after [resolveDef] so zone paces are known.
     */
    fun forIndoor(def: RunWorkoutDef): RunWorkoutDef {
        fun conv(s: RunStep.Single): RunStep.Single {
            val m = s.length.meters ?: return s
            val p = s.pace ?: return s.copy(note = listOf(s.note, "Tap Skip when done").filter { it.isNotBlank() }.joinToString(". "))
            val secPerKm = p.reference ?: return s
            val label = if (m >= 1000) "${dev.gritmark.core.units.Format.number(m / 1000, 2)} km" else "${m.toInt()} m"
            return s.copy(length = StepLength(seconds = Math.round(m / 1000 * secPerKm).toDouble()), note = listOf(s.note, "≈ $label at target pace").filter { it.isNotBlank() }.joinToString(". "))
        }
        return def.copy(steps = def.steps.map { s ->
            when (s) {
                is RunStep.Single -> conv(s)
                is RunStep.Repeat -> s.copy(steps = s.steps.map(::conv))
            }
        })
    }

    private fun lengthOf(s: FlatStep) = s.length.seconds ?: s.length.meters ?: 0.0
    private fun measure(s: FlatStep, meters: Double, seconds: Double) = if (s.length.isTime) seconds else meters

    /**
     * Walks the steps over the series ([meters], [seconds] cumulative, ascending) up to its end.
     * [skips] are moving-seconds marks where the user skipped to the next step.
     */
    fun progress(steps: List<FlatStep>, meters: List<Double>, seconds: List<Double>, skips: List<Double> = emptyList()): StepProgress =
        walk(steps, meters, seconds, skips).first

    fun results(steps: List<FlatStep>, meters: List<Double>, seconds: List<Double>, skips: List<Double> = emptyList()): List<StepResult> =
        walk(steps, meters, seconds, skips).second

    private fun walk(steps: List<FlatStep>, m: List<Double>, t: List<Double>, skips: List<Double>): Pair<StepProgress, List<StepResult>> {
        val results = mutableListOf<StepResult>()
        if (steps.isEmpty()) return StepProgress(0, 0.0, 0.0, 0.0, true) to results
        var idx = 0
        var startM = 0.0; var startT = 0.0
        val pendingSkips = skips.sorted().toMutableList()
        fun close(endM: Double, endT: Double) {
            results += StepResult(steps[idx], endM - startM, endT - startT)
            idx++; startM = endM; startT = endT
        }
        for (i in 1 until m.size) {
            // Skips at or before this point end the current step where the skip happened.
            while (idx < steps.size && pendingSkips.isNotEmpty() && pendingSkips.first() <= t[i]) {
                val at = pendingSkips.removeAt(0)
                val f = if (t[i] == t[i - 1]) 1.0 else ((at - t[i - 1]) / (t[i] - t[i - 1])).coerceIn(0.0, 1.0)
                close(m[i - 1] + (m[i] - m[i - 1]) * f, maxOf(at, startT))
            }
            // A single point can finish several short steps.
            while (idx < steps.size) {
                val s = steps[idx]
                val target = (if (s.length.isTime) startT else startM) + lengthOf(s)
                val prev = if (s.length.isTime) t[i - 1] else m[i - 1]
                val cur = if (s.length.isTime) t[i] else m[i]
                if (cur < target) break
                val f = if (cur == prev) 1.0 else ((target - prev) / (cur - prev)).coerceIn(0.0, 1.0)
                close(m[i - 1] + (m[i] - m[i - 1]) * f, t[i - 1] + (t[i] - t[i - 1]) * f)
            }
            if (idx >= steps.size) break
        }
        val lastM = m.lastOrNull() ?: 0.0; val lastT = t.lastOrNull() ?: 0.0
        // Skips after the last point (just tapped) still move the workout on.
        while (idx < steps.size && pendingSkips.isNotEmpty()) { pendingSkips.removeAt(0); close(lastM, lastT) }
        val progress = if (idx >= steps.size) StepProgress(steps.size, startM, startT, 0.0, true)
        else {
            val s = steps[idx]
            StepProgress(idx, startM, startT, lengthOf(s) - measure(s, lastM - startM, lastT - startT), false)
        }
        return progress to results
    }
}
