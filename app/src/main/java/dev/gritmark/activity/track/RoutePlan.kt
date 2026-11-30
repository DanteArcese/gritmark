package dev.gritmark.activity.track

/** Pure helpers for planned routes: a list of (lat, lon) points joined by straight lines. */
object RoutePlan {
    fun distance(points: List<Pair<Double, Double>>): Double =
        points.zipWithNext().sumOf { (a, b) -> GpsMath.distance(a.first, a.second, b.first, b.second) }

    /** Adds a final leg back to the start. */
    fun closeLoop(points: List<Pair<Double, Double>>) = if (points.size < 2 || points.first() == points.last()) points else points + points.first()

    /** Retraces the route back to the start. */
    fun outAndBack(points: List<Pair<Double, Double>>) = if (points.size < 2) points else points + points.dropLast(1).reversed()

    fun encode(points: List<Pair<Double, Double>>) =
        points.joinToString(";") { (la, lo) -> "%.6f,%.6f".format(java.util.Locale.US, la, lo) }

    fun decode(s: String): List<Pair<Double, Double>> = s.split(";").mapNotNull { p ->
        val (a, b) = p.split(",").takeIf { it.size == 2 } ?: return@mapNotNull null
        val la = a.toDoubleOrNull(); val lo = b.toDoubleOrNull()
        if (la == null || lo == null) null else la to lo
    }

    /** Remaining distance along the plan from the point on it closest to [lat]/[lon]. */
    fun remaining(points: List<Pair<Double, Double>>, lat: Double, lon: Double): Double {
        if (points.size < 2) return 0.0
        val nearest = points.indices.minBy { GpsMath.distance(points[it].first, points[it].second, lat, lon) }
        return distance(points.drop(nearest))
    }

    /** Keeps every point of short tracks; thins long GPX tracks to at most [max] points. */
    fun simplify(points: List<Pair<Double, Double>>, max: Int = 2000): List<Pair<Double, Double>> {
        if (points.size <= max) return points
        val step = points.size.toDouble() / max
        return (0 until max).map { points[(it * step).toInt()] } + points.last()
    }
}

/** Reads track points, route points or waypoints (in that order of preference) from a GPX file. */
object GpxReader {
    data class Result(val name: String?, val points: List<Pair<Double, Double>>)

    fun read(xml: String): Result {
        val name = Regex("<name>\\s*(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?\\s*</name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
        fun pts(tag: String) = Regex("<$tag\\b([^>]*)>").findAll(xml).mapNotNull { m ->
            val attrs = m.groupValues[1]
            val lat = Regex("lat\\s*=\\s*[\"']([-0-9.eE+]+)[\"']").find(attrs)?.groupValues?.get(1)?.toDoubleOrNull()
            val lon = Regex("lon\\s*=\\s*[\"']([-0-9.eE+]+)[\"']").find(attrs)?.groupValues?.get(1)?.toDoubleOrNull()
            if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) lat to lon else null
        }.toList()
        val points = pts("trkpt").ifEmpty { pts("rtept") }.ifEmpty { pts("wpt") }
        return Result(name?.let { unescape(it) }, points)
    }

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}
