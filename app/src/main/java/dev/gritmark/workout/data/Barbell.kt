package dev.gritmark.workout.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** One warm-up step: [pct] of the first working weight (0 = the empty bar) for [reps]. */
@Serializable
data class WarmupStep(val pct: Double, val reps: Int)

/**
 * The user's barbell kit (#15). Weights in kg; plates are the sizes available (pairs assumed).
 * Null fields fall back to the defaults for the user's units.
 */
@Serializable
data class BarbellSetup(
    val barKg: Double? = null,
    val platesKg: List<Double>? = null,
    val warmups: List<WarmupStep> = DEFAULT_WARMUPS,
) {
    fun bar(imperial: Boolean) = barKg ?: if (imperial) 45 * Progression.LB else 20.0
    fun plates(imperial: Boolean) = (platesKg ?: if (imperial) LB_PLATES.map { it * Progression.LB } else KG_PLATES).sortedDescending()

    companion object {
        val DEFAULT_WARMUPS = listOf(WarmupStep(0.0, 10), WarmupStep(0.4, 5), WarmupStep(0.6, 3), WarmupStep(0.8, 1))
        val KG_PLATES = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)
        val LB_PLATES = listOf(45.0, 35.0, 25.0, 10.0, 5.0, 2.5)
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun decode(s: String?): BarbellSetup = s?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: BarbellSetup()
        fun encode(b: BarbellSetup) = json.encodeToString(serializer(), b)
    }
}

data class PlateLoad(val perSide: List<Double>, val totalKg: Double, val exact: Boolean)

object BarbellMath {
    private const val EPS = 1e-6

    /** Plates per side for [targetKg] (heaviest first), loading as close as possible without going over. */
    fun plates(targetKg: Double, barKg: Double, platesKg: List<Double>): PlateLoad {
        var side = (targetKg - barKg) / 2
        val out = mutableListOf<Double>()
        if (side > EPS) for (p in platesKg.sortedDescending()) {
            while (side + EPS >= p) { out += p; side -= p }
        }
        val total = barKg + 2 * out.sum()
        return PlateLoad(out, total, abs(total - targetKg) < 1e-3)
    }

    /** Nearest weight the bar can actually be loaded to (bar + pairs of the smallest plate). */
    fun loadable(kg: Double, barKg: Double, platesKg: List<Double>): Double {
        if (kg <= barKg) return barKg
        val step = 2 * (platesKg.minOrNull() ?: return kg)
        return barKg + ((kg - barKg) / step).roundToInt() * step
    }

    /**
     * Warm-up sets ramping to [workKg]: each step's weight rounded to loadable plates, skipping
     * steps that land on the bar twice, go backwards or reach the working weight.
     * With [barKg] null (dumbbells, machines) weights round to [stepKg] and there's no bar step.
     */
    fun warmups(workKg: Double, steps: List<WarmupStep>, barKg: Double?, platesKg: List<Double>, stepKg: Double): List<Pair<Double, Int>> {
        if (workKg <= 0) return emptyList()
        val out = mutableListOf<Pair<Double, Int>>()
        for (s in steps.sortedBy { it.pct }) {
            val raw = if (s.pct <= 0) (barKg ?: continue) else workKg * s.pct
            val kg = if (barKg != null) loadable(raw, barKg, platesKg) else floor(raw / stepKg + 0.5) * stepKg
            if (kg <= 0 || kg >= workKg - EPS) continue
            if (out.isNotEmpty() && kg <= out.last().first + EPS) continue
            out += kg to s.reps
        }
        return out
    }

    /** "bar×10, 40%×5, 60%×3, 80%×1" ↔ steps. */
    fun schemeText(steps: List<WarmupStep>) = steps.joinToString(", ") { s ->
        (if (s.pct <= 0) "bar" else "${String.format(Locale.US, "%.0f", s.pct * 100)}%") + "×${s.reps}"
    }

    fun parseScheme(text: String): List<WarmupStep>? {
        val parts = text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return emptyList()
        return parts.map { p ->
            val m = Regex("^(bar|\\d+(?:\\.\\d+)?\\s*%?)\\s*[x×*]\\s*(\\d+)$", RegexOption.IGNORE_CASE).matchEntire(p) ?: return null
            val what = m.groupValues[1].lowercase()
            val pct = if (what == "bar") 0.0 else what.removeSuffix("%").trim().toDouble() / 100
            if (pct !in 0.0..0.99) return null
            WarmupStep(pct, m.groupValues[2].toInt().coerceIn(1, 30))
        }
    }
}

/** Automatic warm-ups (#28): which exercises use a bar, and the ramp a routine asks for. */
object Warmups {
    const val DEFAULT = "default"

    /** Barbells, plus anything flagged as using a bar (Smith machine and the like). */
    fun usesBar(e: Exercise) = e.equipment == "Barbell" || e.usesBar || e.name.contains("smith", ignoreCase = true)

    /** The ramp for a routine's setting: null when off, Settings' ramp for "default" (or an unreadable scheme). */
    fun scheme(spec: String?, settingsRamp: List<WarmupStep>): List<WarmupStep>? = when {
        spec == null -> null
        spec.isBlank() || spec.equals(DEFAULT, true) -> settingsRamp
        else -> BarbellMath.parseScheme(spec)?.takeIf { it.isNotEmpty() } ?: settingsRamp
    }

    /** JSON / editor value → stored setting: true / "default" → DEFAULT, false → null, a scheme → its tidy text. Null result + error for bad input. */
    fun normalize(raw: String?): Pair<String?, Boolean> {
        val t = raw?.trim() ?: return null to true
        return when (t.lowercase()) {
            "", "false", "no", "off", "none" -> null to true
            "true", "yes", "on", "default" -> DEFAULT to true
            else -> BarbellMath.parseScheme(t)?.takeIf { it.isNotEmpty() }?.let { BarbellMath.schemeText(it) to true } ?: (null to false)
        }
    }
}
