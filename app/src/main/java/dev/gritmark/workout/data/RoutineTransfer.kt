package dev.gritmark.workout.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A routine as written in an import file (see docs/ROUTINE_FORMAT.md). */
data class PlannedRoutine(val name: String, val notes: String, val exercises: List<PlannedExercise>)

data class PlannedExercise(
    val name: String,
    val sets: Int,
    val repsMin: Int,
    val repsMax: Int,
    val restSeconds: Int,
    val muscle: String?,
    val equipment: String?,
)

data class ParseResult(val routines: List<PlannedRoutine>, val problems: List<String>)

/**
 * Reads and writes routines as JSON. Parsing is deliberately forgiving because files are often
 * written by hand or by an AI assistant: it accepts a bare list, a single routine, code fences,
 * reps as 8 / "8" / "6-8" / "6–8", and rest as 90 / "90s" / "1:30" / "2 min".
 */
object RoutineTransfer {
    private val json = Json { isLenient = true; ignoreUnknownKeys = true; allowTrailingComma = true }
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

    fun parse(text: String): ParseResult {
        val problems = mutableListOf<String>()
        val body = extractJson(text) ?: return ParseResult(emptyList(), listOf("No JSON found. Paste the routine file or the assistant's reply."))
        val root = runCatching { json.parseToJsonElement(body) }.getOrElse {
            return ParseResult(emptyList(), listOf("That isn't valid JSON: ${it.message?.lineSequence()?.firstOrNull()}"))
        }
        val list: List<JsonElement> = when (root) {
            is JsonArray -> root
            is JsonObject -> (root["routines"] as? JsonArray) ?: listOf(root)
            else -> emptyList()
        }
        val routines = list.mapIndexedNotNull { i, el ->
            val o = el as? JsonObject ?: return@mapIndexedNotNull null.also { problems += "Routine ${i + 1} isn't an object; skipped." }
            val name = o.str("name")?.trim().orEmpty().ifBlank { "Routine ${i + 1}" }
            val exercises = (o["exercises"] as? JsonArray).orEmpty().mapIndexedNotNull { j, ex -> exercise(ex, "$name, exercise ${j + 1}", problems) }
            if (exercises.isEmpty()) problems += "\"$name\" has no exercises."
            PlannedRoutine(name, o.str("notes").orEmpty(), exercises)
        }
        if (routines.isEmpty() && problems.isEmpty()) problems += "No routines found."
        return ParseResult(routines, problems)
    }

    private fun exercise(el: JsonElement, where: String, problems: MutableList<String>): PlannedExercise? {
        val o = when (el) {
            is JsonObject -> el
            is JsonPrimitive -> JsonObject(mapOf("name" to el)) // just a name
            else -> return null
        }
        val name = o.str("name")?.trim().orEmpty()
        if (name.isBlank()) { problems += "$where has no name; skipped."; return null }
        val (min, max) = reps(o.str("reps")) ?: (8 to 12).also { if (o["reps"] != null) problems += "$where: couldn't read reps \"${o.str("reps")}\", using 8–12." }
        return PlannedExercise(
            name = name,
            sets = o.str("sets")?.toDoubleOrNull()?.toInt()?.coerceIn(1, 20) ?: 3,
            repsMin = min, repsMax = max,
            restSeconds = rest(o.str("rest") ?: o.str("restSeconds")) ?: 90,
            muscle = o.str("muscle")?.let(::canonicalMuscle),
            equipment = o.str("equipment")?.let(::canonicalEquipment),
        )
    }

    internal fun reps(s: String?): Pair<Int, Int>? {
        if (s == null) return 8 to 12
        val nums = Regex("\\d+").findAll(s).map { it.value.toInt() }.toList()
        return when (nums.size) {
            0 -> null
            1 -> nums[0].coerceIn(1, 100).let { it to it }
            else -> nums[0].coerceIn(1, 100) to nums[1].coerceIn(nums[0].coerceIn(1, 100), 100)
        }
    }

    internal fun rest(s: String?): Int? {
        if (s == null) return null
        val t = s.trim().lowercase()
        Regex("^(\\d+):(\\d{1,2})$").matchEntire(t)?.let { return (it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt()).coerceIn(0, 900) }
        val n = Regex("\\d+(\\.\\d+)?").find(t)?.value?.toDouble() ?: return null
        val secs = if (t.contains("min") || (t.endsWith("m") && !t.endsWith("ms"))) n * 60 else n
        return secs.toInt().coerceIn(0, 900)
    }

    /** Pulls the JSON out of pasted text (handles ``` fences and prose around it). */
    internal fun extractJson(text: String): String? {
        val fenced = Regex("```(?:json)?\\s*([\\s\\S]*?)```").find(text)?.groupValues?.get(1)
        val src = (fenced ?: text).trim()
        val start = src.indexOfFirst { it == '{' || it == '[' }.takeIf { it >= 0 } ?: return null
        val end = maxOf(src.lastIndexOf('}'), src.lastIndexOf(']'))
        return if (end > start) src.substring(start, end + 1) else src.substring(start) // truncated: let the parser say so
    }

    fun export(routines: List<Pair<Routine, List<RoutineExerciseWithExercise>>>): String = pretty.encodeToString(
        JsonElement.serializer(),
        buildJsonObject {
            put("gritmark", "routines")
            put("version", 1)
            put("routines", buildJsonArray {
                routines.forEach { (r, items) ->
                    add(buildJsonObject {
                        put("name", r.name)
                        if (r.notes.isNotBlank()) put("notes", r.notes)
                        put("exercises", buildJsonArray {
                            items.sortedBy { it.item.sortOrder }.forEach { (i, e) ->
                                add(buildJsonObject {
                                    put("name", e.name)
                                    put("sets", i.targetSets)
                                    put("reps", if (i.targetRepsMin == i.targetRepsMax) "${i.targetRepsMin}" else "${i.targetRepsMin}-${i.targetRepsMax}")
                                    put("rest", i.restSeconds)
                                    put("muscle", e.primaryMuscle)
                                    put("equipment", e.equipment)
                                })
                            }
                        })
                    })
                }
            })
        },
    )

    private fun canonicalMuscle(s: String) = Muscles.ALL.firstOrNull { it.equals(s.trim(), true) } ?: s.trim().replaceFirstChar { it.uppercase() }
    private fun canonicalEquipment(s: String) = Equipment.ALL.firstOrNull { it.equals(s.trim(), true) } ?: "Other"
    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.content
}

/** Finds library exercises by name the way a person would ("barbell bench press" = "Bench Press"). */
object ExerciseMatcher {
    private val equipmentWords = setOf("barbell", "dumbbell", "db", "bb", "machine", "cable", "kettlebell", "kb", "band", "bodyweight", "bw")

    fun normalize(s: String) = s.lowercase()
        .replace("-", " ").replace(Regex("[^a-z0-9 ]"), "")
        .replace(Regex("\\bups\\b"), "up").replace(Regex("(\\w{3,})s\\b"), "$1") // plurals: "pull ups", "dips", "squats"
        .split(" ").filter { it.isNotBlank() }.joinToString(" ")

    private fun core(s: String) = normalize(s).split(" ").filter { it !in equipmentWords }.joinToString(" ")

    fun match(name: String, equipment: String?, library: List<Exercise>): Exercise? {
        val n = normalize(name)
        library.firstOrNull { normalize(it.name) == n }?.let { return it }
        val c = core(name)
        if (c.isBlank()) return null
        val candidates = library.filter { core(it.name) == c }
        if (candidates.isEmpty()) return null
        // "Dumbbell bench press" → prefer the Dumbbell variant if the library has one.
        val wantEquip = equipment ?: normalize(name).split(" ").firstNotNullOfOrNull { w ->
            when (w) { "barbell", "bb" -> "Barbell"; "dumbbell", "db" -> "Dumbbell"; "cable" -> "Cable"; "machine" -> "Machine"; "kettlebell", "kb" -> "Kettlebell"; else -> null }
        }
        return candidates.firstOrNull { it.equipment == wantEquip } ?: candidates.first()
    }
}
