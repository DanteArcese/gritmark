package dev.gritmark.workout.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.workout.data.WorkoutExercise
import dev.gritmark.workout.data.WorkoutFull
import dev.gritmark.workout.data.WorkoutRepository
import dev.gritmark.workout.data.WorkoutSet
import dev.gritmark.workout.rest.RestTimer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LiveWorkoutViewModel @Inject constructor(
    private val repo: WorkoutRepository,
    settingsRepo: SettingsRepository,
    val restTimer: RestTimer,
    handle: androidx.lifecycle.SavedStateHandle,
) : ViewModel() {
    /** Set when editing a finished workout (WorkoutEditRoute); null for the workout in progress. */
    val editId: Long? = handle.get<Long>("id")
    val editing get() = editId != null

    val settings = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    /** null = still loading; [NoWorkout] = nothing active. */
    val workout = (if (editId != null) repo.observeWorkout(editId).map { it ?: NoWorkout } else repo.observeActiveWorkout()
        .flatMapLatest { w -> if (w == null) flowOf(NoWorkout) else repo.observeWorkout(w.id) })
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** exerciseId → sets from the last time it was done. */
    val previous = MutableStateFlow<Map<Long, List<WorkoutSet>>>(emptyMap())

    fun ensurePrevious(exerciseIds: Collection<Long>, before: Long? = null) {
        val missing = exerciseIds.filter { it !in previous.value }
        if (missing.isEmpty()) return
        viewModelScope.launch {
            previous.value = previous.value + missing.associateWith { if (before != null) repo.lastSetsBefore(it, before) else repo.lastSets(it) }
        }
    }

    fun setTimes(full: WorkoutFull, start: Long, durationMs: Long) = viewModelScope.launch {
        repo.setWorkoutTimes(full.workout.id, start, durationMs)
        previous.value = emptyMap() // "previous" depends on the date
    }
    fun saveEdits(id: Long, then: (Boolean) -> Unit) = viewModelScope.launch { val kept = repo.saveEdits(id); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { then(kept) } }
    fun deleteWorkout(id: Long, then: () -> Unit) = viewModelScope.launch { repo.deleteWorkout(id); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { then() } }

    fun setWeight(s: WorkoutSet, kg: Double) = viewModelScope.launch {
        repo.setWeight(s.id, kg)
        if (!s.isWarmup) repo.refreshWarmups(s.id, s.workoutExerciseId) // automatic warm-ups follow set 1 (#28)
    }
    fun setReps(s: WorkoutSet, reps: Int) = viewModelScope.launch { repo.setReps(s.id, reps) }
    fun setRpe(s: WorkoutSet, rpe: Double?) = viewModelScope.launch { repo.setRpe(s.id, rpe) }
    fun setWarmup(s: WorkoutSet, warm: Boolean) = viewModelScope.launch { repo.setWarmup(s.id, warm) }
    fun copyPrevious(s: WorkoutSet, prev: WorkoutSet) = viewModelScope.launch { repo.setWeightReps(s.id, prev.weightKg, prev.reps) }
    fun setExerciseNotes(we: WorkoutExercise, notes: String) = viewModelScope.launch { repo.setExerciseNotes(we.id, notes) }
    fun setExerciseRest(we: WorkoutExercise, rest: Int) = viewModelScope.launch { repo.setExerciseRest(we.id, rest) }
    fun useLastWeights(we: WorkoutExercise) = viewModelScope.launch { repo.useLastWeights(we) }
    fun applyDeload(we: WorkoutExercise) = viewModelScope.launch { repo.applyDeload(we) }
    fun deleteSet(s: WorkoutSet) = viewModelScope.launch { repo.deleteSet(s) }
    fun addSet(we: WorkoutExercise) = viewModelScope.launch { repo.addSet(we) }
    fun addWarmups(we: WorkoutExercise, then: (Int) -> Unit) = viewModelScope.launch { val n = repo.addWarmups(we.id); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { then(n) } }
    fun removeExercise(we: WorkoutExercise) = viewModelScope.launch { repo.removeWorkoutExercise(we) }
    fun rename(full: WorkoutFull, name: String) = viewModelScope.launch { repo.setWorkoutName(full.workout.id, name) }
    fun setNotes(full: WorkoutFull, notes: String) = viewModelScope.launch { repo.setWorkoutNotes(full.workout.id, notes) }

    fun toggleDone(s: WorkoutSet, restSeconds: Int) = viewModelScope.launch {
        if (s.completedAt == null) {
            repo.setCompleted(s.id, System.currentTimeMillis())
            if (!editing) restTimer.start(restSeconds)
        } else {
            repo.setCompleted(s.id, null)
        }
    }

    fun finish(id: Long, then: (Long?) -> Unit) = viewModelScope.launch {
        restTimer.cancel()
        then(if (repo.finishWorkout(id)) id else null)
    }

    fun discard(id: Long, then: () -> Unit) = viewModelScope.launch {
        restTimer.cancel()
        repo.discardWorkout(id)
        then()
    }

    companion object {
        val NoWorkout = WorkoutFull(dev.gritmark.workout.data.Workout(id = -1, startedAt = 0, name = ""), emptyList())
    }
}
