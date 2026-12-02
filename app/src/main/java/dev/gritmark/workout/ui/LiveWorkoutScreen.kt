package dev.gritmark.workout.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import dev.gritmark.core.ui.components.EmptyState
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.core.units.Units
import dev.gritmark.workout.data.WorkoutExerciseWithSets
import dev.gritmark.workout.data.WorkoutFull
import dev.gritmark.workout.data.WorkoutSet
import dev.gritmark.workout.rest.RestState
import dev.gritmark.workout.rest.RestTimer
import kotlinx.coroutines.delay

@Composable
fun LiveWorkoutScreen(nav: NavController, vm: LiveWorkoutViewModel = hiltViewModel()) {
    val full by vm.workout.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val previous by vm.previous.collectAsStateWithLifecycle()
    val rest by vm.restTimer.state.collectAsStateWithLifecycle()
    var confirmFinish by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }

    // Rest alerts need the notification permission on Android 13+.
    val context = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && !RestTimer.canNotify(context)) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val w = full
    if (w == null) return
    if (w === LiveWorkoutViewModel.NoWorkout) {
        Scaffold(topBar = { BackTopBar("Workout", { nav.popBackStack() }) }) { p ->
            EmptyState(if (vm.editing) "Workout not found" else "No workout in progress", if (vm.editing) "It may have been deleted." else "Start one from the Train tab.", Modifier.padding(p))
        }
        return
    }
    val editing = vm.editing
    androidx.activity.compose.BackHandler(enabled = editing) { vm.saveEdits(w.workout.id) { nav.popBackStack() } }
    val blocks = w.ordered
    LaunchedEffect(blocks.map { it.exercise.id }, w.workout.startedAt) {
        vm.ensurePrevious(blocks.map { it.exercise.id }, before = if (editing) w.workout.startedAt else null)
    }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }

    Scaffold(
        topBar = {
            if (editing) BackTopBar("Edit: ${w.workout.name}", { vm.saveEdits(w.workout.id) { nav.popBackStack() } }) {
                Button(onClick = { vm.saveEdits(w.workout.id) { nav.popBackStack() } }, modifier = Modifier.padding(end = 8.dp)) { Text("Done") }
            } else BackTopBar(w.workout.name, { nav.popBackStack() }) {
                Text(Format.clock((now - w.workout.startedAt) / 1000), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 8.dp))
                Button(onClick = { confirmFinish = true }, modifier = Modifier.padding(end = 8.dp)) { Text("Finish") }
            }
        },
        bottomBar = { if (!editing) rest?.let { RestBar(it, now, onAdjust = vm.restTimer::adjust, onSkip = vm.restTimer::cancel) } },
    ) { p ->
        LazyColumn(
            Modifier.fillMaxSize().padding(p).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (editing) item { WhenCard(w, vm) }
            itemsIndexed(blocks, key = { _, b -> b.item.id }) { i, block ->
                // In a superset, rest only after the last exercise of the run.
                val next = blocks.getOrNull(i + 1)?.takeIf { block.item.supersetWithNext }
                val inSuperset = next != null || blocks.getOrNull(i - 1)?.item?.supersetWithNext == true
                ExerciseBlock(block, previous[block.exercise.id].orEmpty(), settings.unitSystem, vm, supersetNext = next?.exercise?.name, inSuperset = inSuperset,
                    onSwap = { nav.navigate(SwapExerciseRoute(block.item.id)) })
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { nav.navigate(ExerciseLibraryRoute(pickForWorkout = w.workout.id)) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Add, null); androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp)); Text("Add exercise")
                    }
                    var notes by remember(w.workout.id) { mutableStateOf(w.workout.notes) }
                    OutlinedTextField(notes, { notes = it; vm.setNotes(w, it) }, label = { Text("Workout notes") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { rename = true }) { Text("Rename") }
                        TextButton(onClick = { confirmDiscard = true }) { Text(if (editing) "Delete workout" else "Discard workout", color = MaterialTheme.colorScheme.error) }
                    }
                    Spacer80()
                }
            }
        }
    }

    if (confirmFinish) {
        val unticked = blocks.sumOf { b -> b.sets.count { it.completedAt == null } }
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish workout?") },
            text = { Text(if (unticked > 0) "$unticked unticked set(s) will be dropped." else "Nice work.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmFinish = false
                    vm.finish(w.workout.id) { id ->
                        nav.popBackStack()
                        if (id != null) nav.navigate(WorkoutDetailRoute(id))
                    }
                }) { Text("Finish") }
            },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
        )
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text(if (editing) "Delete workout?" else "Discard workout?") },
        text = { Text("Everything logged in this workout will be deleted.") },
        confirmButton = {
            TextButton(onClick = {
                confirmDiscard = false
                if (editing) vm.deleteWorkout(w.workout.id) { nav.popBackStack(); nav.popBackStack() } else vm.discard(w.workout.id) { nav.popBackStack() }
            }) { Text(if (editing) "Delete" else "Discard") }
        },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Cancel") } },
    )
    if (rename) NameDialog("Rename workout", w.workout.name, { rename = false }) { vm.rename(w, it); rename = false }
}

@Composable
private fun ExerciseBlock(
    block: WorkoutExerciseWithSets, previous: List<WorkoutSet>, units: UnitSystem, vm: LiveWorkoutViewModel,
    supersetNext: String? = null, inSuperset: Boolean = false, onSwap: () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var editRest by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(block.item.notes.isNotBlank()) }
    val prevWork = previous.filter { !it.isWarmup }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(block.exercise.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Exercise options") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Notes") }, onClick = { showNotes = true; menu = false })
                        DropdownMenuItem({ Text("Rest: ${block.item.restSeconds}s") }, onClick = { editRest = true; menu = false })
                        DropdownMenuItem({ Text("Swap exercise") }, onClick = { menu = false; onSwap() })
                        DropdownMenuItem({ Text("Add warm-ups") }, onClick = {
                            menu = false
                            vm.addWarmups(block.item) { n ->
                                if (n == 0) android.widget.Toast.makeText(context, "Enter the first working set's weight first", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        })
                        DropdownMenuItem({ Text("Remove exercise") }, onClick = { vm.removeExercise(block.item); menu = false })
                    }
                }
            }
            if (inSuperset) Text(
                if (supersetNext != null) "Superset → next: $supersetNext (no rest)" else "Superset · rest after this one",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary,
            )
            if (block.item.suggestion.isNotBlank() || block.item.deloadSuggested) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    if (block.item.suggestion.isNotBlank()) Text(block.item.suggestion, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
                    if (block.item.deloadSuggested) Text("No progress in the last 2 sessions. A lighter day can help: last time's weights, half the sets.", style = MaterialTheme.typography.bodySmall)
                    Row {
                        if (block.item.suggestion.startsWith("+") && block.item.previousWeights.isNotBlank()) TextButton(onClick = { vm.useLastWeights(block.item) }) { Text("Use last time's weights") }
                        if (block.item.deloadSuggested) TextButton(onClick = { vm.applyDeload(block.item) }) { Text("Deload today") }
                    }
                }
            }
            if (showNotes) {
                var notes by remember(block.item.id) { mutableStateOf(block.item.notes) }
                OutlinedTextField(notes, { notes = it; vm.setExerciseNotes(block.item, it) }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                HeaderCell("Set", 0.6f); HeaderCell("Previous", 1.6f); HeaderCell(Units.weightUnit(units), 1.1f)
                HeaderCell("Reps", 0.9f); HeaderCell("RPE", 0.8f); HeaderCell("", 0.8f)
            }
            var workNo = 0
            block.sets.forEach { s ->
                val label = if (s.isWarmup) "W" else (++workNo).toString()
                val prev = if (s.isWarmup) null else prevWork.getOrNull(workNo - 1)
                SetRow(s, label, prev, units, if (supersetNext != null) 0 else block.item.restSeconds, vm, barbell = dev.gritmark.workout.data.Warmups.usesBar(block.exercise), barKg = block.exercise.barKg)
            }
            TextButton(onClick = { vm.addSet(block.item) }) { Icon(Icons.Filled.Add, null); Text("Add set") }
        }
    }
    if (editRest) dev.gritmark.core.ui.components.NumberInputDialog(
        "Rest between sets", "seconds", block.item.restSeconds.toString(), { editRest = false },
    ) { vm.setExerciseRest(block.item, it.toInt().coerceIn(0, 900)); editRest = false }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.HeaderCell(text: String, weight: Float) =
    Text(text, Modifier.weight(weight), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun SetRow(s: WorkoutSet, label: String, prev: WorkoutSet?, units: UnitSystem, restSeconds: Int, vm: LiveWorkoutViewModel, barbell: Boolean = false, barKg: Double? = null) {
    val done = s.completedAt != null
    var menu by remember { mutableStateOf(false) }
    var plates by remember { mutableStateOf(false) }
    var weightText by remember(s.id) { mutableStateOf(if (s.weightKg == 0.0) "" else Format.number(Units.weightFromKg(s.weightKg, units), 2)) }
    var repsText by remember(s.id) { mutableStateOf(if (s.reps == 0) "" else s.reps.toString()) }
    var rpeText by remember(s.id) { mutableStateOf(s.rpe?.let { Format.number(it) } ?: "") }
    val bg = if (done) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh

    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).background(bg, RoundedCornerShape(8.dp)).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(0.6f), contentAlignment = Alignment.Center) {
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                color = if (s.isWarmup) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clickable { menu = true }.padding(8.dp),
            )
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(if (s.isWarmup) "Mark as working set" else "Mark as warm-up") }, onClick = { vm.setWarmup(s, !s.isWarmup); menu = false })
                if (barbell) DropdownMenuItem({ Text("Plates for this set") }, onClick = { plates = true; menu = false })
                DropdownMenuItem({ Text("Delete set") }, onClick = { vm.deleteSet(s); menu = false })
            }
        }
        Text(
            (prev?.let { "${Format.number(Units.weightFromKg(it.weightKg, units))} × ${it.reps}" } ?: "—") +
                (s.targetLabel?.let { "\n→ $it" } ?: ""),
            Modifier.weight(1.6f).clickable(enabled = prev != null && !done) {
                prev ?: return@clickable
                weightText = Format.number(Units.weightFromKg(prev.weightKg, units), 2); repsText = prev.reps.toString()
                vm.copyPrevious(s, prev)
            },
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CellField(weightText, Modifier.weight(1.1f), KeyboardType.Decimal) { t ->
            weightText = t
            val v = t.replace(',', '.').toDoubleOrNull() ?: if (t.isEmpty()) 0.0 else return@CellField
            vm.setWeight(s, Units.weightToKg(v, units))
        }
        CellField(repsText, Modifier.weight(0.9f), KeyboardType.Number) { t ->
            repsText = t.filter(Char::isDigit).take(3)
            vm.setReps(s, repsText.toIntOrNull() ?: 0)
        }
        CellField(rpeText, Modifier.weight(0.8f), KeyboardType.Decimal) { t ->
            rpeText = t
            val v = t.replace(',', '.').toDoubleOrNull()
            if (t.isEmpty() || (v != null && v in 1.0..10.0)) vm.setRpe(s, v)
        }
        if (plates) {
            val settings by vm.settings.collectAsStateWithLifecycle()
            PlateDialog(s.weightKg, settings.barbell, units, barKg) { plates = false }
        }
        Box(Modifier.weight(0.8f), contentAlignment = Alignment.Center) {
            FilledIconToggleButton(checked = done, onCheckedChange = { vm.toggleDone(s, restSeconds) }) {
                Icon(Icons.Filled.Check, if (done) "Untick set" else "Complete set")
            }
        }
    }
}

@Composable
private fun CellField(value: String, modifier: Modifier, type: KeyboardType, onChange: (String) -> Unit) {
    // Selecting everything on focus means typing replaces the prefilled number instead of appending.
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    var justFocused by remember { mutableStateOf(false) }
    if (field.text != value) field = field.copy(text = value, selection = TextRange(value.length))
    Surface(modifier.padding(horizontal = 3.dp), shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surface) {
        BasicTextField(
            value = field,
            onValueChange = { v ->
                if (v.text.length > 7) return@BasicTextField
                // The tap that focused the field also moves the cursor; keep the select-all instead.
                if (justFocused && v.text == field.text) { justFocused = false; return@BasicTextField }
                justFocused = false
                field = v
                if (v.text != value) onChange(v.text)
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(keyboardType = type),
            modifier = Modifier.padding(vertical = 8.dp).onFocusChanged { f ->
                if (f.isFocused) { field = field.copy(selection = TextRange(0, field.text.length)); justFocused = true }
            },
        )
    }
}

@Composable
private fun RestBar(rest: RestState, now: Long, onAdjust: (Int) -> Unit, onSkip: () -> Unit) {
    val left = ((rest.endsAt - now) / 1000).coerceAtLeast(0)
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            LinearProgressIndicator(
                progress = { (left.toFloat() / rest.totalSeconds).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Text("Rest ${Format.clock(left)}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { onAdjust(-15) }) { Text("−15") }
                TextButton(onClick = { onAdjust(15) }) { Text("+15") }
                IconButton(onClick = onSkip) { Icon(Icons.Filled.Close, "Skip rest") }
            }
        }
    }
}


/** Editing a finished workout: when it happened and how long it took. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun WhenCard(w: WorkoutFull, vm: LiveWorkoutViewModel) {
    val start = w.workout.startedAt
    val durationMin = (((w.workout.endedAt ?: start) - start) / 60_000).coerceAtLeast(1)
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var minutes by remember(w.workout.id) { mutableStateOf(durationMin.toString()) }
    val zone = java.time.ZoneId.systemDefault()
    val at = java.time.Instant.ofEpochMilli(start).atZone(zone)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Changes save as you go. Sets you fill in count as done; empty ones are dropped when you tap Done.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { pickDate = true }) { Text(dev.gritmark.core.time.Dates.dayYear(start)) }
                TextButton(onClick = { pickTime = true }) { Text(dev.gritmark.core.time.Dates.time(start)) }
                OutlinedTextField(
                    minutes, { t ->
                        minutes = t.filter(Char::isDigit).take(3)
                        minutes.toLongOrNull()?.takeIf { it > 0 }?.let { vm.setTimes(w, start, it * 60_000) }
                    },
                    label = { Text("Minutes") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        }
    }
    if (pickDate) {
        val state = androidx.compose.material3.rememberDatePickerState(initialSelectedDateMillis = at.toLocalDate().toEpochDay() * 86_400_000)
        androidx.compose.material3.DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        val d = java.time.LocalDate.ofEpochDay(ms / 86_400_000)
                        vm.setTimes(w, d.atTime(at.toLocalTime()).atZone(zone).toInstant().toEpochMilli(), durationMin * 60_000)
                    }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { androidx.compose.material3.DatePicker(state) }
    }
    if (pickTime) {
        val is24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
        val state = androidx.compose.material3.rememberTimePickerState(at.hour, at.minute, is24)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            text = { androidx.compose.material3.TimePicker(state) },
            confirmButton = {
                TextButton(onClick = {
                    vm.setTimes(w, at.toLocalDate().atTime(state.hour, state.minute).atZone(zone).toInstant().toEpochMilli(), durationMin * 60_000)
                    pickTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
        )
    }
}

/** Plates per side for a barbell weight, using the bar and plates from Settings (#15). */
@Composable
fun PlateDialog(weightKg: Double, setup: dev.gritmark.workout.data.BarbellSetup, units: UnitSystem, barKg: Double? = null, onDismiss: () -> Unit) {
    val imperial = units == UnitSystem.IMPERIAL
    var text by remember { mutableStateOf(if (weightKg > 0) Format.number(Units.weightFromKg(weightKg, units), 2) else "") }
    val kg = text.replace(',', '.').toDoubleOrNull()?.let { Units.weightToKg(it, units) }
    val bar = barKg ?: setup.bar(imperial)
    fun w(x: Double) = Format.weight(x, units)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Plates") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it }, label = { Text("Total (${Units.weightUnit(units)})") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (kg != null) {
                    val load = dev.gritmark.workout.data.BarbellMath.plates(kg, bar, setup.plates(imperial))
                    Text("Bar ${w(bar)}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (load.perSide.isEmpty()) "No plates" else "Each side: " + load.perSide.joinToString(" + ") { Format.number(Units.weightFromKg(it, units), 2) } + " ${Units.weightUnit(units)}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (!load.exact) Text("Closest you can load: ${w(load.totalKg)}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Text("Bar and plates are set in Settings → Barbell.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
