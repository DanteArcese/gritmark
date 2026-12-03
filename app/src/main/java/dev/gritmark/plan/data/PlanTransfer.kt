package dev.gritmark.plan.data

import dev.gritmark.workout.data.PlannedRoutine
import dev.gritmark.workout.data.Routine
import dev.gritmark.workout.data.RoutineExerciseWithExercise
import dev.gritmark.workout.data.RoutineTransfer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Plan JSON (docs/PLAN_FORMAT.md). Forgiving in the same way as routine import. */
object PlanTransfer {
    data class SessionDraft(
        val week: Int?, val weekday: Int, val kind: SessionKind, val routine: String?, val title: String, val description: String, val workout: String? = null,
        /** "time" / "distance" on a run without a workout (#35). */
        val seconds: Double? = null, val meters: Double? = null,
    )
    data class PlanDraft(
        val name: String, val start: LocalDate, val weeks: Int, val notes: String, val sessions: List<SessionDraft>, val routines: List<PlannedRoutine>,
        val runWorkouts: List<dev.gritmark.activity.workout.RunWorkoutDef> = emptyList(),
    )
    data class Parsed(val plan: PlanDraft?, val problems: List<String>)

    private val json = Json { isLenient = true; ignoreUnknownKeys = true; allowTrailingComma = true }
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

    fun key(name: String) = name.lowercase().replace(Regex("[^a-z0-9]"), "")

    fun parse(text: String, today: LocalDate = LocalDate.now()): Parsed {
        val problems = mutableListOf<String>()
        val body = RoutineTransfer.extractJson(text) ?: return Parsed(null, listOf("No JSON found. Paste the plan file or the assistant's reply."))
        val root = runCatching { json.parseToJsonElement(body) }.getOrElse {
            return Parsed(null, listOf("That isn't valid JSON: ${it.message?.lineSequence()?.firstOrNull()}"))
        } as? JsonObject ?: return Parsed(null, listOf("A plan must be a JSON object."))
        val o = (root["plan"] as? JsonObject) ?: root

        val weeks = o.str("weeks")?.toDoubleOrNull()?.toInt()?.coerceIn(1, 104)
            ?: (o["weeks"] as? JsonObject)?.keys?.mapNotNull { it.toIntOrNull() }?.maxOrNull()
            ?: 12.also { problems += "No \"weeks\" given; using 12." }
        val start = o.str("start")?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
            ?: today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).also { problems += "No valid \"start\" date; starting next Monday ($it)." }

        val sessions = mutableListOf<SessionDraft>()
        fun session(el: JsonElement, forcedWeeks: List<Int?>?, where: String) {
            val s = el as? JsonObject ?: return
            val day = weekday(s.str("day") ?: s.str("weekday"))
            if (day == null) { problems += "$where: unknown day \"${s.str("day")}\"; skipped."; return }
            val routine = s.str("routine") ?: s.str("lift")
            val type = s.str("type")?.lowercase()
            val workout = s.str("workout") ?: s.str("runWorkout")
            val kind = when {
                type == "lift" || type == "strength" || routine != null -> SessionKind.LIFT
                type == "run" || s["run"] != null || workout != null -> SessionKind.RUN
                else -> SessionKind.OTHER
            }
            val title = s.str("title") ?: s.str("run") ?: s.str("name") ?: workout ?: ""
            val weekList = forcedWeeks ?: weeksOf(s, weeks, where, problems)
            val secs = s.str("time")?.let { t -> dev.gritmark.activity.workout.RunWorkoutTransfer.duration(t) ?: null.also { problems += "$where: couldn't read time \"$t\"." } }
            val meters = s.str("distance")?.let { t -> dev.gritmark.activity.workout.RunWorkoutTransfer.distance(t) ?: null.also { problems += "$where: couldn't read distance \"$t\"." } }
            val run = kind == SessionKind.RUN
            weekList.forEach { w -> sessions += SessionDraft(w, day, kind, routine, title, s.str("description") ?: s.str("notes") ?: "", workout.takeIf { run }, secs.takeIf { run }, meters.takeIf { run && secs == null }) }
        }
        (o["sessions"] as? JsonArray ?: o["schedule"] as? JsonArray)?.forEachIndexed { i, el -> session(el, null, "Session ${i + 1}") }
        // Also accept {"weeks": {"7": [ ... ]}} for week-specific sessions.
        (o["weeks"] as? JsonObject)?.forEach { (k, v) ->
            val w = k.toIntOrNull() ?: return@forEach
            (v as? JsonArray)?.forEachIndexed { i, el -> session(el, listOf(w), "Week $w, session ${i + 1}") }
        }
        if (sessions.isEmpty()) problems += "No sessions found."

        val routines = (o["routines"] as? JsonArray)?.let { RoutineTransfer.parse(it.toString()) }
        routines?.problems?.let { problems += it }
        sessions.filter { it.week != null && it.week > weeks }.forEach { problems += "A session is in week ${it.week}, after the plan's $weeks weeks." }
        val runs = (o["runWorkouts"] as? JsonArray)?.let { dev.gritmark.activity.workout.RunWorkoutTransfer.parse(it.toString()) }
        runs?.problems?.let { problems += it }
        val name = o.str("name")?.trim().orEmpty().ifBlank { "Training plan" }
        return Parsed(PlanDraft(name, start, weeks, o.str("notes").orEmpty(), sessions, routines?.routines.orEmpty(), runs?.workouts.orEmpty()), problems)
    }

    /** "week": 7 | "all" ; "weeks": [1,2,3] | "1-4" ; neither → every week. */
    private fun weeksOf(s: JsonObject, total: Int, where: String, problems: MutableList<String>): List<Int?> {
        s.str("week")?.let { w ->
            if (w.equals("all", true) || w.equals("every", true)) return listOf(null)
            return w.toDoubleOrNull()?.toInt()?.let { listOf(it) } ?: listOf<Int?>(null).also { problems += "$where: couldn't read week \"$w\"; using every week." }
        }
        when (val ws = s["weeks"]) {
            is JsonArray -> return ws.mapNotNull { (it as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() }.ifEmpty { listOf(null) }
            is JsonPrimitive -> Regex("^(\\d+)\\s*[-–]\\s*(\\d+)$").find(ws.content.trim())?.let { m ->
                return (m.groupValues[1].toInt()..m.groupValues[2].toInt().coerceAtMost(total)).toList()
            }
            else -> Unit
        }
        return listOf(null)
    }

    fun weekday(s: String?): Int? {
        val t = s?.trim()?.lowercase() ?: return null
        t.toIntOrNull()?.let { return it.takeIf { n -> n in 1..7 } }
        return DayOfWeek.entries.firstOrNull { it.name.lowercase().startsWith(t.take(3)) && t.length >= 2 }?.value
    }

    private val dayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    fun dayName(weekday: Int) = dayNames[(weekday - 1).coerceIn(0, 6)]

    fun export(
        plan: TrainingPlan, sessions: List<PlanSession>, routineNames: Map<Long, String>, routines: List<Pair<Routine, List<RoutineExerciseWithExercise>>>,
        runWorkouts: Map<Long, dev.gritmark.activity.workout.RunWorkoutDef> = emptyMap(),
        imperial: Boolean = false,
    ): String {
        val routineDoc = json.parseToJsonElement(RoutineTransfer.export(routines, imperial)) as JsonObject
        return pretty.encodeToString(JsonElement.serializer(), buildJsonObject {
            put("gritmark", "plan")
            put("version", 1)
            put("name", plan.name)
            put("start", plan.startDate.toString())
            put("weeks", plan.weeks)
            if (plan.notes.isNotBlank()) put("notes", plan.notes)
            put("sessions", buildJsonArray {
                sessions.forEach { s ->
                    add(buildJsonObject {
                        put("day", dayName(s.weekday))
                        if (s.week != null) put("week", s.week)
                        put("type", s.kind.name.lowercase())
                        s.routineId?.let { routineNames[it] }?.let { put("routine", it) }
                        s.runWorkoutId?.let { runWorkouts[it] }?.let { put("workout", it.name) }
                        if (s.title.isNotBlank() && s.title != s.routineId?.let { routineNames[it] }) put("title", s.title)
                        if (s.description.isNotBlank()) put("description", s.description)
                        s.targetSeconds?.let { put("time", dev.gritmark.activity.workout.fmtDuration(it)) }
                        s.targetMeters?.let { put("distance", "${if (it % 1.0 == 0.0) it.toLong().toString() else it.toString()} m") }
                    })
                }
            })
            routineDoc["routines"]?.let { put("routines", it) }
            val usedRuns = sessions.mapNotNull { it.runWorkoutId }.distinct().mapNotNull { runWorkouts[it] }
            if (usedRuns.isNotEmpty()) {
                val runDoc = json.parseToJsonElement(dev.gritmark.activity.workout.RunWorkoutTransfer.export(usedRuns, metric = true)) as JsonObject
                runDoc["workouts"]?.let { put("runWorkouts", it) }
            }
        })
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.content
}
