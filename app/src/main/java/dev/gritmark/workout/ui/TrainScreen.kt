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
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.TabTopBar
import dev.gritmark.workout.data.Routine
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TrainViewModel @Inject constructor(private val repo: WorkoutRepository) : ViewModel() {
    val routines = repo.observeRoutines().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val active = repo.observeActiveWorkout().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init { viewModelScope.launch { repo.ensureSeeded() } }

    fun start(routineId: Long?, then: () -> Unit) = viewModelScope.launch { repo.startWorkout(routineId); then() }
    fun createRoutine(name: String, then: (Long) -> Unit) = viewModelScope.launch { then(repo.createRoutine(name)) }
    fun export(out: java.io.OutputStream?, done: (String) -> Unit) = viewModelScope.launch {
        done(runCatching { out!!.use { it.write(repo.exportRoutines().toByteArray()) } }.fold({ "Routines exported" }, { "Export failed: ${it.message}" }))
    }
}

@Composable
fun TrainScreen(nav: NavController, onSettings: () -> Unit, vm: TrainViewModel = hiltViewModel()) {
    val routines by vm.routines.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    var newRoutine by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) vm.export(context.contentResolver.openOutputStream(uri)) { msg -> scope.launch { snackbar.showSnackbar(msg) } } }

    Scaffold(topBar = {
        TabTopBar("Train", onSettings) {
            IconButton(onClick = { nav.navigate(WorkoutHistoryRoute) }) { Icon(Icons.Filled.History, "History") }
            IconButton(onClick = { nav.navigate(ExerciseLibraryRoute()) }) { Icon(Icons.AutoMirrored.Filled.List, "Exercises") }
            androidx.compose.foundation.layout.Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                    androidx.compose.material3.DropdownMenuItem({ Text("Training plans") }, onClick = { menu = false; nav.navigate(dev.gritmark.plan.ui.PlansRoute) })
                    androidx.compose.material3.DropdownMenuItem({ Text("Import routines") }, onClick = { menu = false; nav.navigate(RoutineImportRoute) })
                    androidx.compose.material3.DropdownMenuItem({ Text("Import history") }, onClick = { menu = false; nav.navigate(dev.gritmark.workout.history.HistoryImportRoute) })
                    androidx.compose.material3.DropdownMenuItem({ Text("Export routines") }, enabled = routines.isNotEmpty(), onClick = {
                        menu = false; exporter.launch("gritmark-routines-${java.time.LocalDate.now()}.json")
                    })
                }
            }
        }
    }, snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) }) { p ->
        LazyColumn(
            Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                val a = active
                if (a != null) {
                    Card(
                        Modifier.fillMaxWidth().clickable { nav.navigate(LiveWorkoutRoute) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        ListItem(
                            headlineContent = { Text("${a.name} in progress") },
                            supportingContent = { Text("Started ${Dates.time(a.startedAt)} · tap to continue") },
                            leadingContent = { Icon(Icons.Filled.PlayArrow, null) },
                        )
                    }
                } else {
                    Button(onClick = { vm.start(null) { nav.navigate(LiveWorkoutRoute) } }, modifier = Modifier.fillMaxWidth()) {
                        Text("Start empty workout")
                    }
                }
            }
            item { dev.gritmark.plan.ui.TrainPlanCard(nav) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Routines", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                    TextButton(onClick = { newRoutine = true }) { Icon(Icons.Filled.Add, null); Text("New") }
                }
            }
            if (routines.isEmpty()) item {
                dev.gritmark.core.ui.components.ImportOptions(
                    dev.gritmark.core.ui.components.ImportTemplate.ROUTINES,
                    "Create a routine with New to start workouts with your exercises and targets pre-filled, or import some.",
                    onImport = { nav.navigate(RoutineImportRoute) },
                )
            }
            items(routines, key = { it.id }) { r -> RoutineCard(r, enabled = active == null, nav, vm) }
        }
    }
    if (newRoutine) NameDialog("New routine", "", onDismiss = { newRoutine = false }) { name ->
        newRoutine = false
        vm.createRoutine(name) { nav.navigate(RoutineEditRoute(it)) }
    }
}

@Composable
private fun RoutineCard(r: Routine, enabled: Boolean, nav: NavController, vm: TrainViewModel) {
    SectionCard(null) {
        Text(r.name, style = MaterialTheme.typography.titleMedium)
        if (r.notes.isNotBlank()) Text(r.notes, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = enabled, onClick = { vm.start(r.id) { nav.navigate(LiveWorkoutRoute) } }) { Text("Start") }
            OutlinedButton(onClick = { nav.navigate(RoutineEditRoute(r.id)) }) { Text("Edit") }
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
