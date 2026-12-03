package dev.gritmark.activity.workout

import dev.gritmark.core.units.UnitSystem

/** Editable text form of a workout, as the editor screen holds it. */
data class EStep(
    val key: Long,
    val type: StepType = StepType.WORK,
    val isTime: Boolean = true,
    val length: String = "",
    /** "" = no target, a zone name, or "4:50-5:00" in the user's pace unit. */
    val pace: String = "",
    /** One-sided target (#35): only warn when faster (SLOWER) or slower (FASTER) than [pace]. */
    val limit: PaceLimit? = null,
    val note: String = "",
)

/** A single step ([repeat] null) or a repeat block. */
data class EBlock(val key: Long, val repeat: Int?, val steps: List<EStep>)

object RunWorkoutEditing {
    val zones = listOf("easy", "tempo", "interval", "repetition")
    private var nextKey = 1L
    fun key() = nextKey++

    fun toEdit(def: RunWorkoutDef, u: UnitSystem): List<EBlock> = def.steps.map { s ->
        when (s) {
            is RunStep.Single -> EBlock(key(), null, listOf(step(s, u)))
            is RunStep.Repeat -> EBlock(key(), s.times, s.steps.map { step(it, u) })
        }
    }

    private fun step(s: RunStep.Single, u: UnitSystem): EStep {
        val metric = u == UnitSystem.METRIC
        return EStep(
            key(), s.type, s.length.isTime,
            s.length.seconds?.let(::clock) ?: fmtDistance(s.length.meters!!, metric),
            s.pace?.let { p -> p.zone ?: RunWorkoutTransfer.paceText(p.copy(limit = null).let { q -> if (p.limit == PaceLimit.FASTER) q.copy(fast = q.slow) else q }, metric).substringBefore(" ") }.orEmpty(),
            s.pace?.limit,
            s.note,
        )
    }

    /** Builds the workout, or returns the problems that stop it saving. */
    fun build(name: String, notes: String, blocks: List<EBlock>, u: UnitSystem, autoFinish: Boolean? = null): Pair<RunWorkoutDef?, List<String>> {
        val problems = mutableListOf<String>()
        var n = 0
        fun single(e: EStep): RunStep.Single? {
            n++
            val len = if (e.isTime) parseDuration(e.length)?.let { StepLength(seconds = it) }
            else parseDistance(e.length, u)?.let { StepLength(meters = it) }
            if (len == null || (len.seconds ?: len.meters ?: 0.0) <= 0) {
                problems += "Step $n: enter a ${if (e.isTime) "time like 10:00 or 90 s" else "distance like 400 m or 1 mi"}."
                return null
            }
            val pace = e.pace.trim().takeIf { it.isNotEmpty() }?.let { p ->
                val unit = if (p.contains("/")) p else "$p ${if (u == UnitSystem.METRIC) "/km" else "/mi"}"
                val base = if (p.lowercase() in zones) p else unit
                val text = when (e.limit) {
                    PaceLimit.SLOWER -> if (p.lowercase() in zones) "$base or slower" else "slower than $base"
                    PaceLimit.FASTER -> if (p.lowercase() in zones) "$base or faster" else "faster than $base"
                    null -> base
                }
                RunWorkoutTransfer.pace(text).also { if (it == null) problems += "Step $n: pace should look like 5:00 or 4:50-5:00." }
            }
            return RunStep.Single(e.type, len, pace, e.note.trim())
        }
        val steps = blocks.mapNotNull { b ->
            if (b.repeat == null) b.steps.firstOrNull()?.let(::single)
            else {
                val inner = b.steps.mapNotNull(::single)
                if (b.repeat < 1) { problems += "Repeat count must be at least 1."; null }
                else inner.takeIf { it.isNotEmpty() }?.let { RunStep.Repeat(b.repeat, it) }
            }
        }
        if (name.isBlank()) problems += "Give the workout a name."
        if (steps.isEmpty() && problems.isEmpty()) problems += "Add at least one step."
        return (if (problems.isEmpty()) RunWorkoutDef(name.trim(), steps, notes.trim(), autoFinish = autoFinish) else null) to problems
    }

    /** Plain numbers are minutes ("12" → 12 min); "1:30" is m:ss; "90 s" also works. */
    fun parseDuration(s: String): Double? {
        val t = s.trim()
        t.toDoubleOrNull()?.let { return it * 60 }
        return RunWorkoutTransfer.duration(t)
    }

    /** Plain numbers ≥ 50 are meters, smaller ones km or miles ("400" → 400 m, "2" → 2 km/mi). */
    fun parseDistance(s: String, u: UnitSystem): Double? {
        val t = s.trim()
        t.toDoubleOrNull()?.let { v -> return if (v >= 50) v else v * if (u == UnitSystem.METRIC) 1000.0 else 1609.344 }
        return RunWorkoutTransfer.distance(t)
    }

    private fun clock(s: Double) = Math.round(s).let { if (it % 60 == 0L) "${it / 60}" else String.format(java.util.Locale.US, "%d:%02d", it / 60, it % 60) }
}
