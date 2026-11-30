package dev.gritmark.workout.history

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One set from an export file, units already converted to kg. */
data class ImportedSet(val weightKg: Double, val reps: Int, val rpe: Double?, val warmup: Boolean)
data class ImportedExercise(val name: String, val notes: String, val sets: List<ImportedSet>)
data class ImportedWorkout(val start: LocalDateTime, val name: String, val durationSeconds: Long?, val notes: String, val exercises: List<ImportedExercise>) {
    val setCount get() = exercises.sumOf { it.sets.size }
}

enum class HistoryFormat(val title: String) { STRONG("Strong"), HEVY("Hevy"), GENERIC("Generic CSV") }

data class ParsedHistory(
    val format: HistoryFormat?,
    val workouts: List<ImportedWorkout>,
    val problems: List<String>,
    /** True when the file doesn't say whether weights are kg or lb (the user picks). */
    val unitAmbiguous: Boolean,
)

/**
 * Lifting history exports → workouts. Columns are found by header name, so column order and
 * extra columns don't matter. Formats: docs/HISTORY_IMPORT.md.
 */
object HistoryFormats {
    const val LB = 0.45359237

    fun parse(text: String, weightsInLb: Boolean): ParsedHistory {
        val rows = Csv.parse(text)
        if (rows.size < 2) return ParsedHistory(null, emptyList(), listOf("The file has no rows."), false)
        val header = rows.first().map { key(it) }
        val body = rows.drop(1).filter { r -> r.any { it.isNotBlank() } }
        fun col(vararg names: String) = names.firstNotNullOfOrNull { n -> header.indexOf(key(n)).takeIf { it >= 0 } }
        val format = when {
            col("exercise_title") != null && col("start_time") != null -> HistoryFormat.HEVY
            col("Exercise Name") != null && col("Set Order") != null -> HistoryFormat.STRONG
            col("exercise") != null && col("date") != null -> HistoryFormat.GENERIC
            else -> return ParsedHistory(null, emptyList(), listOf("Unrecognised columns: ${rows.first().joinToString()}. Use the generic CSV (Copy template on this screen)."), false)
        }
        val problems = mutableListOf<String>()
        val c = when (format) {
            HistoryFormat.HEVY -> Cols(col("start_time"), col("title"), col("exercise_title"), col("set_index"), col("weight_kg", "weight_lbs", "weight"),
                col("reps"), col("rpe"), col("set_type"), col("exercise_notes"), col("description"), col("end_time"), null)
            HistoryFormat.STRONG -> Cols(col("Date"), col("Workout Name"), col("Exercise Name"), col("Set Order"), col("Weight"),
                col("Reps"), col("RPE"), null, col("Notes"), col("Workout Notes"), null, col("Duration", "Workout Duration"))
            HistoryFormat.GENERIC -> Cols(col("date"), col("workout", "workout name", "routine"), col("exercise"), col("set", "set number", "set order"), col("weight"),
                col("reps"), col("rpe"), col("warmup", "set type", "type"), col("notes"), col("workout notes"), null, col("duration"))
        }
        // Unit: an explicit unit column or a unit in the weight column's name; otherwise the user says.
        val weightHeader = c.weight?.let { header[it] }.orEmpty()
        val unitCol = col("Weight Unit", "unit", "weight unit")
        val headerLb = when { "lb" in weightHeader -> true; "kg" in weightHeader -> false; else -> null }
        val ambiguous = headerLb == null && unitCol == null

        data class Row(val start: LocalDateTime, val workout: String, val exercise: String, val set: ImportedSet, val exNotes: String, val wNotes: String, val duration: Long?)
        val parsed = body.mapIndexedNotNull { i, r ->
            fun get(ix: Int?) = ix?.let { r.getOrNull(it) }?.trim().orEmpty()
            val start = parseDate(get(c.date))
            if (start == null) { problems += "Row ${i + 2}: unreadable date \"${get(c.date)}\"; skipped."; return@mapIndexedNotNull null }
            val exercise = get(c.exercise)
            if (exercise.isBlank()) return@mapIndexedNotNull null
            val setOrder = get(c.setIndex)
            val type = get(c.type).lowercase()
            // Strong marks rest timers and notes as extra rows; only real sets have reps or weight.
            if (format == HistoryFormat.STRONG && setOrder.lowercase().startsWith("rest")) return@mapIndexedNotNull null
            val reps = number(get(c.reps))?.toInt() ?: 0
            val raw = number(get(c.weight)) ?: 0.0
            if (reps <= 0 && raw <= 0.0) return@mapIndexedNotNull null
            val lb = headerLb ?: unitCol?.let { u -> r.getOrNull(u)?.trim()?.lowercase()?.startsWith("lb") } ?: weightsInLb
            val warm = type.startsWith("warm") || type == "w" || type == "true" || type == "yes" || setOrder.equals("W", true)
            val duration = if (c.end != null) parseDate(get(c.end))?.let { java.time.Duration.between(start, it).seconds.takeIf { s -> s > 0 } } else parseDuration(get(c.duration))
            Row(start, get(c.workout).ifBlank { "Workout" }, exercise,
                ImportedSet(if (lb) raw * LB else raw, reps, number(get(c.rpe))?.takeIf { it in 1.0..10.0 }, warm),
                get(c.exNotes), get(c.wNotes), duration)
        }
        // A workout is one start time + name; exercises keep file order.
        val workouts = parsed.groupBy { it.start to it.workout }.map { (k, rows) ->
            val exercises = rows.groupBy { it.exercise }.map { (name, sets) -> ImportedExercise(name, sets.map { it.exNotes }.firstOrNull { it.isNotBlank() }.orEmpty(), sets.map { it.set }) }
            ImportedWorkout(k.first, k.second, rows.firstNotNullOfOrNull { it.duration }, rows.map { it.wNotes }.firstOrNull { it.isNotBlank() }.orEmpty(), exercises)
        }.sortedBy { it.start }
        if (workouts.isEmpty() && problems.isEmpty()) problems += "No sets found."
        return ParsedHistory(format, workouts, problems.take(20) + if (problems.size > 20) listOf("…and ${problems.size - 20} more.") else emptyList(), ambiguous)
    }

    private data class Cols(
        val date: Int?, val workout: Int?, val exercise: Int?, val setIndex: Int?, val weight: Int?, val reps: Int?, val rpe: Int?,
        val type: Int?, val exNotes: Int?, val wNotes: Int?, val end: Int?, val duration: Int?,
    )

    // Anything but letters and digits (incl. a byte-order mark) becomes a space.
    private fun key(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    /** "82.5", "82,5" (decimal comma), "" → null. */
    fun number(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

    private val patterns = listOf(
        "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm",
        "d MMM yyyy, HH:mm", "d MMM yyyy HH:mm", "MMM d, yyyy, h:mm a", "MMM d, yyyy h:mm a", "M/d/yyyy H:mm", "M/d/yyyy h:mm a",
    ).map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    fun parseDate(s: String): LocalDateTime? {
        val t = s.trim().removeSuffix("Z").replace(Regex("\\.\\d+$"), "")
        if (t.isEmpty()) return null
        patterns.forEach { f -> runCatching { return LocalDateTime.parse(t, f) } }
        runCatching { return LocalDate.parse(t).atTime(12, 0) }
        runCatching { return LocalDate.parse(t, DateTimeFormatter.ofPattern("M/d/yyyy")).atTime(12, 0) }
        return null
    }

    /** "1h 5m", "45m", "3900" (seconds), "1:05:00" → seconds. */
    fun parseDuration(s: String): Long? {
        val t = s.trim().lowercase()
        if (t.isEmpty()) return null
        t.toLongOrNull()?.let { return it }
        Regex("^(\\d+):(\\d{2})(?::(\\d{2}))?$").matchEntire(t)?.let { m ->
            val (a, b, c) = m.destructured
            return if (c.isEmpty()) a.toLong() * 60 + b.toLong() else a.toLong() * 3600 + b.toLong() * 60 + c.toLong()
        }
        val h = Regex("(\\d+)\\s*h").find(t)?.groupValues?.get(1)?.toLong() ?: 0
        val m = Regex("(\\d+)\\s*m(?!s)").find(t)?.groupValues?.get(1)?.toLong() ?: 0
        val sec = Regex("(\\d+)\\s*s").find(t)?.groupValues?.get(1)?.toLong() ?: 0
        return (h * 3600 + m * 60 + sec).takeIf { it > 0 }
    }
}

/** Small CSV reader: quoted fields, doubled quotes, newlines in quotes; delimiter , ; or tab. */
object Csv {
    fun parse(text: String): List<List<String>> {
        val firstLine = text.lineSequence().firstOrNull().orEmpty()
        val delim = listOf(',', ';', '\t').maxBy { d -> firstLine.count { it == d } }
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (quoted) {
                if (ch == '"') { if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else quoted = false }
                else cell.append(ch)
            } else when (ch) {
                '"' -> quoted = true
                delim -> { row += cell.toString(); cell.clear() }
                '\r' -> Unit
                '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = mutableListOf() }
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }
}
