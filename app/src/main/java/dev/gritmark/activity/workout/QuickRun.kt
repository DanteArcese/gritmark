package dev.gritmark.activity.workout

/**
 * A one-step run for a set time or distance (#35): "Run for 30 minutes" from Move, or a plan
 * session with a `time`/`distance` but no structured workout. Optionally capped at easy pace
 * (a one-sided "easy or slower" target), and saved automatically when it ends.
 */
object QuickRun {
    fun def(seconds: Double? = null, meters: Double? = null, easyCap: Boolean = false, autoFinish: Boolean? = true, name: String? = null, metric: Boolean = true): RunWorkoutDef? {
        val length = when {
            seconds != null && seconds > 0 -> StepLength(seconds = seconds)
            meters != null && meters > 0 -> StepLength(meters = meters)
            else -> return null
        }
        val pace = if (easyCap) PaceTarget(zone = "easy", limit = PaceLimit.SLOWER) else null
        val label = name ?: "Run · ${length.seconds?.let { fmtDuration(it) } ?: fmtDistance(length.meters!!, metric)}"
        return RunWorkoutDef(label, listOf(RunStep.Single(StepType.RUN, length, pace)), autoFinish = autoFinish)
    }

    /** A planned run's length: the session's own fields, else "30 min" / "5 km" read from its text. */
    fun lengthOf(seconds: Double?, meters: Double?, title: String, description: String): Pair<Double?, Double?>? {
        if (seconds != null || meters != null) return seconds to meters
        val text = "$title $description".lowercase()
        Regex("""(\d+(?:\.\d+)?)\s*(min|mins|minutes|minute)\b""").find(text)?.let { return it.groupValues[1].toDouble() * 60 to null }
        Regex("""(\d+(?:\.\d+)?)\s*(km|k|mi|mile|miles)\b""").find(text)?.let {
            val n = it.groupValues[1].toDouble()
            return null to if (it.groupValues[2].startsWith("k")) n * 1000 else n * 1609.344
        }
        return null
    }
}
