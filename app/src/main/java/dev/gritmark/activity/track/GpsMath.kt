package dev.gritmark.activity.track

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object GpsMath {
    private const val EARTH_RADIUS_M = 6_371_008.8

    /** Great-circle distance in meters (haversine). */
    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        val dp = p2 - p1; val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2).pow(2) + cos(p1) * cos(p2) * sin(dl / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}

enum class ActivityType(val title: String, val showsPace: Boolean, val maxSpeedMps: Double, val autoPauseBelowMps: Double) {
    RUN("Run", true, 12.0, 0.6),
    RIDE("Ride", false, 30.0, 1.2),
    WALK("Walk", true, 4.0, 0.3),
    HIKE("Hike", true, 4.0, 0.25),
}

/** One fix from the location provider. */
data class GpsSample(
    val time: Long,
    val lat: Double,
    val lon: Double,
    val altitude: Double?,
    val accuracy: Double,
    val speed: Double?,
)
