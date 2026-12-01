package dev.gritmark.activity.workout

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale

enum class StepType(val title: String) { WARMUP("Warm-up"), WORK("Work"), RECOVERY("Recovery"), COOLDOWN("Cool-down") }

/** A step lasts either [seconds] of moving time or [meters] of distance. */
@Serializable
data class StepLength(val seconds: Double? = null, val meters: Double? = null) {
    val isTime get() = seconds != null
}

/**
 * Pace target as seconds per km ([fast] ≤ [slow]), or a zone name ("easy", "tempo", "interval",
 * "repetition") resolved from your current training paces when the run starts.
 */
@Serializable
data class PaceTarget(val fast: Double? = null, val slow: Double? = null, val zone: String? = null)

@Serializable
sealed interface RunStep {
    @Serializable @SerialName("step")
    data class Single(val type: StepType, val length: StepLength, val pace: PaceTarget? = null, val note: String = "") : RunStep

    @Serializable @SerialName("repeat")
    data class Repeat(val times: Int, val steps: List<Single>) : RunStep
}

@Serializable
data class RunWorkoutDef(val name: String, val steps: List<RunStep>, val notes: String = "", val plan: PacePlan? = null)

/** One step after expanding repeats, as the recorder follows it. */
data class FlatStep(
    val index: Int,
    val type: StepType,
    val length: StepLength,
    val pace: PaceTarget?,
    val note: String,
    /** "Rep 2/6" inside a repeat, else null. */
    val rep: String?,
) {
    fun lengthLabel(metric: Boolean): String = length.seconds?.let { fmtDuration(it) } ?: length.meters!!.let { fmtDistance(it, metric) }
    fun title(metric: Boolean) = listOfNotNull(rep, type.title, lengthLabel(metric)).joinToString(" · ")
}

fun fmtDuration(s: Double): String {
    val t = s.toLong()
    return when {
        t % 60 == 0L && t >= 60 -> "${t / 60} min"
        t < 60 -> "$t s"
        else -> String.format(Locale.US, "%d:%02d", t / 60, t % 60)
    }
}

fun fmtDistance(m: Double, metric: Boolean): String = when {
    !metric && m >= 800 && (m / 1609.344).let { kotlin.math.abs(it - Math.round(it * 4) / 4.0) < 0.01 } -> "${dev.gritmark.core.units.Format.number(m / 1609.344, 2)} mi"
    m >= 1000 && m % 100 == 0.0 -> "${dev.gritmark.core.units.Format.number(m / 1000, 2)} km"
    else -> "${m.toInt()} m"
}
