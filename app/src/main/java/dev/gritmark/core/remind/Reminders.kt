package dev.gritmark.core.remind

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale

/** One reminder: on/off, which weekdays (1 = Mon … 7 = Sun) and the time as minutes after midnight. */
@Serializable
data class Reminder(val enabled: Boolean = false, val days: Set<Int> = (1..7).toSet(), val minute: Int) {
    val time: LocalTime get() = LocalTime.of(minute / 60, minute % 60)
}

/** All reminders. Every one is off until the user turns it on. */
@Serializable
data class Reminders(
    val training: Reminder = Reminder(days = setOf(1, 3, 5), minute = 7 * 60 + 30),
    /** Evening nudge if the day's session wasn't logged; uses the training days (or the plan). */
    val missed: Reminder = Reminder(minute = 20 * 60),
    val weighIn: Reminder = Reminder(minute = 7 * 60),
    val food: Reminder = Reminder(minute = 20 * 60),
    /** Remind if fewer than this many diary entries were logged that day. */
    val foodMinEntries: Int = 2,
    val streak: Reminder = Reminder(minute = 18 * 60),
) {
    fun of(t: ReminderType) = when (t) {
        ReminderType.TRAINING -> training
        ReminderType.MISSED -> missed.copy(days = training.days)
        ReminderType.WEIGH_IN -> weighIn
        ReminderType.FOOD -> food
        ReminderType.STREAK -> streak
    }

    fun with(t: ReminderType, r: Reminder) = when (t) {
        ReminderType.TRAINING -> copy(training = r)
        ReminderType.MISSED -> copy(missed = r)
        ReminderType.WEIGH_IN -> copy(weighIn = r)
        ReminderType.FOOD -> copy(food = r)
        ReminderType.STREAK -> copy(streak = r)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun decode(s: String?): Reminders = s?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: Reminders()
        fun encode(r: Reminders) = json.encodeToString(serializer(), r)
    }
}

enum class ReminderType(val channel: String, val channelName: String, val description: String, val notificationId: Int) {
    TRAINING("remind_training", "Training reminders", "Today's planned session or a nudge to train", 3101),
    MISSED("remind_missed", "Missed-session nudge", "Evening reminder when the day's session isn't logged", 3102),
    WEIGH_IN("remind_weigh_in", "Weigh-in reminders", "Reminder to log your body weight", 3103),
    FOOD("remind_food", "Food log reminders", "Reminder when little food is logged", 3104),
    STREAK("remind_streak", "Weekly goal at risk", "When your weekly session goal is slipping", 3105),
}

/** What a reminder notification, launcher shortcut or widget button opens. */
enum class ReminderLink {
    TODAY, TRAIN, PLAN_SESSION, EAT, WEIGH_IN, LOG_FOOD, START_RUN, START_WORKOUT,
    /** A calendar event's link to a session on another day: opens that plan week. */
    PLAN_DAY,
}

data class ReminderMessage(val title: String, val text: String, val link: ReminderLink, val sessionId: Long? = null)

/** Pure timing and wording rules for reminders. */
object ReminderMath {
    /** The next time [r] should fire strictly after [now], or null if it's off or has no days. */
    fun next(r: Reminder, now: ZonedDateTime): ZonedDateTime? {
        if (!r.enabled || r.days.isEmpty()) return null
        for (d in 0..7) {
            val day = now.toLocalDate().plusDays(d.toLong())
            if (day.dayOfWeek.value !in r.days) continue
            val at = day.atTime(r.time).atZone(now.zone)
            if (at.isAfter(now)) return at
        }
        return null
    }

    /**
     * Weekly goal check. [done] sessions so far this week (Mon–Sun), [trainedToday] whether one is
     * already logged today. Returns a message only when the goal is still reachable but needs a
     * session on every remaining day (once it's out of reach, it stays quiet).
     */
    fun streak(goal: Int, done: Int, trainedToday: Boolean, today: LocalDate): ReminderMessage? {
        if (goal <= 0 || done >= goal) return null
        val daysLeft = DayOfWeek.SUNDAY.value - today.dayOfWeek.value + 1 // including today
        val available = if (trainedToday) daysLeft - 1 else daysLeft
        val needed = goal - done
        if (available <= 0 || needed != available) return null
        val left = if (daysLeft == 1) "today is the last day" else "$daysLeft days left"
        return ReminderMessage(
            "Weekly goal at risk",
            "$done of $goal sessions this week; $left. ${if (needed == 1) "One more" else "$needed more"} keeps it.",
            ReminderLink.TRAIN,
        )
    }

    fun clock(minute: Int, is24h: Boolean): String {
        val h = minute / 60; val m = minute % 60
        return if (is24h) String.format(Locale.US, "%02d:%02d", h, m)
        else String.format(Locale.US, "%d:%02d %s", (h + 11) % 12 + 1, m, if (h < 12) "AM" else "PM")
    }
}
