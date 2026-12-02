package dev.gritmark.workout.data

import androidx.room.withTransaction
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem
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
    private val settings: SettingsRepository,
) {
    private val exercises = db.exerciseDao()
    private val routines = db.routineDao()
    private val workouts = db.workoutDao()

    private val seedLock = Mutex()

    suspend fun ensureSeeded() = seedLock.withLock { ensureSeededLocked() }

    private suspend fun ensureSeededLocked() {
        if (exercises.count() == 0) { exercises.insertAll(SeedExercises.all); return }
        val have = exercises.names().map { it.lowercase() }.toSet() // archived ones count too
        SeedExercises.addedLater.filter { it.name.lowercase() !in have }.takeIf { it.isNotEmpty() }?.let { exercises.insertAll(it) }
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
    fun observeRoutineItem(id: Long) = routines.observeItem(id)
    suspend fun routineItemsFull(routineId: Long) = routines.itemsFull(routineId)

    /** Saves a routine exercise and its per-set targets (empty = simple sets × range). */
    suspend fun saveRoutineItem(i: RoutineExercise, perSet: List<SetTarget>) = db.withTransaction {
        routines.updateItems(listOf(i))
        routines.clearSetTargets(i.id)
        routines.insertSetTargets(perSet.mapIndexed { idx, t ->
            RoutineSetTarget(routineExerciseId = i.id, setIndex = idx, repsMin = t.repsMin, repsMax = t.repsMax, rpeMin = t.rpeMin, rpeMax = t.rpeMax, amrap = t.amrap, percentOfFirst = t.percentOfFirst, weightKg = t.weightKg, pct1Rm = t.pct1Rm)
        })
    }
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
    data class ImportResult(
        val routines: Int, val exercises: Int, val newExercises: List<String>,
        val updated: Int = 0, val unchanged: Int = 0,
        /** Routine id by the file's routine name (new or updated), for plans that refer to them. */
        val ids: Map<String, Long> = emptyMap(),
    )

    private fun nameKey(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    /** The existing routine each file routine would update (same name, ignoring case and punctuation; newest wins). */
    private suspend fun existingByName(): Map<String, Routine> = routines.observeAll().first().sortedBy { it.id }.associateBy { nameKey(it.name) }

    /** A stored routine as the file format sees it (for comparing). */
    private suspend fun asPlanned(r: Routine): PlannedRoutine =
        RoutineTransfer.parse(RoutineTransfer.export(listOf(r to routines.itemsFull(r.id)))).routines.single()

    /**
     * New / Update (with what changes) / Unchanged for each routine in a file (#16). Exercises are
     * compared by the library exercise they resolve to.
     */
    suspend fun previewRoutines(plan: List<PlannedRoutine>): List<ItemPreview> {
        ensureSeeded()
        val library = exercises.observeActive().first()
        val existing = existingByName()
        val units = settings.settings.first().unitSystem
        fun keyOf(e: PlannedExercise) = ExerciseMatcher.match(e.name, e.equipment, library)?.id?.toString() ?: "new:" + ExerciseMatcher.normalize(e.name)
        return plan.map { r ->
            val old = existing[nameKey(r.name)] ?: return@map ItemPreview(r.name, ImportStatus.NEW)
            val o = asPlanned(old)
            val changes = ImportDiff.routineChanges(ImportDiff.signature(o, ::keyOf), ImportDiff.signature(r, ::keyOf), o.notes, r.notes) { Format.weight(it, units) }
            ItemPreview(r.name, if (changes.isEmpty()) ImportStatus.UNCHANGED else ImportStatus.UPDATE, changes)
        }
    }

    /**
     * Resolves each exercise against the library (creating custom ones as needed) and saves the
     * routines. A routine whose name matches an existing one updates it in place (same id, so past
     * workouts and plan sessions keep pointing at it) unless [modes] says COPY for that name;
     * unchanged ones are left alone.
     */
    suspend fun importRoutines(plan: List<PlannedRoutine>, modes: Map<String, ImportMode> = emptyMap()): ImportResult {
        val preview = previewRoutines(plan).associateBy { it.name }
        val existing = existingByName()
        return db.withTransaction { saveRoutines(plan, modes, preview, existing) }
    }

    private suspend fun saveRoutines(plan: List<PlannedRoutine>, modes: Map<String, ImportMode>, preview: Map<String, ItemPreview>, existing: Map<String, Routine>): ImportResult {
        ensureSeededLocked()
        val library = exercises.observeActive().first().toMutableList()
        val created = mutableListOf<String>()
        val ids = mutableMapOf<String, Long>()
        var count = 0; var updated = 0; var unchanged = 0
        plan.forEach { r ->
            val old = existing[nameKey(r.name)]
            val mode = modes[r.name] ?: ImportMode.UPDATE
            if (old != null && mode == ImportMode.UPDATE && preview[r.name]?.status == ImportStatus.UNCHANGED) {
                unchanged++; ids[r.name] = old.id; return@forEach
            }
            val rid = if (old != null && mode == ImportMode.UPDATE) {
                routines.update(old.copy(name = r.name, notes = r.notes))
                routines.items(old.id).forEach { routines.deleteItem(it) } // set targets go with them
                updated++
                old.id
            } else routines.insert(Routine(name = r.name, notes = r.notes, sortOrder = routines.nextSortOrder()))
            ids[r.name] = rid
            r.exercises.forEachIndexed { i, pe ->
                val next = r.exercises.getOrNull(i + 1)
                val ex = ExerciseMatcher.match(pe.name, pe.equipment, library) ?: run {
                    val e = Exercise(name = pe.name.trim(), primaryMuscle = pe.muscle ?: "Full body", equipment = pe.equipment ?: "Other", isCustom = true)
                    e.copy(id = exercises.insert(e)).also { library += it; created += it.name }
                }
                val itemId = routines.insertItem(RoutineExercise(
                    routineId = rid, exerciseId = ex.id, sortOrder = i, targetSets = pe.sets,
                    targetRepsMin = pe.repsMin, targetRepsMax = pe.repsMax, restSeconds = pe.restSeconds,
                    supersetWithNext = pe.superset != null && next?.superset == pe.superset,
                    progression = pe.progression, incrementKg = pe.incrementKg,
                    targetWeightKg = pe.weight?.kg, targetPct1Rm = pe.weight?.pct1Rm, warmups = pe.warmups,
                ))
                if (pe.perSet.isNotEmpty()) routines.insertSetTargets(pe.perSet.mapIndexed { idx, t ->
                    RoutineSetTarget(routineExerciseId = itemId, setIndex = idx, repsMin = t.repsMin, repsMax = t.repsMax, rpeMin = t.rpeMin, rpeMax = t.rpeMax, amrap = t.amrap, percentOfFirst = t.percentOfFirst, weightKg = t.weightKg, pct1Rm = t.pct1Rm)
                })
                count++
            }
        }
        return ImportResult(plan.size - updated - unchanged, count, created, updated, unchanged, ids)
    }

    /** Which planned exercises would become new custom exercises (for the import preview). */
    suspend fun unmatchedExercises(plan: List<PlannedRoutine>): Set<String> {
        ensureSeeded()
        val library = exercises.observeActive().first()
        return plan.flatMap { it.exercises }.filter { ExerciseMatcher.match(it.name, it.equipment, library) == null }.map { it.name }.toSet()
    }

    suspend fun exportRoutines(): String {
        val all = routines.observeAll().first()
        val imperial = settings.settings.first().unitSystem == UnitSystem.IMPERIAL
        return RoutineTransfer.export(all.map { it to routines.itemsFull(it.id) }, imperial)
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
        val units = settings.settings.first().unitSystem
        routine?.let { r -> routines.itemsFull(r.id).forEach { item -> addFromRoutine(id, item, units) } }
        id
    }

    suspend fun addExercise(workoutId: Long, exerciseId: Long) = db.withTransaction {
        val weId = workouts.insertExercise(
            WorkoutExercise(workoutId = workoutId, exerciseId = exerciseId, sortOrder = workouts.nextExerciseOrder(workoutId))
        )
        val prefill = Prefill.fromLast(workouts.lastSets(exerciseId), null, null)
        workouts.insertSets(prefill.mapIndexed { i, (w, r) -> WorkoutSet(workoutExerciseId = weId, setIndex = i, weightKg = w, reps = r) })
    }

    private data class RoutinePrefill(val suggestion: Suggestion, val stalled: Boolean, val previousWeights: String)

    /**
     * Weights for a routine exercise: progression from last time, else the routine's starting
     * weights (when [useStartWeights]; they belong to the routine's own exercise), else 0.
     */
    private suspend fun routinePrefill(item: RoutineExerciseWithExercise, units: UnitSystem, useStartWeights: Boolean = true): RoutinePrefill {
        val imperial = units == UnitSystem.IMPERIAL
        val targets = item.targets
        val last = workouts.lastSets(item.exercise.id).filter { !it.isWarmup }.map { DoneSet(it.weightKg, it.reps, it.rpe) }
        val increment = item.item.incrementKg ?: Progression.defaultIncrementKg(item.exercise, imperial)
        val step = if (imperial) 5 * Progression.LB else 2.5
        val history = workouts.observeExerciseHistory(item.exercise.id).first()
        // Priority: progression from last time > the routine's starting weights > 0.
        val suggestion = if (useStartWeights && last.isEmpty() && Progression.hasStartWeights(targets, item.item.targetWeightKg, item.item.targetPct1Rm)) {
            val e1Rm = PersonalRecordCalculator.compute(history).best1Rm?.first
            val sets = Progression.firstSession(targets, item.item.targetWeightKg, item.item.targetPct1Rm, e1Rm, step)
            val missing1Rm = e1Rm == null && (item.item.targetPct1Rm != null || targets.any { it.pct1Rm != null })
            Suggestion(sets, if (missing1Rm) "Starting weights from the routine; % of 1RM needs a logged set first" else "Starting weights from the routine", false)
        } else Progression.suggest(item.item.progression, targets, last, increment, step) { Format.weight(it, units) }
        val sessions = PersonalRecordCalculator.sessions(history)
        val stalled = item.item.progression != ProgressionRule.NONE && Progression.shouldDeload(sessions.map { it.best1RmKg })
        val previous = targets.indices.joinToString(",") { i -> (last.getOrNull(i) ?: last.lastOrNull())?.weightKg?.toString() ?: "" }
        return RoutinePrefill(suggestion, stalled, previous)
    }

    /** Sets from the routine's targets, pre-filled by its progression rule; notes why and checks for a stall. */
    private suspend fun addFromRoutine(workoutId: Long, item: RoutineExerciseWithExercise, units: UnitSystem) {
        val targets = item.targets
        val (suggestion, stalled, previous) = routinePrefill(item, units)
        val weId = workouts.insertExercise(
            WorkoutExercise(
                workoutId = workoutId, exerciseId = item.exercise.id, sortOrder = workouts.nextExerciseOrder(workoutId),
                restSeconds = item.item.restSeconds, supersetWithNext = item.item.supersetWithNext,
                suggestion = suggestion.reason.orEmpty(), deloadSuggested = stalled,
                previousWeights = previous, warmups = item.item.warmups,
            )
        )
        workouts.insertSets(targets.mapIndexed { i, t ->
            val (kg, reps) = suggestion.sets[i]
            WorkoutSet(workoutExerciseId = weId, setIndex = i, weightKg = kg, reps = reps, targetLabel = t.label, amrap = t.amrap)
        })
        // Warm-ups from the routine (#28); none yet if the working weight is still 0.
        if (item.item.warmups != null) addWarmups(weId)
    }

    /**
     * Called after a working set's weight is typed: if the exercise has automatic warm-ups, none of
     * them are done yet and this is the first working set, the ramp is redone for the new weight.
     */
    suspend fun refreshWarmups(setId: Long, weId: Long) {
        val we = workouts.workoutExercise(weId) ?: return
        if (we.warmups == null) return
        val sets = workouts.sets(weId).sortedBy { it.setIndex }
        if (sets.any { it.isWarmup && it.completedAt != null }) return
        if (sets.firstOrNull { !it.isWarmup }?.id != setId) return
        addWarmups(weId)
    }

    /** The workout's routine item for [exerciseId], if this workout came from a routine that has it. */
    suspend fun routineItemFor(weId: Long): RoutineExerciseWithExercise? {
        val we = workouts.workoutExercise(weId) ?: return null
        val rid = workouts.get(we.workoutId)?.routineId ?: return null
        return routines.itemsFull(rid).firstOrNull { it.exercise.id == we.exerciseId }
    }

    suspend fun workoutExercise(weId: Long) = workouts.workoutExercise(weId)

    /**
     * Swaps the exercise in a workout slot (#12). Position, superset link, rest, set count and
     * rep targets stay; weights come from the new exercise's own history (via the routine's
     * progression rule when the workout came from a routine), else 0. Sets already ticked stay
     * with the old exercise, which keeps its place; the new one goes right after it.
     * [updateRoutine] also changes the routine so the swap sticks.
     */
    suspend fun swapExercise(weId: Long, newExerciseId: Long, updateRoutine: Boolean) = db.withTransaction {
        val we = workouts.workoutExercise(weId) ?: return@withTransaction
        val newEx = exercises.get(newExerciseId) ?: return@withTransaction
        if (newEx.id == we.exerciseId) return@withTransaction
        val oldName = exercises.get(we.exerciseId)?.name.orEmpty()
        val routineItem = routineItemFor(weId)
        val units = settings.settings.first().unitSystem
        val all = workouts.sets(we.id).sortedBy { it.setIndex }
        val done = all.filter { it.completedAt != null }
        val open = all.filter { it.completedAt == null }

        // The slot the new exercise goes into.
        val slotId = if (done.isEmpty()) we.id else {
            workouts.shiftExercisesAfter(we.workoutId, we.sortOrder)
            val id = workouts.insertExercise(we.copy(id = 0, sortOrder = we.sortOrder + 1, suggestion = "", deloadSuggested = false, previousWeights = ""))
            workouts.moveSets(open.map { it.id }, id)
            id
        }

        // Weights per position in the original set list.
        val weights: List<Double>
        val reason: String
        var stalled = false
        var previous = ""
        if (routineItem != null) {
            val p = routinePrefill(routineItem.copy(exercise = newEx), units, useStartWeights = false)
            weights = all.indices.map { i -> p.suggestion.sets.getOrNull(i)?.first ?: p.suggestion.sets.lastOrNull()?.first ?: 0.0 }
            reason = listOfNotNull("Swapped from $oldName", p.suggestion.reason).joinToString(". ")
            stalled = p.stalled; previous = p.previousWeights
        } else {
            val last = workouts.lastSets(newEx.id).filter { !it.isWarmup }
            weights = all.indices.map { i -> (last.getOrNull(i) ?: last.lastOrNull())?.weightKg ?: 0.0 }
            reason = "Swapped from $oldName" + if (last.isEmpty()) " (no history yet)" else ": last time's weights"
        }
        open.forEach { s -> workouts.setWeight(s.id, if (s.isWarmup) 0.0 else weights[all.indexOf(s)]) }
        workouts.workoutExercise(slotId)?.let { slot ->
            workouts.updateExercise(slot.copy(exerciseId = newEx.id, suggestion = reason, deloadSuggested = stalled, previousWeights = previous))
        }
        if (updateRoutine && routineItem != null) routines.updateItems(listOf(routineItem.item.copy(exerciseId = newEx.id)))
    }

    /**
     * Inserts warm-up sets ramping to the first working set (#15), replacing warm-ups not yet done.
     * Barbell lifts round to loadable plates and start with the empty bar; others round to
     * 2.5 kg / 5 lb. Returns how many were added (0 when the working weight is still 0).
     */
    suspend fun addWarmups(weId: Long, scheme: List<WarmupStep>? = null): Int = db.withTransaction {
        val we = workouts.workoutExercise(weId) ?: return@withTransaction 0
        val ex = exercises.get(we.exerciseId) ?: return@withTransaction 0
        val s = settings.settings.first()
        val imperial = s.unitSystem == UnitSystem.IMPERIAL
        workouts.sets(weId).filter { it.isWarmup && it.completedAt == null }.forEach { workouts.deleteSet(it) }
        val sets = workouts.sets(weId).sortedBy { it.setIndex }
        val work = sets.firstOrNull { !it.isWarmup }?.weightKg ?: 0.0
        // Barbells and bar machines (Smith) start with the empty bar and round to loadable plates.
        val bar = if (Warmups.usesBar(ex)) ex.barKg ?: s.barbell.bar(imperial) else null
        val ramp = BarbellMath.warmups(
            work, scheme ?: Warmups.scheme(we.warmups, s.barbell.warmups) ?: s.barbell.warmups, bar, s.barbell.plates(imperial),
            if (imperial) 5 * Progression.LB else 2.5,
        )
        if (ramp.isEmpty()) return@withTransaction 0
        // Order: warm-ups already done, the new ramp, then the working sets.
        val doneWarm = sets.filter { it.isWarmup }
        val working = sets.filter { !it.isWarmup }
        doneWarm.forEachIndexed { i, set -> workouts.updateSet(set.copy(setIndex = i)) }
        working.forEachIndexed { i, set -> workouts.updateSet(set.copy(setIndex = doneWarm.size + ramp.size + i)) }
        workouts.insertSets(ramp.mapIndexed { i, (kg, reps) ->
            WorkoutSet(workoutExerciseId = weId, setIndex = doneWarm.size + i, weightKg = kg, reps = reps, isWarmup = true)
        })
        ramp.size
    }

    /** Puts last time's weights back (ignore the suggestion). */
    suspend fun useLastWeights(we: WorkoutExercise) = db.withTransaction {
        val prev = we.previousWeights.split(",").map { it.toDoubleOrNull() }
        workouts.sets(we.id).filter { !it.isWarmup && it.completedAt == null }.forEachIndexed { i, set ->
            prev.getOrNull(i)?.let { workouts.setWeight(set.id, it) }
        }
        workouts.setSuggestion(we.id, "Using last time's weights", we.deloadSuggested)
    }

    /** Deload: same weights as last time, half the working sets. */
    suspend fun applyDeload(we: WorkoutExercise) = db.withTransaction {
        val prev = we.previousWeights.split(",").map { it.toDoubleOrNull() }
        val working = workouts.sets(we.id).filter { !it.isWarmup && it.completedAt == null }
        val keep = Progression.deloadSetCount(working.size)
        working.forEachIndexed { i, set ->
            if (i >= keep) workouts.deleteSet(set) else prev.getOrNull(i)?.let { workouts.setWeight(set.id, it) }
        }
        workouts.setSuggestion(we.id, "Deload: last time's weights, $keep set${if (keep == 1) "" else "s"}", false)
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

    // ---- editing finished workouts (#13) ----

    /** "Previous" for a workout being edited: the last time before it, not the workout itself. */
    suspend fun lastSetsBefore(exerciseId: Long, before: Long) = workouts.lastSetsBefore(exerciseId, before)

    /**
     * A finished workout to fill in afterwards (done without the phone). Uses the routine's
     * exercises and targets when one is given.
     */
    suspend fun createPastWorkout(routineId: Long?, start: Long, durationMs: Long = 3_600_000): Long = db.withTransaction {
        val routine = routineId?.let { routines.get(it) }
        val id = workouts.insert(Workout(startedAt = start, endedAt = start + durationMs, routineId = routine?.id, name = routine?.name ?: "Workout"))
        val units = settings.settings.first().unitSystem
        routine?.let { r -> routines.itemsFull(r.id).forEach { item -> addFromRoutine(id, item, units) } }
        id
    }

    /** Moves a finished workout in time and sets its length. */
    suspend fun setWorkoutTimes(id: Long, start: Long, durationMs: Long) {
        val w = workouts.get(id) ?: return
        workouts.update(w.copy(startedAt = start, endedAt = start + durationMs.coerceAtLeast(60_000)))
    }

    /**
     * Finishes an edit: sets entered but not ticked count as done, empty sets and exercises go,
     * and Health Connect gets the new version. Records, charts, suggestions and plan completion
     * are all computed from the stored sets, so they follow automatically.
     * Returns false (and deletes the workout) if nothing is left.
     */
    suspend fun saveEdits(id: Long, now: Long = System.currentTimeMillis()): Boolean {
        val kept = db.withTransaction {
            val full = workouts.full(id) ?: return@withTransaction false
            val w = full.workout
            val end = w.endedAt ?: now
            full.exercises.flatMap { it.sets }.forEach { s ->
                when {
                    s.reps <= 0 && s.weightKg <= 0.0 -> workouts.deleteSet(s)
                    s.completedAt == null -> workouts.setCompleted(s.id, end)
                }
            }
            workouts.deleteEmptyExercises(id)
            if (workouts.full(id)?.exercises.isNullOrEmpty()) { workouts.delete(w); return@withTransaction false }
            true
        }
        if (kept) workouts.get(id)?.let { health.writeStrengthWorkout(it, version = now) } else health.deleteStrengthWorkout(id)
        return kept
    }

    suspend fun discardWorkout(id: Long) { workouts.get(id)?.let { workouts.delete(it) } }
    suspend fun deleteWorkout(id: Long) {
        workouts.get(id)?.let { workouts.delete(it); health.deleteStrengthWorkout(it.id) }
    }
}
