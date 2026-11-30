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

    fun split(n: Int, totalSeconds: Long, splitSeconds: Double, u: UnitSystem): Cue {
        val unit = if (u == UnitSystem.METRIC) (if (n == 1) "kilometer" else "kilometers") else (if (n == 1) "mile" else "miles")
        return Cue("$n $unit. Time ${clockWords(totalSeconds.toDouble())}. Split ${clockWords(splitSeconds)}.", alert = false)
    }

    fun paceWords(p: PaceTarget, metric: Boolean): String? {
        val k = if (metric) 1.0 else 1.609344
        val fast = (p.fast ?: return null) * k; val slow = (p.slow ?: p.fast) * k
        val unit = if (metric) "per kilometer" else "per mile"
        val mid = (fast + slow) / 2
        return "target ${clockWords(mid)} $unit"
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

/**
 * Turns successive recording snapshots into cues: a step change (including the first step when
 * a workout starts), the end of the workout, and optional distance splits.
 */
class CueTracker(private val splitMeters: Double) {
    private var lastIndex: Int? = null
    private var lastSplit = -1
    private var lastSplitSeconds = 0L

    fun feed(steps: List<FlatStep>, index: Int?, done: Boolean, meters: Double, movingSeconds: Long, spokenSplits: Boolean, u: UnitSystem): List<Cue> {
        val out = mutableListOf<Cue>()
        if (index != null && index != lastIndex) {
            if (done) { if (lastIndex != null) out += Cues.finished() }
            else out += Cues.stepStart(steps[index], steps.size, u)
            lastIndex = index
        }
        val n = (meters / splitMeters).toInt()
        if (lastSplit < 0) { lastSplit = n; lastSplitSeconds = movingSeconds } // don't announce on (re)start
        else if (n > lastSplit) {
            if (spokenSplits) out += Cues.split(n, movingSeconds, (movingSeconds - lastSplitSeconds).toDouble() / (n - lastSplit), u)
            lastSplit = n; lastSplitSeconds = movingSeconds
        }
        return out
    }
}
