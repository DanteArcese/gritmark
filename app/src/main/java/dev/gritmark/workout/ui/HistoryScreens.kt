package dev.gritmark.workout.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.components.EmptyState
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.components.StatBlock
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.Units
import dev.gritmark.workout.data.PersonalRecordCalculator
import dev.gritmark.workout.data.WorkoutFull
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel @Inject constructor(private val repo: WorkoutRepository, settings: SettingsRepository) : ViewModel() {
    val items = repo.observeHistory().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val routines = repo.observeRoutines().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** A finished workout ending now; its date, time and length are set in the editor. */
    fun logPast(routineId: Long?, then: (Long) -> Unit) = viewModelScope.launch {
        val id = repo.createPastWorkout(routineId, System.currentTimeMillis() - 3_600_000)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { then(id) } // navigation must be on the main thread
    }
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
}

@Composable
fun WorkoutHistoryScreen(nav: NavController, vm: HistoryViewModel = hiltViewModel()) {
    val items by vm.items.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val routines by vm.routines.collectAsStateWithLifecycle()
    var logPast by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { BackTopBar("Workout history", { nav.popBackStack() }) },
        floatingActionButton = {
            androidx.compose.material3.ExtendedFloatingActionButton(onClick = { logPast = true }, modifier = Modifier.testTag("log-past"), icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Log past workout") })
        },
    ) { p ->
        val list = items ?: return@Scaffold
        if (list.isEmpty()) { EmptyState("No workouts yet", "Finished workouts show up here. Did one without the phone? Log it with the button below.", Modifier.padding(p)); return@Scaffold }
        LazyColumn(Modifier.fillMaxSize().padding(p)) {
            items(list, key = { it.id }) { w ->
                val dur = ((w.endedAt ?: w.startedAt) - w.startedAt) / 1000
                ListItem(
                    headlineContent = { Text(w.name) },
                    overlineContent = { Text(Dates.day(w.startedAt)) },
                    supportingContent = {
                        Text("${Format.clock(dur)} · ${w.exerciseCount} exercises · ${w.setCount} sets · ${Format.weight(w.volumeKg, s.unitSystem)}")
                    },
                    modifier = Modifier.clickable { nav.navigate(WorkoutDetailRoute(w.id)) },
                )
                HorizontalDivider()
            }
        }
    }
    if (logPast) AlertDialog(
        onDismissRequest = { logPast = false },
        title = { Text("Log a past workout") },
        text = {
            androidx.compose.foundation.layout.Column {
                Text("Start from a routine or from scratch. You'll set the date, time and sets next.", style = MaterialTheme.typography.bodySmall)
                ListItem(headlineContent = { Text("Empty workout") }, modifier = Modifier.clickable { logPast = false; vm.logPast(null) { nav.navigate(WorkoutEditRoute(it)) } })
                routines.forEach { r ->
                    ListItem(headlineContent = { Text(r.name) }, modifier = Modifier.clickable { logPast = false; vm.logPast(r.id) { nav.navigate(WorkoutEditRoute(it)) } })
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { logPast = false }) { Text("Cancel") } },
    )
}

@HiltViewModel
class WorkoutDetailViewModel @Inject constructor(
    private val repo: WorkoutRepository,
    settings: SettingsRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val id = handle.toRoute<WorkoutDetailRoute>().id
    val workout = repo.observeWorkout(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    /** exerciseId → PR labels earned in this workout. */
    val records = MutableStateFlow<Map<Long, List<String>>>(emptyMap())

    init {
        // Recomputed whenever the workout changes (e.g. after editing it).
        viewModelScope.launch {
            repo.observeWorkout(id).collect { w ->
                w ?: return@collect
                records.value = w.exercises.associate { e ->
                    val history = repo.observeExerciseHistory(e.exercise.id).first().filter { it.workoutStartedAt <= w.workout.startedAt }
                    e.exercise.id to PersonalRecordCalculator.newRecords(history, id)
                }
            }
        }
    }

    fun delete(then: () -> Unit) = viewModelScope.launch { repo.deleteWorkout(id); then() }
}

@Composable
fun WorkoutDetailScreen(nav: NavController, vm: WorkoutDetailViewModel = hiltViewModel()) {
    val w by vm.workout.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val records by vm.records.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        BackTopBar(w?.workout?.name ?: "Workout", { nav.popBackStack() }) {
            IconButton(onClick = { nav.navigate(WorkoutEditRoute(vm.id)) }) { Icon(Icons.Filled.Edit, "Edit workout") }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete workout") }
        }
    }) { p ->
        val full = w ?: return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { WorkoutStats(full, s) }
            items(full.ordered, key = { it.item.id }) { b ->
                SectionCard(null) {
                    Text(
                        b.exercise.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { nav.navigate(ExerciseDetailRoute(b.exercise.id)) },
                    )
                    records[b.exercise.id].orEmpty().let { prs ->
                        if (prs.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            prs.forEach { AssistChip(onClick = {}, label = { Text(it) }, leadingIcon = { Icon(Icons.Filled.EmojiEvents, null) }) }
                        }
                    }
                    if (b.item.notes.isNotBlank()) Text(b.item.notes, style = MaterialTheme.typography.bodySmall)
                    var n = 0
                    b.sets.forEach { set ->
                        val label = if (set.isWarmup) "W" else (++n).toString()
                        val rpe = set.rpe?.let { " @ RPE ${Format.number(it)}" } ?: ""
                        Text("$label   ${Format.weight(set.weightKg, s.unitSystem)} × ${set.reps}$rpe", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (full.workout.notes.isNotBlank()) item { SectionCard("Notes") { Text(full.workout.notes) } }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete workout?") },
        text = { Text("This removes it from your history and personal records.") },
        confirmButton = { TextButton(onClick = { vm.delete { nav.popBackStack() } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun WorkoutStats(full: WorkoutFull, s: UserSettings) {
    val sets = full.exercises.flatMap { it.sets }
    val vol = sets.filter { !it.isWarmup }.sumOf { it.weightKg * it.reps }
    val dur = ((full.workout.endedAt ?: System.currentTimeMillis()) - full.workout.startedAt) / 1000
    SectionCard(Dates.dayYear(full.workout.startedAt) + " · " + Dates.time(full.workout.startedAt)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            StatBlock("Duration", Format.clock(dur))
            StatBlock("Sets", sets.size.toString())
            StatBlock("Volume", "${Format.number(Units.weightFromKg(vol, s.unitSystem), 0)} ${Units.weightUnit(s.unitSystem)}")
        }
    }
}
