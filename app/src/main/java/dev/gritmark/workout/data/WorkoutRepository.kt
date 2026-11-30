package dev.gritmark.workout.data

import androidx.room.withTransaction
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WorkoutRepository @Inject constructor(
    private val db: GritmarkDatabase,
    private val health: HealthConnectManager,
) {
    private val exercises = db.exerciseDao()
    private val routines = db.routineDao()
    private val workouts = db.workoutDao()

    private val seedLock = Mutex()

    suspend fun ensureSeeded() = seedLock.withLock { ensureSeededLocked() }

    private suspend fun ensureSeededLocked() {
        if (exercises.count() == 0) exercises.insertAll(SeedExercises.all)
    }

    // Exercises
    fun observeExercises() = exercises.observeActive()
    fun observeExercise(id: Long) = exercises.observe(id)
    suspend fun getExercise(id: Long) = exercises.get(id)
    suspend fun saveExercise(e: Exercise): Long =
        if (e.id == 0L) exercises.insert(e.copy(isCustom = true)) else { exercises.update(e); e.id }
    fun observeExerciseHistory(id: Long) = workouts.observeExerciseHistory(id)

    // Routines
    fun observeRoutines() = routines.observeAll()
    fun observeRoutine(id: Long) = routines.observe(id)
    fun observeRoutineItems(id: Long) = routines.observeItems(id)
    suspend fun createRoutine(name: String): Long = routines.insert(Routine(name = name, sortOrder = routines.nextSortOrder()))
    suspend fun updateRoutine(r: Routine) = routines.update(r)
    suspend fun deleteRoutine(id: Long) { routines.get(id)?.let { routines.delete(it) } }
    suspend fun addToRoutine(routineId: Long, exerciseId: Long) {
        val order = routines.items(routineId).size
        routines.insertItem(RoutineExercise(routineId = routineId, exerciseId = exerciseId, sortOrder = order))
    }
    suspend fun updateRoutineItem(i: RoutineExercise) = routines.updateItems(listOf(i))
    suspend fun removeRoutineItem(i: RoutineExercise) = db.withTransaction {
        routines.deleteItem(i)
        routines.updateItems(routines.items(i.routineId).mapIndexed { idx, it -> it.copy(sortOrder = idx) })
    }
    suspend fun moveRoutineItem(routineId: Long, from: Int, to: Int) = db.withTransaction {
        val list = routines.items(routineId).toMutableList()
        if (from !in list.indices || to !in list.indices) return@withTransaction
        list.add(to, list.removeAt(from))
        routines.updateItems(list.mapIndexed { idx, it -> it.copy(sortOrder = idx) })
    }

    // Import / export
    data class ImportResult(val routines: Int, val exercises: Int, val newExercises: List<String>)

    /** Resolves each exercise against the library (creating custom ones as needed) and adds the routines. */
    suspend fun importRoutines(plan: List<PlannedRoutine>): ImportResult = db.withTransaction {
        ensureSeededLocked()
        val library = exercises.observeActive().first().toMutableList()
        val created = mutableListOf<String>()
        var count = 0
        plan.forEach { r ->
            val rid = routines.insert(Routine(name = r.name, notes = r.notes, sortOrder = routines.nextSortOrder()))
            r.exercises.forEachIndexed { i, pe ->
                val ex = ExerciseMatcher.match(pe.name, pe.equipment, library) ?: run {
                    val e = Exercise(name = pe.name.trim(), primaryMuscle = pe.muscle ?: "Full body", equipment = pe.equipment ?: "Other", isCustom = true)
                    e.copy(id = exercises.insert(e)).also { library += it; created += it.name }
                }
                routines.insertItem(RoutineExercise(
                    routineId = rid, exerciseId = ex.id, sortOrder = i, targetSets = pe.sets,
                    targetRepsMin = pe.repsMin, targetRepsMax = pe.repsMax, restSeconds = pe.restSeconds,
                ))
                count++
            }
        }
        ImportResult(plan.size, count, created)
    }

    /** Which planned exercises would become new custom exercises (for the import preview). */
    suspend fun unmatchedExercises(plan: List<PlannedRoutine>): Set<String> {
        ensureSeeded()
        val library = exercises.observeActive().first()
        return plan.flatMap { it.exercises }.filter { ExerciseMatcher.match(it.name, it.equipment, library) == null }.map { it.name }.toSet()
    }

    suspend fun exportRoutines(): String {
        val all = routines.observeAll().first()
        return RoutineTransfer.export(all.map { it to routines.observeItems(it.id).first() })
    }

    // Workouts
    fun observeActiveWorkout() = workouts.observeActive()
    fun observeWorkout(id: Long): Flow<WorkoutFull?> = workouts.observeFull(id)
    fun observeHistory(from: Long = 0, to: Long = Long.MAX_VALUE) = workouts.observeSummaries(from, to)

    /** Starts a workout (or returns the one already in progress). */
    suspend fun startWorkout(routineId: Long?, now: Long = System.currentTimeMillis()): Long = db.withTransaction {
        workouts.active()?.let { return@withTransaction it.id }
        val routine = routineId?.let { routines.get(it) }
        val id = workouts.insert(Workout(startedAt = now, routineId = routine?.id, name = routine?.name ?: "Workout"))
        routine?.let { r ->
            routines.items(r.id).forEach { item ->
                addExerciseInternal(id, item.exerciseId, item.targetSets, item.targetRepsMin, item.restSeconds)
            }
        }
        id
    }

    suspend fun addExercise(workoutId: Long, exerciseId: Long) = db.withTransaction {
        addExerciseInternal(workoutId, exerciseId, null, null, 90)
    }

    private suspend fun addExerciseInternal(workoutId: Long, exerciseId: Long, targetSets: Int?, targetReps: Int?, rest: Int) {
        val weId = workouts.insertExercise(
            WorkoutExercise(workoutId = workoutId, exerciseId = exerciseId, sortOrder = workouts.nextExerciseOrder(workoutId), restSeconds = rest)
        )
        val prefill = Prefill.fromLast(workouts.lastSets(exerciseId), targetSets, targetReps)
        workouts.insertSets(prefill.mapIndexed { i, (w, r) -> WorkoutSet(workoutExerciseId = weId, setIndex = i, weightKg = w, reps = r) })
    }

    /** Last finished sets for an exercise ("previous" column). */
    suspend fun lastSets(exerciseId: Long) = workouts.lastSets(exerciseId)

    suspend fun addSet(we: WorkoutExercise) = db.withTransaction {
        val sets = workouts.sets(we.id)
        val last = sets.lastOrNull()
        workouts.insertSet(
            WorkoutSet(workoutExerciseId = we.id, setIndex = (last?.setIndex ?: -1) + 1, weightKg = last?.weightKg ?: 0.0, reps = last?.reps ?: 0)
        )
    }
    suspend fun updateSet(s: WorkoutSet) = workouts.updateSet(s)
    suspend fun setWeight(id: Long, kg: Double) = workouts.setWeight(id, kg)
    suspend fun setReps(id: Long, reps: Int) = workouts.setReps(id, reps)
    suspend fun setRpe(id: Long, rpe: Double?) = workouts.setRpe(id, rpe)
    suspend fun setWarmup(id: Long, warm: Boolean) = workouts.setWarmup(id, warm)
    suspend fun setCompleted(id: Long, at: Long?) = workouts.setCompleted(id, at)
    suspend fun setWeightReps(id: Long, kg: Double, reps: Int) = workouts.setWeightReps(id, kg, reps)
    suspend fun setExerciseNotes(id: Long, notes: String) = workouts.setExerciseNotes(id, notes)
    suspend fun setExerciseRest(id: Long, rest: Int) = workouts.setExerciseRest(id, rest)
    suspend fun setWorkoutNotes(id: Long, notes: String) = workouts.setWorkoutNotes(id, notes)
    suspend fun setWorkoutName(id: Long, name: String) = workouts.setWorkoutName(id, name)
    suspend fun deleteSet(s: WorkoutSet) = workouts.deleteSet(s)
    suspend fun updateWorkoutExercise(e: WorkoutExercise) = workouts.updateExercise(e)
    suspend fun removeWorkoutExercise(e: WorkoutExercise) = workouts.deleteExercise(e)
    suspend fun updateWorkout(w: Workout) = workouts.update(w)

    /**
     * Drops unticked sets and empty exercises, stamps the end time and syncs to Health Connect.
     * Returns false (and deletes the workout) if nothing was logged.
     */
    suspend fun finishWorkout(id: Long, now: Long = System.currentTimeMillis()): Boolean {
        val kept = db.withTransaction {
            workouts.deleteIncompleteSets(id)
            workouts.deleteEmptyExercises(id)
            val full = workouts.full(id) ?: return@withTransaction false
            if (full.exercises.isEmpty()) { workouts.delete(full.workout); return@withTransaction false }
            workouts.update(full.workout.copy(endedAt = now))
            true
        }
        if (kept) workouts.get(id)?.let { health.writeStrengthWorkout(it) }
        return kept
    }

    suspend fun discardWorkout(id: Long) { workouts.get(id)?.let { workouts.delete(it) } }
    suspend fun deleteWorkout(id: Long) {
        workouts.get(id)?.let { workouts.delete(it); health.deleteStrengthWorkout(it.id) }
    }
}
