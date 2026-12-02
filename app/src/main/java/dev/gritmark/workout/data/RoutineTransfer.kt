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
    /** Per-set targets (v2); empty = sets × repsMin–repsMax. */
    val perSet: List<SetTarget> = emptyList(),
    val progression: ProgressionRule = ProgressionRule.NONE,
    val incrementKg: Double? = null,
    /** Consecutive exercises with the same label form a superset. */
    val superset: String? = null,
    /** Starting weight for sets without their own (kg or fraction of 1RM). */
    val weight: TargetWeight? = null,
    /** Automatic warm-ups (#28): null = off, [Warmups.DEFAULT], or a scheme like "bar×10, 60%×5". */
    val warmups: String? = null,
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
        val weight = weightOf(o, where, problems)
        val perSet = (o["sets"] as? JsonArray)?.mapIndexedNotNull { i, el -> setTarget(el, min, max, "$where, set ${i + 1}", problems) }.orEmpty()
        val progression = when (o.str("progression")?.lowercase()?.replace(Regex("[^a-z]"), "")) {
            null, "", "none", "same" -> ProgressionRule.NONE
            "double", "doubleprogression" -> ProgressionRule.DOUBLE
            "topset", "topsetbackoff", "topsetbackoffs", "top" -> ProgressionRule.TOP_SET
            else -> ProgressionRule.NONE.also { problems += "$where: unknown progression \"${o.str("progression")}\"; using none." }
        }
        return PlannedExercise(
            name = name,
            sets = if (perSet.isNotEmpty()) perSet.size else o.str("sets")?.toDoubleOrNull()?.toInt()?.coerceIn(1, 20) ?: 3,
            repsMin = perSet.firstOrNull()?.repsMin ?: min, repsMax = perSet.firstOrNull()?.repsMax ?: max,
            restSeconds = rest(o.str("rest") ?: o.str("restSeconds")) ?: 90,
            muscle = o.str("muscle")?.let(::canonicalMuscle),
            equipment = o.str("equipment")?.let(::canonicalEquipment),
            perSet = perSet,
            progression = progression,
            incrementKg = o.str("increment")?.let(::weightKg),
            superset = o.str("superset")?.trim()?.takeIf { it.isNotEmpty() && it != "false" },
            weight = weight,
            warmups = o["warmups"]?.let { w ->
                val raw = (w as? JsonPrimitive)?.content
                val (v, ok) = Warmups.normalize(raw)
                if (!ok) problems += "$where: couldn't read warmups \"$raw\" (use true, or a ramp like \"bar×10, 60%×5, 80%×2\"); left off."
                v
            },
        )
    }

    /** "weight" (or "load"), with a problem noted when it can't be read. */
    private fun weightOf(o: JsonObject, where: String, problems: MutableList<String>): TargetWeight? {
        val raw = o.str("weight") ?: o.str("load") ?: return null
        return TargetWeights.parse(raw) ?: null.also { problems += "$where: couldn't read weight \"$raw\" (use e.g. 100, \"225 lb\" or \"75%1RM\"); left blank." }
    }

    /** A set: 5 | "6-8" | {"reps": "5", "rpe": "8-9" | "rir": "1-2", "amrap": true, "percent": 87.5}. */
    private fun setTarget(el: JsonElement, dMin: Int, dMax: Int, where: String, problems: MutableList<String>): SetTarget? {
        val o = when (el) {
            is JsonObject -> el
            is JsonPrimitive -> JsonObject(mapOf("reps" to el))
            else -> return null
        }
        val (mn, mx) = reps(o.str("reps")) ?: (dMin to dMax)
        val amrap = o.str("amrap")?.toBooleanStrictOrNull() == true || o.str("reps")?.trim()?.endsWith("+") == true
        val rpe = o.str("rpe")?.let(::range)
        val rir = o.str("rir")?.let(::range)?.let { (a, b) -> Progression.rirToRpe(a, b) }
        val pct = (o.str("percent") ?: o.str("pct"))?.removeSuffix("%")?.trim()?.toDoubleOrNull()?.let { if (it > 1.5) it / 100 else it }
        if (o["rpe"] != null && rpe == null) problems += "$where: couldn't read rpe \"${o.str("rpe")}\"."
        val w = weightOf(o, where, problems)
        return SetTarget(mn, mx, (rpe ?: rir)?.first, (rpe ?: rir)?.second, amrap, pct?.takeIf { it in 0.3..1.2 }, w?.kg, w?.pct1Rm)
    }

    /** "8-9" → 8.0 to 9.0; "8" → 8.0 to 8.0. */
    private fun range(s: String): Pair<Double, Double>? {
        val n = Regex("\\d+(\\.\\d+)?").findAll(s).map { it.value.toDouble() }.toList()
        return when (n.size) { 0 -> null; 1 -> n[0] to n[0]; else -> minOf(n[0], n[1]) to maxOf(n[0], n[1]) }
    }

    /** 2.5 → kg; "5 lb" / "5lbs" → kg; "2.5 kg" → kg. */
    internal fun weightKg(s: String): Double? {
        val n = Regex("\\d+(\\.\\d+)?").find(s)?.value?.toDouble() ?: return null
        return if (s.lowercase().contains("lb")) n * Progression.LB else n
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

    /** Weights are written in the user's units ([imperial] → "225 lb"), which import reads back. */
    fun export(routines: List<Pair<Routine, List<RoutineExerciseWithExercise>>>, imperial: Boolean = false): String = pretty.encodeToString(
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
                            val sorted = items.sortedBy { it.item.sortOrder }
                            val labels = supersetLabels(sorted.map { it.item.supersetWithNext })
                            sorted.forEachIndexed { idx, row ->
                                val i = row.item; val e = row.exercise
                                add(buildJsonObject {
                                    put("name", e.name)
                                    if (row.setTargets.isEmpty()) {
                                        put("sets", i.targetSets)
                                        put("reps", if (i.targetRepsMin == i.targetRepsMax) "${i.targetRepsMin}" else "${i.targetRepsMin}-${i.targetRepsMax}")
                                    } else put("sets", buildJsonArray {
                                        row.setTargets.sortedBy { it.setIndex }.forEach { t ->
                                            add(buildJsonObject {
                                                put("reps", if (t.repsMin == t.repsMax) "${t.repsMin}" else "${t.repsMin}-${t.repsMax}")
                                                if (t.rpeMax != null) put("rpe", if (t.rpeMin != null && t.rpeMin != t.rpeMax) "${num(t.rpeMin)}-${num(t.rpeMax)}" else num(t.rpeMax))
                                                if (t.amrap) put("amrap", true)
                                                t.percentOfFirst?.let { put("percent", Math.round(it * 1000) / 10.0) }
                                                TargetWeights.format(t.weightKg, t.pct1Rm, imperial)?.let { put("weight", it) }
                                            })
                                        }
                                    })
                                    TargetWeights.format(i.targetWeightKg, i.targetPct1Rm, imperial)?.let { put("weight", it) }
                                    i.warmups?.let { w -> if (w == Warmups.DEFAULT) put("warmups", true) else put("warmups", w) }
                                    put("rest", i.restSeconds)
                                    if (i.progression != ProgressionRule.NONE) put("progression", if (i.progression == ProgressionRule.DOUBLE) "double" else "top_set")
                                    i.incrementKg?.let { put("increment", Math.round(it * 1000) / 1000.0) }
                                    labels[idx]?.let { put("superset", it) }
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

    /** Runs of exercises linked by supersetWithNext get labels A, B, C… (null = not in a superset). */
    fun supersetLabels(withNext: List<Boolean>): List<String?> {
        val out = MutableList<String?>(withNext.size) { null }
        var label = 'A'
        var i = 0
        while (i < withNext.size) {
            if (withNext[i] && i + 1 < withNext.size) {
                var j = i
                while (j < withNext.size - 1 && withNext[j]) j++
                for (k in i..j) out[k] = label.toString()
                label++; i = j + 1
            } else i++
        }
        return out
    }

    private fun num(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()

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
