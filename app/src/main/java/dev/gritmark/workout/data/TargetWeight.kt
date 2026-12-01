package dev.gritmark.workout.data

import java.util.Locale

/** A starting weight from a routine file: kilograms, or a fraction of estimated 1RM. */
data class TargetWeight(val kg: Double? = null, val pct1Rm: Double? = null)

object TargetWeights {
    /**
     * 100 (kg) · "100 kg" · "225 lb" / "225lbs" · "75%1RM" / "75% 1RM" / "75% of 1RM" / "75%" (of 1RM)
     * · "bodyweight" / "bw" (0) → a target, or null when it can't be read.
     */
    fun parse(s: String): TargetWeight? {
        val t = s.trim().lowercase()
        if (t.isEmpty()) return null
        if (t in setOf("bw", "bodyweight", "body weight", "0")) return TargetWeight(kg = 0.0)
        val n = Regex("\\d+(?:[.,]\\d+)?").find(t)?.value?.replace(',', '.')?.toDoubleOrNull() ?: return null
        if (t.contains("%")) return (n / 100).takeIf { it in 0.2..1.1 }?.let { TargetWeight(pct1Rm = it) }
        val rest = t.replace(Regex("\\d+(?:[.,]\\d+)?"), "").trim()
        return when {
            rest.isEmpty() || rest == "kg" || rest == "kgs" -> TargetWeight(kg = n)
            rest.startsWith("lb") || rest.startsWith("pound") -> TargetWeight(kg = n * Progression.LB)
            else -> null
        }?.takeIf { (it.kg ?: 0.0) <= 1000 }
    }

    /** For export and previews: "100 kg", "225 lb" or "75%1RM". */
    fun format(kg: Double?, pct1Rm: Double?, imperial: Boolean): String? = when {
        kg != null -> if (imperial) "${num(kg / Progression.LB, 1)} lb" else "${num(kg, 2)} kg"
        pct1Rm != null -> "${num(pct1Rm * 100, 1)}%1RM"
        else -> null
    }

    /** "100 kg" (via [show]) or "75%1RM"; null when there's no weight. */
    fun describe(kg: Double?, pct1Rm: Double?, show: (Double) -> String): String? = when {
        kg != null -> show(kg)
        pct1Rm != null -> "${num(pct1Rm * 100, 1)}%1RM"
        else -> null
    }

    /** " @ 225 lb" / " @ 225 lb / 75%1RM" for summaries; empty when there are no starting weights. */
    fun summary(exerciseKg: Double?, exercisePct: Double?, perSet: List<SetTarget>, imperial: Boolean): String {
        val sets = perSet.mapNotNull { format(it.weightKg, it.pct1Rm, imperial) }
        val all = (listOfNotNull(format(exerciseKg, exercisePct, imperial)) + sets).distinct()
        return if (all.isEmpty()) "" else " @ " + all.joinToString(" / ")
    }

    /** Editor text in the user's units: "102.5" or "75%" (blank = none). */
    fun editText(kg: Double?, pct1Rm: Double?, imperial: Boolean): String = when {
        kg != null -> num(if (imperial) kg / Progression.LB else kg, 2)
        pct1Rm != null -> "${num(pct1Rm * 100, 1)}%"
        else -> ""
    }

    /** Editor input: a plain number is in the user's units; "75%" is of estimated 1RM. Blank → none. */
    fun fromEditText(text: String, imperial: Boolean): TargetWeight? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (t.contains('%')) return parse(t)
        val n = t.replace(',', '.').toDoubleOrNull() ?: return parse(t)
        return TargetWeight(kg = if (imperial) n * Progression.LB else n)
    }

    private fun num(v: Double, decimals: Int): String {
        val s = String.format(Locale.US, "%.${decimals}f", v)
        return s.trimEnd('0').trimEnd('.')
    }
}
