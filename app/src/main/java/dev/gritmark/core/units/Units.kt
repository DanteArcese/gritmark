package dev.gritmark.core.units

import java.util.Locale
import kotlin.math.roundToInt

enum class UnitSystem { METRIC, IMPERIAL }

/** Conversion constants. Everything is stored in SI units; convert only at the UI edge. */
object Units {
    const val LB_PER_KG = 2.2046226218
    const val METERS_PER_MILE = 1609.344
    const val METERS_PER_KM = 1000.0
    const val FEET_PER_METER = 3.280839895
    const val GRAMS_PER_OUNCE = 28.349523125

    fun kgToLb(kg: Double) = kg * LB_PER_KG
    fun lbToKg(lb: Double) = lb / LB_PER_KG
    fun metersToMiles(m: Double) = m / METERS_PER_MILE
    fun metersToKm(m: Double) = m / METERS_PER_KM
    fun metersToFeet(m: Double) = m * FEET_PER_METER
    fun gramsToOunces(g: Double) = g / GRAMS_PER_OUNCE
    fun ouncesToGrams(oz: Double) = oz * GRAMS_PER_OUNCE

    /** Weight in the user's unit → kg. */
    fun weightToKg(value: Double, system: UnitSystem) =
        if (system == UnitSystem.METRIC) value else lbToKg(value)

    /** kg → weight in the user's unit. */
    fun weightFromKg(kg: Double, system: UnitSystem) =
        if (system == UnitSystem.METRIC) kg else kgToLb(kg)

    fun weightUnit(system: UnitSystem) = if (system == UnitSystem.METRIC) "kg" else "lb"
    /** Body measurements and height: cm or inches. */
    fun bodyLengthUnit(system: UnitSystem) = if (system == UnitSystem.METRIC) "cm" else "in"
    fun bodyLengthFromMeters(m: Double, system: UnitSystem) = if (system == UnitSystem.METRIC) m * 100 else m / 0.0254
    fun bodyLengthToMeters(v: Double, system: UnitSystem) = if (system == UnitSystem.METRIC) v / 100 else v * 0.0254
    fun distanceUnit(system: UnitSystem) = if (system == UnitSystem.METRIC) "km" else "mi"
    fun elevationUnit(system: UnitSystem) = if (system == UnitSystem.METRIC) "m" else "ft"
    fun speedUnit(system: UnitSystem) = if (system == UnitSystem.METRIC) "km/h" else "mph"
    fun paceUnit(system: UnitSystem) = if (system == UnitSystem.METRIC) "/km" else "/mi"

    /** Meters in one display distance unit (km or mile). */
    fun metersPerDistanceUnit(system: UnitSystem) =
        if (system == UnitSystem.METRIC) METERS_PER_KM else METERS_PER_MILE

    fun distanceFromMeters(m: Double, system: UnitSystem) = m / metersPerDistanceUnit(system)

    fun elevationFromMeters(m: Double, system: UnitSystem) =
        if (system == UnitSystem.METRIC) m else metersToFeet(m)

    fun speedFromMps(mps: Double, system: UnitSystem) =
        mps * 3600.0 / metersPerDistanceUnit(system)

    /** Seconds per display distance unit, or null when not moving. */
    fun paceSecondsPerUnit(mps: Double, system: UnitSystem): Double? =
        if (mps <= 0.05) null else metersPerDistanceUnit(system) / mps
}

object Format {
    /** One decimal, dropping a trailing ".0" (e.g. 100 → "100", 102.5 → "102.5"). */
    fun number(v: Double, decimals: Int = 1): String {
        val s = String.format(Locale.US, "%.${decimals}f", v)
        return if (decimals > 0) s.trimEnd('0').trimEnd('.') else s
    }

    fun weight(kg: Double, system: UnitSystem) =
        "${number(Units.weightFromKg(kg, system))} ${Units.weightUnit(system)}"

    fun distance(m: Double, system: UnitSystem) =
        "${String.format(Locale.US, "%.2f", Units.distanceFromMeters(m, system))} ${Units.distanceUnit(system)}"

    fun bodyLength(m: Double, system: UnitSystem) =
        "${number(Units.bodyLengthFromMeters(m, system))} ${Units.bodyLengthUnit(system)}"

    fun elevation(m: Double, system: UnitSystem) =
        "${Units.elevationFromMeters(m, system).roundToInt()} ${Units.elevationUnit(system)}"

    fun speed(mps: Double, system: UnitSystem) =
        "${String.format(Locale.US, "%.1f", Units.speedFromMps(mps, system))} ${Units.speedUnit(system)}"

    fun pace(mps: Double, system: UnitSystem): String {
        val s = Units.paceSecondsPerUnit(mps, system) ?: return "--:-- ${Units.paceUnit(system)}"
        return "${clock(s.roundToInt().toLong())} ${Units.paceUnit(system)}"
    }

    /** 75 → "1:15", 3725 → "1:02:05". */
    fun clock(totalSeconds: Long): String {
        val t = totalSeconds.coerceAtLeast(0)
        val h = t / 3600
        val m = (t % 3600) / 60
        val s = t % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }
}
