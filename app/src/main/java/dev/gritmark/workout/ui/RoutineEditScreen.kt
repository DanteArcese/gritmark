package dev.gritmark.workout.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.workout.data.Routine
import dev.gritmark.workout.data.RoutineExercise
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RoutineEditViewModel @Inject constructor(private val repo: WorkoutRepository, handle: SavedStateHandle) : ViewModel() {
    val id = handle.toRoute<RoutineEditRoute>().id
    val routine = repo.observeRoutine(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val items = repo.observeRoutineItems(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun update(r: Routine) = viewModelScope.launch { repo.updateRoutine(r) }
    fun updateItem(i: RoutineExercise) = viewModelScope.launch { repo.updateRoutineItem(i) }
    fun remove(i: RoutineExercise) = viewModelScope.launch { repo.removeRoutineItem(i) }
    fun move(from: Int, to: Int) = viewModelScope.launch { repo.moveRoutineItem(id, from, to) }
    fun delete(then: () -> Unit) = viewModelScope.launch { repo.deleteRoutine(id); then() }
}

@Composable
fun RoutineEditScreen(nav: NavController, vm: RoutineEditViewModel = hiltViewModel()) {
    val routine by vm.routine.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<RoutineExercise?>(null) }
    val r = routine

    Scaffold(
        topBar = {
            BackTopBar(r?.name ?: "Routine", { nav.popBackStack() }) {
                TextButton(onClick = { rename = true }) { Text("Rename") }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete routine") }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { nav.navigate(ExerciseLibraryRoute(pickForRoutine = vm.id)) },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Add exercise") },
            )
        },
    ) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                var notes by remember(r?.id) { mutableStateOf(r?.notes ?: "") }
                OutlinedTextField(
                    notes, { notes = it; r?.let { rr -> vm.update(rr.copy(notes = it)) } },
                    label = { Text("Notes") }, modifier = Modifier.fillMaxWidth(),
                )
            }
            itemsIndexed(items, key = { _, it -> it.item.id }) { idx, row ->
                SectionCard(null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.exercise.name, style = MaterialTheme.typography.titleMedium)
                            val i = row.item
                            val reps = if (i.targetRepsMin == i.targetRepsMax) "${i.targetRepsMin}" else "${i.targetRepsMin}–${i.targetRepsMax}"
                            Text("${i.targetSets} × $reps · rest ${i.restSeconds}s", style = MaterialTheme.typography.bodyMedium)
                        }
                        IconButton(enabled = idx > 0, onClick = { vm.move(idx, idx - 1) }) { Icon(Icons.Filled.KeyboardArrowUp, "Move up") }
                        IconButton(enabled = idx < items.lastIndex, onClick = { vm.move(idx, idx + 1) }) { Icon(Icons.Filled.KeyboardArrowDown, "Move down") }
                    }
                    Row {
                        TextButton(onClick = { editing = row.item }) { Text("Targets") }
                        TextButton(onClick = { vm.remove(row.item) }) { Text("Remove") }
                    }
                }
            }
            item { Spacer80() }
        }
    }

    if (rename && r != null) NameDialog("Rename routine", r.name, { rename = false }) { vm.update(r.copy(name = it)); rename = false }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete routine?") },
        text = { Text("Past workouts started from it are kept.") },
        confirmButton = { TextButton(onClick = { vm.delete { nav.popBackStack() } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
    editing?.let { item -> TargetsDialog(item, { editing = null }) { vm.updateItem(it); editing = null } }
}

@Composable
fun Spacer80() = androidx.compose.foundation.layout.Spacer(Modifier.padding(40.dp))

@Composable
private fun TargetsDialog(item: RoutineExercise, onDismiss: () -> Unit, onSave: (RoutineExercise) -> Unit) {
    var sets by remember { mutableStateOf(item.targetSets.toString()) }
    var min by remember { mutableStateOf(item.targetRepsMin.toString()) }
    var max by remember { mutableStateOf(item.targetRepsMax.toString()) }
    var rest by remember { mutableStateOf(item.restSeconds.toString()) }
    val s = sets.toIntOrNull(); val a = min.toIntOrNull(); val b = max.toIntOrNull(); val rs = rest.toIntOrNull()
    val valid = s != null && s in 1..20 && a != null && b != null && a in 1..100 && b >= a && rs != null && rs in 0..900
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Targets") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IntField("Sets", sets) { sets = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IntField("Reps min", min, Modifier.weight(1f)) { min = it }
                    IntField("Reps max", max, Modifier.weight(1f)) { max = it }
                }
                IntField("Rest (seconds)", rest) { rest = it }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(item.copy(targetSets = s!!, targetRepsMin = a!!, targetRepsMax = b!!, restSeconds = rs!!)) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun IntField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { v -> onChange(v.filter(Char::isDigit).take(4)) },
        label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
    )
}
