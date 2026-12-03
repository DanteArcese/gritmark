package dev.gritmark.activity.workout

import dev.gritmark.activity.record.Cue
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem
import java.util.Locale

/** The words spoken at each moment of a run. Pure, so they're easy to test. */
object Cues {
    fun stepStart(s: FlatStep, total: Int, u: UnitSystem): Cue {
        val metric = u == UnitSystem.METRIC
        val pace = s.pace?.let { paceWords(it, metric) }?.let { ", $it" }.orEmpty()
        val rep = s.rep?.let { "$it. " }.orEmpty().replace("/", " of ")
        val len = s.length.seconds?.let { durationWords(it) } ?: distanceWords(s.length.meters!!, metric)
        val last = if (s.index == total - 1) "Last step. " else ""
        return Cue("$last$rep${s.type.title}, $len$pace.${s.note.takeIf { it.isNotBlank() }?.let { " $it." }.orEmpty()}", alert = true)
    }

    fun finished(): Cue = Cue("Workout complete. Keep recording to cool down, or finish when you're ready.", alert = true)

    /** Auto-finish (#35): "Workout complete, 20 minutes, 1.86 miles, average 10:49 per mile. Saving in 10 seconds." */
    fun finishedSummary(seconds: Double, meters: Double, u: UnitSystem, indoor: Boolean): Cue {
        val metric = u == UnitSystem.METRIC
        val parts = mutableListOf("Workout complete", durationWords(Math.round(seconds).toDouble()))
        if (!indoor && meters > 50) {
            parts += distanceWords(meters, metric).let { if (!metric && meters < 800) "${Format.number(meters / 1609.344, 2)} miles" else it }
            val perUnit = seconds / (meters / if (metric) 1000.0 else 1609.344)
            parts += "average ${clockWords(perUnit)} per ${if (metric) "kilometer" else "mile"}"
        }
        return Cue(parts.joinToString(", ") + ". Saving in ${AutoFinish.COUNTDOWN_SECONDS} seconds.", alert = true)
    }

    fun split(n: Int, totalSeconds: Long, splitSeconds: Double, u: UnitSystem): Cue {
        val unit = if (u == UnitSystem.METRIC) (if (n == 1) "kilometer" else "kilometers") else (if (n == 1) "mile" else "miles")
        return Cue("$n $unit. Time ${clockWords(totalSeconds.toDouble())}. Split ${clockWords(splitSeconds)}.", alert = false)
    }

    fun paceWords(p: PaceTarget, metric: Boolean): String? {
        val k = if (metric) 1.0 else 1.609344
        val (fast, slow) = p.bounds ?: return null
        val unit = if (metric) "per kilometer" else "per mile"
        if (slow == null) return "no faster than ${clockWords(fast!! * k)} $unit"
        if (fast == null) return "faster than ${clockWords(slow * k)} $unit"
        return "target ${clockWords((fast + slow) / 2 * k)} $unit"
    }

    fun durationWords(s: Double): String {
        val t = s.toLong(); val m = t / 60; val r = t % 60
        return listOfNotNull(
            m.takeIf { it > 0 }?.let { "$it minute${if (it == 1L) "" else "s"}" },
            r.takeIf { it > 0 }?.let { "$it second${if (it == 1L) "" else "s"}" },
        ).joinToString(" ").ifEmpty { "0 seconds" }
    }

    fun distanceWords(m: Double, metric: Boolean): String = when {
        !metric && m >= 800 -> "${Format.number(m / 1609.344, 2)} miles"
        m >= 1000 -> "${Format.number(m / 1000, 2)} kilometers"
        else -> "${m.toInt()} meters"
    }

    fun clockWords(s: Double): String {
        val t = Math.round(s); val h = t / 3600; val m = (t % 3600) / 60; val r = t % 60
        return if (h > 0) String.format(Locale.US, "%d hours %d minutes", h, m)
        else if (m > 0) "$m ${if (m == 1L) "minute" else "minutes"} $r"
        else "$r seconds"
    }
}

/** Words for pace plans (#26). */
object PlanCues {
    private fun unitWord(p: PacePlan, n: Int) = if (p.splitM > 1500) (if (n == 1) "mile" else "miles") else (if (n == 1) "kilometer" else "kilometers")
    fun aheadWords(ahead: Double): String {
        val s = Math.round(kotlin.math.abs(ahead))
        return when { s < 2 -> "on plan"; ahead > 0 -> "$s seconds ahead"; else -> "$s seconds behind" }
    }

    fun start(p: PacePlan, name: String): Cue = Cue(
        "$name. ${Cues.distanceWords(p.distanceM, p.splitM < 1500)} in ${Cues.clockWords(p.goalSeconds)}. First ${unitWord(p, 1)} ${Cues.clockWords(p.splitSeconds.first())}.",
        alert = true,
    )

    fun split(p: PacePlan, n: Int, splitSeconds: Double, status: PlanStatus): Cue {
        val target = p.splitSeconds.getOrNull(n - 1)
        return Cue(
            "${unitWord(p, 1).replaceFirstChar { it.uppercase() }} $n, ${Cues.clockWords(splitSeconds)}" +
                (target?.let { ", target ${Cues.clockWords(it)}" } ?: "") +
                ", ${aheadWords(status.aheadSeconds)}. Projected finish ${Cues.clockWords(status.projectedSeconds)}.",
            alert = false,
        )
    }

    fun finished(p: PacePlan, seconds: Double): Cue {
        val diff = seconds - p.goalSeconds
        val verdict = when { kotlin.math.abs(diff) < 1 -> "right on your goal"; diff < 0 -> "${Math.round(-diff)} seconds under your goal"; else -> "${Math.round(diff)} seconds over your goal" }
        return Cue("Finished in ${Cues.clockWords(seconds)}, $verdict.", alert = true)
    }

    fun offPace(side: Int): Cue = Cue(if (side > 0) "Speed up" else "Ease off", alert = true)
}

/**
 * Turns successive recording snapshots into cues: a step change (including the first step when
 * a workout starts), the end of the workout, and optional distance splits.
 */
class CueTracker(private val splitMeters: Double) {
    private var lastIndex: Int? = null
    private var lastSplit = -1
    private var lastSplitSeconds = 0L
    private val offPace = OffPaceMonitor()

    /**
     * With a pace [plan] (#26), splits follow the plan's unit and are always announced with the
     * target, ahead/behind and projected finish, and per-split step cues are left out. With
     * [offPaceAlerts], a step with a pace target nudges when [currentSecPerKm] stays outside it.
     */
    fun feed(
        steps: List<FlatStep>, index: Int?, done: Boolean, meters: Double, movingSeconds: Long, spokenSplits: Boolean, u: UnitSystem,
        plan: PacePlan? = null, planName: String = "", currentSecPerKm: Double? = null, offPaceAlerts: Boolean = false,
        autoFinish: Boolean = false, endMark: Pair<Double, Double>? = null, indoor: Boolean = false,
    ): List<Cue> {
        val out = mutableListOf<Cue>()
        if (index != null && index != lastIndex) {
            when {
                plan != null && done -> if (lastIndex != null) out += PlanCues.finished(plan, PacePlans.finishSeconds(plan, meters, movingSeconds.toDouble()))
                    .let { c -> if (autoFinish) c.copy(speech = c.speech + " Saving in ${AutoFinish.COUNTDOWN_SECONDS} seconds.") else c }
                done && autoFinish -> if (lastIndex != null) out += Cues.finishedSummary(endMark?.second ?: movingSeconds.toDouble(), endMark?.first ?: meters, u, indoor)
                plan != null -> if (lastIndex == null) out += PlanCues.start(plan, planName)
                done -> if (lastIndex != null) out += Cues.finished()
                else -> out += Cues.stepStart(steps[index], steps.size, u)
            }
            lastIndex = index
        }
        val unit = plan?.splitM ?: splitMeters
        val n = (meters / unit).toInt()
        if (lastSplit < 0) { lastSplit = n; lastSplitSeconds = movingSeconds } // don't announce on (re)start
        else if (n > lastSplit) {
            val splitTime = (movingSeconds - lastSplitSeconds).toDouble() / (n - lastSplit)
            if (plan != null) { if (n <= plan.splitSeconds.lastIndex) out += PlanCues.split(plan, n, splitTime, PacePlans.status(plan, meters, movingSeconds.toDouble())) }
            else if (spokenSplits) out += Cues.split(n, movingSeconds, splitTime, u)
            lastSplit = n; lastSplitSeconds = movingSeconds
        }
        if (offPaceAlerts && !done && index != null) {
            val side = offPace.feed(steps.getOrNull(index)?.pace, currentSecPerKm, movingSeconds)
            if (side != 0) out += PlanCues.offPace(side)
        }
        return out
    }
}
