package dev.gritmark.activity.workout

import dev.gritmark.activity.goal.RunningMath
import dev.gritmark.workout.data.RoutineTransfer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

/** Run workout JSON (docs/RUN_WORKOUT_FORMAT.md), forgiving like routine import. */
object RunWorkoutTransfer {
    data class Parsed(val workouts: List<RunWorkoutDef>, val problems: List<String>)

    private val lenient = Json { isLenient = true; ignoreUnknownKeys = true; allowTrailingComma = true }
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }
    /** Internal storage format (snapshot on the activity / workout row). */
    val storage = Json { ignoreUnknownKeys = true; classDiscriminator = "kind" }

    fun parse(text: String): Parsed {
        val problems = mutableListOf<String>()
        val body = RoutineTransfer.extractJson(text) ?: return Parsed(emptyList(), listOf("No JSON found."))
        val root = runCatching { lenient.parseToJsonElement(body) }.getOrElse { return Parsed(emptyList(), listOf("That isn't valid JSON: ${it.message?.lineSequence()?.firstOrNull()}")) }
        val list = when (root) {
            is JsonArray -> root
            is JsonObject -> (root["workouts"] as? JsonArray) ?: listOf(root)
            else -> emptyList()
        }
        val out = list.mapIndexedNotNull { i, el ->
            val o = el as? JsonObject ?: return@mapIndexedNotNull null
            val name = o.str("name")?.trim().orEmpty().ifBlank { "Workout ${i + 1}" }
            if (o["goal"] != null || o["splits"] is JsonArray) return@mapIndexedNotNull plan(o, name, problems)
            val steps = (o["steps"] as? JsonArray).orEmpty().mapIndexedNotNull { j, s -> step(s, "$name, step ${j + 1}", problems) }
            if (steps.isEmpty()) { problems += "\"$name\" has no usable steps."; null }
            else RunWorkoutDef(name, steps, o.str("notes").orEmpty(), autoFinish = o.bool("autoFinish"))
        }
        if (out.isEmpty() && problems.isEmpty()) problems += "No workouts found."
        return Parsed(out, problems)
    }

    /**
     * A pace plan (#26): `"goal": {"distance": "5 km", "time": "24:45", "strategy": "even" | "negative"}`
     * and/or `"splits": ["8:05", "8:00", …]`, with `"splitUnit": "km" | "mi"` (default km).
     * Given splits win; the goal's distance (if any) sets where the last, partial split ends.
     */
    private fun plan(o: JsonObject, name: String, problems: MutableList<String>): RunWorkoutDef? {
        val goal = o["goal"] as? JsonObject
        val unitText = (o.str("splitUnit") ?: goal?.str("splitUnit") ?: "km").lowercase()
        val splitM = if (unitText.startsWith("mi")) 1609.344 else 1000.0
        val distance = goal?.str("distance")?.let(::raceDistance)
        if (goal?.str("distance") != null && distance == null) problems += "\"$name\": couldn't read distance \"${goal.str("distance")}\"."
        val splits = (o["splits"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.let(::duration) }
        val strategy = goal?.str("strategy")?.lowercase()?.let { if (it.startsWith("neg")) PacePlans.NEGATIVE else PacePlans.EVEN } ?: PacePlans.EVEN
        val p = when {
            !splits.isNullOrEmpty() -> PacePlans.custom(splits, splitM, distance).let { if (goal?.str("strategy") != null) it.copy(strategy = strategy) else it }
            distance != null -> {
                val time = goal.str("time")?.let(::duration)
                if (time == null) { problems += "\"$name\": the goal needs a time like \"24:45\"; skipped."; return null }
                PacePlans.generate(distance, time, splitM, strategy, goal.str("step")?.let(::duration) ?: 5.0)
            }
            else -> { problems += "\"$name\": a pace plan needs a goal distance and time, or splits; skipped."; return null }
        }
        return PacePlans.toDef(name, p, o.str("notes").orEmpty()).copy(autoFinish = o.bool("autoFinish"))
    }

    /** Race distances by name too: "5K", "10 km", "half", "marathon", "1 mi". */
    fun raceDistance(s: String): Double? = when (s.trim().lowercase().replace(Regex("[^a-z0-9.]"), "")) {
        "half", "halfmarathon", "hm" -> 21097.5
        "marathon", "full" -> 42195.0
        "mile" -> 1609.344
        else -> distance(s)
    }

    private fun step(el: JsonElement, where: String, problems: MutableList<String>): RunStep? {
        val o = el as? JsonObject ?: return null
        val times = (o.str("repeat") ?: o.str("times") ?: o.str("reps"))?.toDoubleOrNull()?.toInt()
        if (times != null && o["steps"] is JsonArray) {
            val inner = (o["steps"] as JsonArray).mapIndexedNotNull { k, s -> single(s as? JsonObject ?: return@mapIndexedNotNull null, "$where.${k + 1}", problems) }
            return if (inner.isEmpty()) null.also { problems += "$where: repeat has no steps." } else RunStep.Repeat(times.coerceIn(1, 50), inner)
        }
        return single(o, where, problems)
    }

    private fun single(o: JsonObject, where: String, problems: MutableList<String>): RunStep.Single? {
        val type = when (o.str("type")?.lowercase()?.replace(Regex("[^a-z]"), "")) {
            "warmup", "warm" -> StepType.WARMUP
            "run", "steady" -> StepType.RUN
            "work", "interval", "rep", "tempo", "fast", "active" -> StepType.WORK
            "recovery", "recover", "rest", "jog", "easy", "walk" -> StepType.RECOVERY
            "cooldown", "cool" -> StepType.COOLDOWN
            null, "" -> StepType.WORK
            else -> StepType.WORK.also { problems += "$where: unknown type \"${o.str("type")}\"; using work." }
        }
        val seconds = (o.str("time") ?: o.str("duration"))?.let(::duration)
        val meters = o.str("distance")?.let(::distance)
        if (seconds == null && meters == null) { problems += "$where: needs a \"time\" or \"distance\"; skipped."; return null }
        val pace = o.str("pace")?.let { p -> pace(p).also { if (it == null) problems += "$where: couldn't read pace \"$p\"." } }
        return RunStep.Single(type, if (seconds != null) StepLength(seconds = seconds) else StepLength(meters = meters), pace, o.str("note") ?: o.str("description") ?: "")
    }

    /** "10:00", "90 s", "12 min", "1:30:00", 90 → seconds. */
    fun duration(s: String): Double? {
        val t = s.trim().lowercase()
        t.toDoubleOrNull()?.let { return it }
        Regex("^(\\d+(?:\\.\\d+)?)\\s*(s|sec|secs|second|seconds)$").matchEntire(t)?.let { return it.groupValues[1].toDouble() }
        Regex("^(\\d+(?:\\.\\d+)?)\\s*(m|min|mins|minute|minutes)$").matchEntire(t)?.let { return it.groupValues[1].toDouble() * 60 }
        return RunningMath.parseTime(t)?.let { if (t.contains(":")) it.toDouble() else null }
    }

    /** "400 m", "400m", "1 mi", "1.5 km", 400 → meters. */
    fun distance(s: String): Double? {
        val t = s.trim().lowercase()
        t.toDoubleOrNull()?.let { return it }
        val m = Regex("^(\\d+(?:\\.\\d+)?)\\s*(m|meters|metres|km|k|mi|mile|miles)$").matchEntire(t) ?: return null
        val n = m.groupValues[1].toDouble()
        return when (m.groupValues[2]) { "km", "k" -> n * 1000; "mi", "mile", "miles" -> n * 1609.344; else -> n }
    }

    /**
     * "easy" | "5:00/km" | "8:00-8:30 /mi" | "8:15/mi" (±5 s) | "1:40-1:45 /400m" → sec/km.
     * One-sided (#35): "slower than 11:30 /mi", "max 11:30 /mi", "≥ 11:30/mi", "easy or slower";
     * "faster than 7:00 /mi", "min 7:00/mi", "≤ 7:00/mi", "tempo or faster".
     */
    fun pace(s: String): PaceTarget? {
        val raw = s.trim().lowercase()
        val slower = Regex("^(slower than|no faster than|not faster than|at least|max|>=|≥)\\s*(.+)$|^(.+?)\\s*(or slower|and slower|\\+)$")
        val faster = Regex("^(faster than|under|min|<=|≤)\\s*(.+)$|^(.+?)\\s*(or faster|and faster)$")
        slower.matchEntire(raw)?.let { m -> return oneSided(m.groupValues[2].ifEmpty { m.groupValues[3] }, PaceLimit.SLOWER) }
        faster.matchEntire(raw)?.let { m -> return oneSided(m.groupValues[2].ifEmpty { m.groupValues[3] }, PaceLimit.FASTER) }
        return twoSided(raw)
    }

    private fun oneSided(rest: String, limit: PaceLimit): PaceTarget? {
        val p = twoSided(rest.trim()) ?: return null
        if (p.zone != null) return p.copy(limit = limit)
        // A single time is the limit itself (no ±5 s); a range keeps the end that matters.
        val single = Regex("(\\d+):(\\d{2})").findAll(rest.substringBefore("/").substringBefore("per")).count() == 1
        val tol = if (single) ((p.slow ?: 0.0) - (p.fast ?: 0.0)) / 2 else 0.0
        return when (limit) {
            PaceLimit.SLOWER -> PaceTarget(fast = (p.fast ?: return null) + tol, limit = limit)
            PaceLimit.FASTER -> PaceTarget(slow = (p.slow ?: return null) - tol, limit = limit)
        }
    }

    private fun twoSided(t: String): PaceTarget? {
        if (t in setOf("easy", "tempo", "interval", "repetition", "threshold", "rep")) {
            return PaceTarget(zone = when (t) { "threshold" -> "tempo"; "rep" -> "repetition"; else -> t })
        }
        // What the times are per: "/km" (default), "/mi", or a distance such as "/400m" or "per 1.5 km".
        val per = Regex("(?:/|per)\\s*(\\d+(?:\\.\\d+)?)?\\s*(km|k|mi|mile|m)\\b").find(t)
        val perMeters = per?.let { m ->
            val n = m.groupValues[1].toDoubleOrNull() ?: 1.0
            when (m.groupValues[2]) { "mi", "mile" -> n * 1609.344; "m" -> n; else -> n * 1000 }
        } ?: if (t.contains("mi")) 1609.344 else 1000.0
        val times = Regex("(\\d+):(\\d{2})").findAll(t.substringBefore("/").substringBefore("per")).map { it.groupValues[1].toDouble() * 60 + it.groupValues[2].toDouble() }.toList()
        if (times.isEmpty()) return null
        val k = 1000.0 / perMeters
        val a = times.min() * k; val b = times.max() * k
        val tol = 5 * minOf(k, 1.0) // ±5 s per km or mile
        return if (times.size == 1) PaceTarget(a - tol, a + tol) else PaceTarget(a, b)
    }

    fun export(defs: List<RunWorkoutDef>, metric: Boolean): String = pretty.encodeToString(JsonElement.serializer(), buildJsonObject {
        put("gritmark", "run-workouts"); put("version", 1)
        put("workouts", buildJsonArray {
            defs.forEach { d ->
                add(buildJsonObject {
                    put("name", d.name)
                    if (d.notes.isNotBlank()) put("notes", d.notes)
                    d.autoFinish?.let { put("autoFinish", it) }
                    val p = d.plan
                    if (p != null) {
                        put("goal", buildJsonObject {
                            put("distance", "${trim(Math.round(p.distanceM * 10) / 10.0)} m"); put("time", fmtClock(p.goalSeconds)); put("strategy", p.strategy)
                        })
                        put("splitUnit", if (p.splitM > 1500) "mi" else "km")
                        put("splits", buildJsonArray { p.splitSeconds.forEach { add(JsonPrimitive(fmtClock(it))) } })
                    } else put("steps", buildJsonArray {
                        d.steps.forEach { s ->
                            when (s) {
                                is RunStep.Single -> add(single(s, metric))
                                is RunStep.Repeat -> add(buildJsonObject { put("repeat", s.times); put("steps", buildJsonArray { s.steps.forEach { add(single(it, metric)) } }) })
                            }
                        }
                    })
                })
            }
        })
    })

    private fun single(s: RunStep.Single, metric: Boolean) = buildJsonObject {
        put("type", s.type.name.lowercase())
        s.length.seconds?.let { put("time", fmtClock(it)) }
        s.length.meters?.let { put("distance", "${trim(it)} m") }
        s.pace?.let { p -> put("pace", p.zone?.let { z -> when (p.limit) { PaceLimit.SLOWER -> "$z or slower"; PaceLimit.FASTER -> "$z or faster"; null -> z } } ?: paceText(p, metric)) }
        if (s.note.isNotBlank()) put("note", s.note)
    }

    fun paceText(p: PaceTarget, metric: Boolean): String {
        val k = if (metric) 1.0 else 1.609344
        val unit = if (metric) "/km" else "/mi"
        val (fast, slow) = p.bounds ?: return ""
        if (slow == null) return "slower than ${fmtClock(fast!! * k)} $unit"
        if (fast == null) return "faster than ${fmtClock(slow * k)} $unit"
        val a = fast * k; val b = slow * k
        return if (kotlin.math.abs(a - b) < 1) "${fmtClock(a)} $unit" else "${fmtClock(a)}-${fmtClock(b)} $unit"
    }

    private fun fmtClock(s: Double) = (Math.round(s)).let { String.format(Locale.US, "%d:%02d", it / 60, it % 60) }
    private fun trim(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else d.toString()
    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.content
    private fun JsonObject.bool(k: String): Boolean? = str(k)?.lowercase()?.let { when (it) { "true", "yes", "on" -> true; "false", "no", "off" -> false; else -> null } }
}
