package dev.gritmark.activity.track

/** Distance/time/elevation along a track, one entry per accepted point. */
data class TrackSeries(val distance: List<Double>, val movingSeconds: List<Double>, val altitude: List<Double?>) {
    companion object {
        fun of(points: List<TrackAccumulator.Point>) = TrackSeries(
            points.map { it.distance }, points.map { it.movingMs / 1000.0 }, points.map { it.sample.altitude },
        )
    }
}

data class Split(val index: Int, val distanceMeters: Double, val seconds: Double, val elevationDelta: Double?) {
    val paceSecondsPerMeter get() = if (distanceMeters > 0) seconds / distanceMeters else 0.0
}

object SplitMath {
    /** Splits every [unitMeters] (1000 for km, 1609.344 for miles); the last one may be partial. */
    fun splits(s: TrackSeries, unitMeters: Double): List<Split> {
        if (s.distance.size < 2) return emptyList()
        val out = mutableListOf<Split>()
        var startD = 0.0; var startT = 0.0; var startAlt = s.altitude.firstOrNull { it != null }
        var boundary = unitMeters
        for (i in 1 until s.distance.size) {
            while (s.distance[i] >= boundary) {
                val t = interp(s.distance[i - 1], s.movingSeconds[i - 1], s.distance[i], s.movingSeconds[i], boundary)
                val alt = s.altitude[i] ?: s.altitude[i - 1]
                out += Split(out.size + 1, boundary - startD, t - startT, if (alt != null && startAlt != null) alt - startAlt else null)
                startD = boundary; startT = t; startAlt = alt ?: startAlt
                boundary += unitMeters
            }
        }
        val endD = s.distance.last(); val endT = s.movingSeconds.last()
        if (endD - startD > 10) {
            val alt = s.altitude.lastOrNull { it != null }
            out += Split(out.size + 1, endD - startD, endT - startT, if (alt != null && startAlt != null) alt - startAlt else null)
        }
        return out
    }

    /**
     * Fastest time to cover [target] meters anywhere in the track (moving time), or null if
     * the track is shorter. Two pointers over the cumulative series, interpolating the start.
     */
    fun bestEffort(s: TrackSeries, target: Double): Double? {
        val d = s.distance; val t = s.movingSeconds
        if (d.isEmpty() || d.last() - d.first() < target) return null
        var best = Double.MAX_VALUE
        var i = 0
        for (j in d.indices) {
            // advance i while the window starting at i+1 still covers the target
            while (i + 1 < j && d[j] - d[i + 1] >= target) i++
            if (d[j] - d[i] >= target) {
                // the start point that makes the window exactly `target` long lies between i and i+1
                val startD = d[j] - target
                val startT = if (i + 1 <= j) interp(d[i], t[i], d[i + 1], t[i + 1], startD.coerceIn(d[i], d[i + 1])) else t[i]
                best = minOf(best, t[j] - startT)
            }
        }
        return best.takeIf { it < Double.MAX_VALUE }
    }

    private fun interp(d0: Double, t0: Double, d1: Double, t1: Double, d: Double): Double =
        if (d1 == d0) t1 else t0 + (t1 - t0) * (d - d0) / (d1 - d0)
}

/** Distances tracked as personal bests. */
enum class BestEffortDistance(val label: String, val meters: Double, val forTypes: Set<ActivityType>) {
    K1("1 km", 1000.0, setOf(ActivityType.RUN)),
    MILE("1 mile", 1609.344, setOf(ActivityType.RUN)),
    K5("5 km", 5000.0, setOf(ActivityType.RUN)),
    K10("10 km", 10_000.0, setOf(ActivityType.RUN)),
    HALF("Half marathon", 21_097.5, setOf(ActivityType.RUN)),
    K20("20 km", 20_000.0, setOf(ActivityType.RIDE)),
    K40("40 km", 40_000.0, setOf(ActivityType.RIDE)),
}
