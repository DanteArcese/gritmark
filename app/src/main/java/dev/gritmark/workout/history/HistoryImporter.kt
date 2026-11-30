package dev.gritmark.workout.history

import androidx.room.withTransaction
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.workout.data.Exercise
import dev.gritmark.workout.data.ExerciseMatcher
import dev.gritmark.workout.data.Workout
import dev.gritmark.workout.data.WorkoutExercise
import dev.gritmark.workout.data.WorkoutRepository
import dev.gritmark.workout.data.WorkoutSet
import kotlinx.coroutines.flow.first
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Matches export names ("Squat (Barbell)") to the library; unmatched ones go to the mapping UI. */
object HistoryMatcher {
    private val aliases = mapOf(
        "squat" to "back squat", "bicep curl" to "curl", "biceps curl" to "curl", "bent over row" to "row",
        "shoulder press" to "overhead press", "military press" to "overhead press", "strict press" to "overhead press",
        "chest fly" to "fly", "leg curl" to "lying leg curl", "calf raise" to "standing calf raise",
        "tricep pushdown" to "tricep pushdown", "triceps extension" to "overhead tricep extension",
    )
    private val equip = mapOf("barbell" to "Barbell", "dumbbell" to "Dumbbell", "cable" to "Cable", "machine" to "Machine", "kettlebell" to "Kettlebell", "band" to "Band", "bodyweight" to "Bodyweight")

    fun match(name: String, library: List<Exercise>): Exercise? {
        ExerciseMatcher.match(name, null, library)?.let { return it }
        val base = name.substringBefore("(").trim()
        val hint = name.substringAfter("(", "").substringBefore(")").lowercase().split(Regex("[^a-z]+")).firstNotNullOfOrNull { equip[it] }
        ExerciseMatcher.match(base, hint, library)?.let { return it }
        val alias = aliases[ExerciseMatcher.normalize(base)] ?: return null
        return ExerciseMatcher.match(alias, hint, library) ?: hint?.let { ExerciseMatcher.match("$it $alias", it, library) }
    }
}

@Singleton
class HistoryImporter @Inject constructor(private val db: GritmarkDatabase, private val workouts: WorkoutRepository) {
    private val dao = db.workoutDao()
    private val exercises = db.exerciseDao()

    data class Preview(
        val parsed: ParsedHistory,
        /** Export name → library exercise, or null when unmatched. */
        val matches: Map<String, Exercise?>,
        val duplicates: Int,
    ) {
        val fresh get() = parsed.workouts.size - duplicates
    }

    suspend fun library(): List<Exercise> { workouts.ensureSeeded(); return exercises.observeActive().first() }

    suspend fun preview(p: ParsedHistory, zone: ZoneId = ZoneId.systemDefault()): Preview {
        val lib = library()
        val names = p.workouts.flatMap { w -> w.exercises.map { it.name } }.distinct()
        val existing = dao.startTimes().toSet()
        return Preview(p, names.associateWith { HistoryMatcher.match(it, lib) }, p.workouts.count { it.start.atZone(zone).toInstant().toEpochMilli() in existing })
    }

    data class Result(val workouts: Int, val sets: Int, val skipped: Int, val created: Int)

    /**
     * Saves the workouts as finished sessions. [mapping] gives a library id per export name;
     * names without one become custom exercises. Workouts whose start time is already in the
     * history are skipped, so importing the same file twice adds nothing.
     */
    suspend fun import(p: ParsedHistory, mapping: Map<String, Long?>, zone: ZoneId = ZoneId.systemDefault()): Result {
        val lib = library().associateBy { it.id }
        return db.withTransaction { save(p, mapping, zone, lib.keys) }
    }

    private suspend fun save(p: ParsedHistory, mapping: Map<String, Long?>, zone: ZoneId, libraryIds: Set<Long>): Result {
        val ids = HashMap<String, Long>()
        mapping.forEach { (name, id) -> if (id != null && id in libraryIds) ids[name] = id }
        var created = 0
        fun idFor(name: String): Long = ids[name] ?: 0L
        val existing = dao.startTimes().toHashSet()
        var count = 0; var sets = 0; var skipped = 0
        for (w in p.workouts) {
            val start = w.start.atZone(zone).toInstant().toEpochMilli()
            if (start in existing) { skipped++; continue }
            existing += start
            val end = start + (w.durationSeconds ?: (w.setCount * 150L).coerceAtLeast(600)) * 1000
            val wid = dao.insert(Workout(startedAt = start, endedAt = end, name = w.name, notes = w.notes))
            var t = start
            w.exercises.forEachIndexed { i, e ->
                var exId = idFor(e.name)
                if (exId == 0L) {
                    exId = exercises.insert(Exercise(name = e.name.trim(), primaryMuscle = "Full body", equipment = "Other", isCustom = true))
                    ids[e.name] = exId; created++
                }
                val weId = dao.insertExercise(WorkoutExercise(workoutId = wid, exerciseId = exId, sortOrder = i, notes = e.notes))
                dao.insertSets(e.sets.mapIndexed { si, s ->
                    t = (t + 60_000).coerceAtMost(end)
                    WorkoutSet(workoutExerciseId = weId, setIndex = si, weightKg = s.weightKg, reps = s.reps, rpe = s.rpe, isWarmup = s.warmup, completedAt = t)
                })
                sets += e.sets.size
            }
            count++
        }
        return Result(count, sets, skipped, created)
    }
}
