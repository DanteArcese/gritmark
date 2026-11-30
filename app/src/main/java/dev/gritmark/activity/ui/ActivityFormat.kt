package dev.gritmark.activity.ui

import dev.gritmark.activity.track.ActivityType
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem

/** Pace for foot activities, speed for rides. */
fun paceOrSpeed(type: ActivityType, mps: Double, u: UnitSystem) =
    if (type.showsPace) Format.pace(mps, u) else Format.speed(mps, u)

fun paceOrSpeedLabel(type: ActivityType) = if (type.showsPace) "Pace" else "Speed"
