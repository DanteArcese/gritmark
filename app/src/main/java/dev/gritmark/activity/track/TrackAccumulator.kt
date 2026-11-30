package dev.gritmark.activity.track

import kotlin.math.max

/**
 * Turns raw GPS fixes into clean stats. Deterministic, so the same points always give the
 * same result: the recorder feeds it live and summaries replay stored points through it.
 *
 * Filtering:
 * - fixes worse than [maxAccuracyM] are dropped;
 * - fixes that imply a speed faster than the activity's max (teleports) are dropped;
 * - positions are averaged over the last few fixes, then movement is only counted once
 *   you're [jitterM] from the last
 *   counted point (or the fix's accuracy radius, if larger), so GPS wander while standing
 *   still doesn't add distance.
 * Auto-pause: if the distance covered over the last [autoPauseWindowMs] is below the
 * activity's walking-pace threshold, the clock stops until you move again.
 */
class TrackAccumulator(
    val type: ActivityType,
    private val autoPause: Boolean = true,
    private val maxAccuracyM: Double = 25.0,
    private val jitterM: Double = 3.0,
    private val autoPauseWindowMs: Long = 10_000,
    private val smoothN: Int = 5,
    private val elevationThresholdM: Double = 3.0,
) {
    /** A point that made it through filtering, with running totals at that moment. */
    data class Point(val sample: GpsSample, val segment: Int, val distance: Double, val movingMs: Long)

    var distance = 0.0; private set
    var movingMs = 0L; private set
    var elevationGain = 0.0; private set
    var maxSpeed = 0.0; private set
    var autoPaused = false; private set
    val points = mutableListOf<Point>()

    private var segment = 0
    private var newSegment = true
    private var last: GpsSample? = null        // last accepted fix
    private var anchor: Pos? = null            // last (smoothed) position that counted distance
    private val recent = ArrayDeque<GpsSample>() // for position smoothing

    private data class Pos(val time: Long, val lat: Double, val lon: Double)

    /** Mean of the last [smoothN] fixes in this segment: cuts random GPS wander by ~√N. */
    private fun smoothed(): Pos = Pos(recent.last().time, recent.sumOf { it.lat } / recent.size, recent.sumOf { it.lon } / recent.size)
    private val window = ArrayDeque<Pair<Long, Double>>() // (time, cumulative distance)
    private var smoothedAlt: Double? = null
    private var altAnchor: Double? = null

    /** Call when the user pauses; the next fix starts a new segment (no distance across the gap). */
    fun pause() { flush(); newSegment = true }

    /** Call when recording stops: counts the distance still held back by smoothing. */
    fun finish() = flush()

    private fun flush() {
        val a = anchor ?: return
        val l = last ?: return
        val d = GpsMath.distance(a.lat, a.lon, l.lat, l.lon)
        if (d >= jitterM) {
            distance += d
            anchor = Pos(l.time, l.lat, l.lon)
            points.lastOrNull()?.let { points[points.lastIndex] = it.copy(distance = distance) }
        }
    }

    /** Returns true if the fix was accepted. */
    fun add(s: GpsSample): Boolean {
        if (s.accuracy > maxAccuracyM) return false
        val prev = last
        if (prev != null && s.time <= prev.time) return false

        if (newSegment || prev == null) {
            if (prev != null) segment++
            newSegment = false
            recent.clear(); recent.addLast(s)
            last = s; anchor = smoothed()
            window.clear(); window.addLast(s.time to distance)
            autoPaused = false
            trackAltitude(s)
            points += Point(s, segment, distance, movingMs)
            return true
        }

        val dt = s.time - prev.time
        val fromPrev = GpsMath.distance(prev.lat, prev.lon, s.lat, s.lon)
        if (fromPrev / (dt / 1000.0) > type.maxSpeedMps) return false // teleport

        recent.addLast(s)
        if (recent.size > smoothN) recent.removeFirst()
        val a = anchor!!
        val pos = smoothed()
        val fromAnchor = GpsMath.distance(a.lat, a.lon, pos.lat, pos.lon)
        if (fromAnchor >= max(jitterM, s.accuracy)) {
            distance += fromAnchor
            val v = fromAnchor / ((pos.time - a.time) / 1000.0)
            maxSpeed = max(maxSpeed, max(v.coerceAtMost(type.maxSpeedMps), (s.speed ?: 0.0).coerceAtMost(type.maxSpeedMps)))
            anchor = pos
        }

        window.addLast(s.time to distance)
        while (window.size > 2 && s.time - window[1].first >= autoPauseWindowMs) window.removeFirst()
        val span = s.time - window.first().first
        if (autoPause && span >= autoPauseWindowMs) {
            val v = (distance - window.first().second) / (span / 1000.0)
            autoPaused = v < type.autoPauseBelowMps
        }
        if (!autoPaused) movingMs += dt

        trackAltitude(s)
        last = s
        points += Point(s, segment, distance, movingMs)
        return true
    }

    /** Average speed over the last ~10 s of movement (m/s); 0 while auto-paused. */
    fun currentSpeed(): Double {
        if (autoPaused || window.size < 2) return 0.0
        val (t0, d0) = window.first(); val (t1, d1) = window.last()
        return if (t1 > t0) (d1 - d0) / ((t1 - t0) / 1000.0) else 0.0
    }

    fun averageSpeed(): Double = if (movingMs > 0) distance / (movingMs / 1000.0) else 0.0

    // Elevation: exponential smoothing, then only count climbs of at least the threshold.
    private fun trackAltitude(s: GpsSample) {
        val alt = s.altitude ?: return
        val sm = smoothedAlt?.let { it + 0.3 * (alt - it) } ?: alt
        smoothedAlt = sm
        val anchorAlt = altAnchor
        if (anchorAlt == null) { altAnchor = sm; return }
        when {
            sm - anchorAlt >= elevationThresholdM -> { elevationGain += sm - anchorAlt; altAnchor = sm }
            sm < anchorAlt -> altAnchor = sm // follow descents down so the next climb starts from the bottom
        }
    }

    companion object {
        fun replay(type: ActivityType, samples: List<Pair<GpsSample, Int>>, autoPause: Boolean = true): TrackAccumulator {
            val acc = TrackAccumulator(type, autoPause)
            var seg = samples.firstOrNull()?.second
            samples.forEach { (s, segment) ->
                if (segment != seg) { acc.pause(); seg = segment }
                acc.add(s)
            }
            acc.finish()
            return acc
        }
    }
}
