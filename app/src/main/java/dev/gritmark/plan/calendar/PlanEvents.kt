package dev.gritmark.plan.calendar

import dev.gritmark.plan.data.Completed
import dev.gritmark.plan.data.PlanMark
import dev.gritmark.plan.data.PlanSchedule
import dev.gritmark.plan.data.PlanSession
import dev.gritmark.plan.data.SessionKind
import dev.gritmark.plan.data.SessionStatus
import dev.gritmark.plan.data.TrainingPlan
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Start time (minutes after midnight) and length of a calendar event. */
@Serializable
data class CalendarSlot(val minute: Int, val durationMin: Int) {
    val time: LocalTime get() = LocalTime.of(minute / 60 % 24, minute % 60)
}

/**
 * Calendar sync settings (#31). Kept on the device only, outside the backup: [calendarId] means
 * nothing on another phone.
 */
@Serializable
data class CalendarPrefs(
    val enabled: Boolean = false,
    /** CalendarContract calendar id; -1 = none picked yet. */
    val calendarId: Long = -1,
    val lift: CalendarSlot = CalendarSlot(18 * 60, 60),
    val run: CalendarSlot = CalendarSlot(7 * 60, 30),
    val other: CalendarSlot = CalendarSlot(18 * 60, 45),
    /** Runs last as long as their run workout or pace plan when it says (else [run]'s length). */
    val runLengthFromWorkout: Boolean = true,
    /** Per-weekday start times: "LIFT-1" (Monday lifts) → minutes after midnight. */
    val overrides: Map<String, Int> = emptyMap(),
    /** Prefix sessions that are done with "✓ ". */
    val markDone: Boolean = true,
) {
    fun slot(kind: SessionKind) = when (kind) { SessionKind.LIFT -> lift; SessionKind.RUN -> run; SessionKind.OTHER -> other }
    fun withSlot(kind: SessionKind, s: CalendarSlot) = when (kind) { SessionKind.LIFT -> copy(lift = s); SessionKind.RUN -> copy(run = s); SessionKind.OTHER -> copy(other = s) }
    fun minuteFor(kind: SessionKind, weekday: Int) = overrides[overrideKey(kind, weekday)] ?: slot(kind).minute
    fun withOverride(kind: SessionKind, weekday: Int, minute: Int?) =
        copy(overrides = if (minute == null) overrides - overrideKey(kind, weekday) else overrides + (overrideKey(kind, weekday) to minute))
    /** True when a calendar is picked and sync is on. */
    val active get() = enabled && calendarId >= 0

    companion object {
        fun overrideKey(kind: SessionKind, weekday: Int) = "${kind.name}-$weekday"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun decode(s: String?): CalendarPrefs = s?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: CalendarPrefs()
        fun encode(p: CalendarPrefs) = json.encodeToString(serializer(), p)
    }
}

/** What a run workout adds to an event: its summary line and how long it takes, if known. */
data class RunInfo(val name: String, val summary: String, val seconds: Double?)

/** One calendar event for one planned session on one date. [key] identifies it across syncs. */
data class PlanEvent(
    val key: String,
    val sessionId: Long,
    val date: LocalDate,
    val title: String,
    val description: String,
    val start: LocalDateTime,
    val durationMin: Int,
    val uri: String,
) {
    val end: LocalDateTime get() = start.plusMinutes(durationMin.toLong())
    /** Changes whenever anything written to the calendar would change. */
    fun hash(calendarId: Long, zone: String): String =
        listOf(calendarId, zone, title, description, start, durationMin, uri).joinToString("\u0001").hashCode().toUInt().toString(16)
}

/** Pure rules turning the active plan into calendar events. */
object PlanEvents {
    const val SCHEME = "gritmark"
    const val DONE_PREFIX = "✓ "

    fun key(sessionId: Long, date: LocalDate) = "$sessionId@$date"
    fun link(sessionId: Long, date: LocalDate) = "$SCHEME://plan/session/$sessionId?date=$date"

    /** Session id from a link written by [link] (or null when it isn't one). */
    fun sessionIdFrom(uri: String?): Long? =
        uri?.let { Regex("^$SCHEME://plan/session/(\\d+)").find(it)?.groupValues?.get(1)?.toLongOrNull() }

    /** Key from a link written by [link], so events can be recognised without the mapping table. */
    fun keyFrom(uri: String?): String? {
        val id = sessionIdFrom(uri) ?: return null
        val date = Regex("[?&]date=(\\d{4}-\\d{2}-\\d{2})").find(uri!!)?.groupValues?.get(1) ?: return null
        return runCatching { key(id, LocalDate.parse(date)) }.getOrNull()
    }

    /** Every event description ends with this, followed by the rest of the link. */
    const val DESCRIPTION_MARK = "Open in Gritmark: $SCHEME://plan/session/"

    /**
     * Key from a Gritmark link anywhere in [text] (an event description). Calendar sync adapters,
     * Google's included, may not keep CUSTOM_APP_PACKAGE / CUSTOM_APP_URI, but they keep the
     * description, so this is how events are still recognised as Gritmark's.
     */
    fun keyIn(text: String?): String? {
        val m = Regex(Regex.escape(DESCRIPTION_MARK) + "(\\d+)\\?date=(\\d{4}-\\d{2}-\\d{2})").find(text ?: return null) ?: return null
        val id = m.groupValues[1].toLongOrNull() ?: return null
        return runCatching { key(id, LocalDate.parse(m.groupValues[2])) }.getOrNull()
    }

    /** Same wording as the week view: routine name, plus a week note such as "Deload". */
    fun title(s: PlanSession, routineName: String?, run: RunInfo?): String = when (s.kind) {
        SessionKind.LIFT -> (routineName ?: s.title.ifBlank { "Lift" }) +
            (if (s.title.isNotBlank() && routineName != null && s.title != routineName) " · ${s.title}" else "")
        SessionKind.RUN -> s.title.ifBlank { run?.name ?: "Run" }
        SessionKind.OTHER -> s.title.ifBlank { s.kind.title }
    }

    /**
     * Every event for [plan]: one per planned session per date, week-specific sessions replacing
     * the every-week ones as in the week view. Skipped sessions get no event; done ones are
     * prefixed when [CalendarPrefs.markDone].
     */
    fun generate(
        plan: TrainingPlan,
        sessions: List<PlanSession>,
        prefs: CalendarPrefs,
        today: LocalDate,
        marks: List<PlanMark> = emptyList(),
        completed: List<Completed> = emptyList(),
        routineNames: Map<Long, String> = emptyMap(),
        routineLines: Map<Long, List<String>> = emptyMap(),
        runs: Map<Long, RunInfo> = emptyMap(),
    ): List<PlanEvent> {
        val out = ArrayList<PlanEvent>()
        for (day in 0 until plan.weeks * 7L) {
            val date = plan.startDate.plusDays(day)
            val week = PlanSchedule.weekOf(plan, date) ?: continue
            val planned = PlanSchedule.sessionsOn(plan, sessions, date)
            if (planned.isEmpty()) continue
            // Several sessions of one kind on a day are laid out one after another.
            val nextFree = HashMap<SessionKind, LocalDateTime>()
            for ((s, status) in PlanSchedule.statuses(planned, date, today, completed, marks)) {
                if (status == SessionStatus.SKIPPED) continue
                val routine = s.routineId?.let { routineNames[it] }
                val run = s.runWorkoutId?.let { runs[it] }
                val title = title(s, routine, run)
                val duration = duration(s, prefs, run)
                val start = nextFree[s.kind] ?: date.atTime(LocalTime.of(prefs.minuteFor(s.kind, s.weekday) / 60 % 24, prefs.minuteFor(s.kind, s.weekday) % 60))
                nextFree[s.kind] = start.plusMinutes(duration.toLong())
                out += PlanEvent(
                    key = key(s.id, date), sessionId = s.id, date = date,
                    title = (if (prefs.markDone && status == SessionStatus.DONE) DONE_PREFIX else "") + title,
                    description = description(plan, week, s, s.routineId?.let { routineLines[it] }.orEmpty(), run, link(s.id, date)),
                    start = start, durationMin = duration, uri = link(s.id, date),
                )
            }
        }
        return out
    }

    fun duration(s: PlanSession, prefs: CalendarPrefs, run: RunInfo?): Int {
        val base = prefs.slot(s.kind).durationMin
        if (s.kind != SessionKind.RUN || !prefs.runLengthFromWorkout) return base
        val secs = (run?.seconds ?: s.targetSeconds)?.takeIf { it > 0 } ?: return base
        // Round up to 5 minutes.
        return (((secs / 60.0) + 4.999).toInt() / 5 * 5).coerceAtLeast(5)
    }

    fun description(plan: TrainingPlan, week: Int, s: PlanSession, routineLines: List<String>, run: RunInfo?, link: String): String = buildList {
        if (s.description.isNotBlank()) add(s.description.trim())
        if (routineLines.isNotEmpty()) add(routineLines.joinToString("\n"))
        if (run != null) add(listOf(run.name, run.summary).filter { it.isNotBlank() }.distinct().joinToString("\n"))
        add("Week $week of ${plan.weeks} · ${plan.name}")
        add("Open in Gritmark: $link")
    }.filter { it.isNotBlank() }.joinToString("\n\n")
}

/** Turns a run workout into what a calendar event needs. */
object RunInfos {
    /**
     * [resolved] is [def] with zone paces filled in (RunWorkoutRepository.prepare). A pace plan lasts
     * its goal time; other workouts last their timed steps plus distance steps at target pace, or
     * are unknown when a distance step has no pace.
     */
    fun of(def: dev.gritmark.activity.workout.RunWorkoutDef, resolved: dev.gritmark.activity.workout.RunWorkoutDef, units: dev.gritmark.core.units.UnitSystem): RunInfo {
        val seconds = def.plan?.plannedSeconds ?: run {
            val timed = dev.gritmark.activity.workout.StepEngine.flatten(dev.gritmark.activity.workout.StepEngine.forIndoor(resolved))
            if (timed.all { it.length.seconds != null }) timed.sumOf { it.length.seconds!! } else null
        }
        return RunInfo(def.name, dev.gritmark.activity.workout.WorkoutText.summary(def, units), seconds?.takeIf { it > 0 })
    }
}
