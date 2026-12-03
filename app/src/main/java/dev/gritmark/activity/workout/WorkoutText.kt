package dev.gritmark.activity.workout

import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem
import java.util.Locale

/** Short on-screen strings for workout steps. */
object WorkoutText {
    fun remaining(s: FlatStep, remaining: Double, u: UnitSystem): String =
        if (s.length.isTime) "${Format.clock(kotlin.math.ceil(remaining).toLong())} left"
        else "${shortDistance(remaining.coerceAtLeast(0.0), u)} left"

    fun shortDistance(m: Double, u: UnitSystem): String =
        if (u == UnitSystem.METRIC) (if (m < 1000) "${m.toInt()} m" else "${Format.number(m / 1000, 2)} km")
        else (if (m < 400) "${(m * 1.0936133).toInt()} yd" else "${Format.number(m / 1609.344, 2)} mi")

    /** "4:50–5:05 /km" in the user's units, or the zone name if unresolved. */
    fun pace(p: PaceTarget?, u: UnitSystem): String? {
        p ?: return null
        val zoneName = p.zone?.replaceFirstChar { it.titlecase() }
        val (fast, slow) = p.bounds ?: return zoneName?.let { z ->
            when (p.limit) { PaceLimit.SLOWER -> "$z or slower"; PaceLimit.FASTER -> "$z or faster"; null -> z }
        }
        val k = if (u == UnitSystem.METRIC) 1.0 else 1.609344
        val unit = if (u == UnitSystem.METRIC) "/km" else "/mi"
        val zone = zoneName?.let { "$it " }.orEmpty()
        // One-sided (#35): "≥ 11:30 /mi" = no faster than 11:30.
        if (slow == null) return "$zone≥ ${clock(fast!! * k)} $unit"
        if (fast == null) return "$zone≤ ${clock(slow * k)} $unit"
        val a = clock(fast * k); val b = clock(slow * k)
        return if (a == b) "$zone$a $unit" else "$zone$a–$b $unit"
    }

    fun paceValue(secPerKm: Double?, u: UnitSystem): String {
        secPerKm ?: return "--:--"
        return "${clock(secPerKm * if (u == UnitSystem.METRIC) 1.0 else 1.609344)} ${if (u == UnitSystem.METRIC) "/km" else "/mi"}"
    }

    fun verdict(v: Int?): String? = when (v) { -1 -> "Faster than target"; 0 -> "On target"; 1 -> "Slower than target"; else -> null }

    private fun clock(s: Double) = Math.round(s).let { String.format(Locale.US, "%d:%02d", it / 60, it % 60) }

    /** One line per top-level step for lists: "Warm-up 10 min · 6× (Work 400 m @ Interval, Recovery 90 s) · Cool-down 10 min". */
    fun summary(def: RunWorkoutDef, u: UnitSystem): String {
        def.plan?.let { p ->
            val how = when (p.strategy) { PacePlans.NEGATIVE -> "negative splits"; PacePlans.CUSTOM -> "custom splits"; else -> "even splits" }
            return "Pace plan: ${shortDistance(p.distanceM, u)} in ${clockText(p.goalSeconds)} · $how (${p.splitSeconds.size} × ${if (p.splitM > 1500) "mile" else "km"})"
        }
        fun one(s: RunStep.Single) = "${s.type.title} ${s.length.seconds?.let(::fmtDuration) ?: shortDistance(s.length.meters!!, u)}" +
            (pace(s.pace, u)?.let { " @ $it" }.orEmpty())
        return def.steps.joinToString(" · ") { s ->
            when (s) {
                is RunStep.Single -> one(s)
                is RunStep.Repeat -> "${s.times}× (${s.steps.joinToString(", ", transform = ::one)})"
            }
        }
    }

    fun totals(def: RunWorkoutDef): Pair<Double, Double> {
        val f = StepEngine.flatten(def)
        return f.sumOf { it.length.seconds ?: 0.0 } to f.sumOf { it.length.meters ?: 0.0 }
    }
}
