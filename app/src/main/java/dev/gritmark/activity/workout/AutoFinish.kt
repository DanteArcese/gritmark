package dev.gritmark.activity.workout

/**
 * Auto-finish (#35): when a workout's last step ends, a short countdown, then the recording is
 * saved with its time and distance cut at the end of the last step.
 */
object AutoFinish {
    const val COUNTDOWN_SECONDS = 10

    /** Distance (m) and moving time (s) at the end of the last step, or null while steps remain. */
    fun endMark(steps: List<FlatStep>, meters: List<Double>, seconds: List<Double>, skips: List<Double> = emptyList()): Pair<Double, Double>? {
        if (steps.isEmpty()) return null
        val results = StepEngine.results(steps, meters, seconds, skips)
        if (results.size < steps.size) return null
        return results.sumOf { it.meters } to results.sumOf { it.seconds }
    }

    /** Whole seconds left before saving, counting down from [startedAtMs]. */
    fun secondsLeft(startedAtMs: Long, nowMs: Long): Int =
        (COUNTDOWN_SECONDS - ((nowMs - startedAtMs) / 1000).toInt()).coerceAtLeast(0)

    /**
     * Index of the last track point to keep so moving time ends at [endSeconds]: the first point
     * at or past it (GPS fixes come every second, so it's within about a second).
     */
    fun lastPointIndex(movingMs: List<Long>, endSeconds: Double): Int {
        val i = movingMs.indexOfFirst { it / 1000.0 >= endSeconds - 1e-6 }
        return if (i < 0) movingMs.lastIndex else i
    }

    /**
     * Indoors there's no measured distance: estimate it from the steps' target paces (the plan's
     * distance steps were turned into timed steps at target pace). Null when a step has no pace.
     */
    fun indoorDistance(steps: List<FlatStep>, results: List<StepResult>): Double? {
        if (results.isEmpty()) return null
        var total = 0.0
        for (r in results) {
            val pace = r.step.pace?.reference ?: return null
            total += r.seconds / pace * 1000
        }
        return total
    }
}
