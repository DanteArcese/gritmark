package dev.gritmark.activity.workout

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.workout.ui.SharedTextInbox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable object RunWorkoutsRoute
@Serializable data class RunWorkoutEditRoute(val id: Long = 0)
@Serializable object RunWorkoutImportRoute

fun NavGraphBuilder.runWorkoutGraph(nav: NavController) {
    composable<RunWorkoutsRoute> { RunWorkoutsScreen(nav) }
    composable<RunWorkoutEditRoute> { RunWorkoutEditScreen(nav) }
    composable<RunWorkoutImportRoute> { RunWorkoutImportScreen(nav) }
    composable<PacePlanRoute> { PacePlanScreen(nav) }
}

// ---------------------------------------------------------------- list

@HiltViewModel
class RunWorkoutsViewModel @Inject constructor(private val repo: RunWorkoutRepository, settings: SettingsRepository) : ViewModel() {
    val workouts = repo.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    fun delete(id: Long) = viewModelScope.launch { repo.delete(id) }
    fun export(out: java.io.OutputStream?, metric: Boolean) = viewModelScope.launch {
        out ?: return@launch
        val text = repo.export(null, metric)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { out.use { it.write(text.toByteArray()) } }
    }
}

@Composable
fun RunWorkoutsScreen(nav: NavController, vm: RunWorkoutsViewModel = hiltViewModel()) {
    val list by vm.workouts.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        vm.export(context.contentResolver.openOutputStream(uri), s.unitSystem == UnitSystem.METRIC)
    }
    Scaffold(
        topBar = {
            BackTopBar("Run workouts", { nav.popBackStack() }) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("New pace plan") }, onClick = { menu = false; nav.navigate(PacePlanRoute()) })
                        DropdownMenuItem({ Text("Import") }, onClick = { menu = false; nav.navigate(RunWorkoutImportRoute) })
                        DropdownMenuItem({ Text("Export all") }, enabled = !list.isNullOrEmpty(), onClick = { menu = false; exporter.launch("gritmark-run-workouts.json") })
                    }
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { nav.navigate(RunWorkoutEditRoute()) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New workout") })
        },
    ) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p)) {
            item {
                Text(
                    "Intervals, tempo runs and long runs with steps. Pick one on the Move tab before you start; Gritmark beeps, buzzes and speaks each step.",
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (list?.isEmpty() == true) item {
                SectionCard("No workouts yet") {
                    dev.gritmark.core.ui.components.ImportOptions(dev.gritmark.core.ui.components.ImportTemplate.RUN_WORKOUTS, "Create one with New workout, or import some.", onImport = { nav.navigate(RunWorkoutImportRoute) })
                }
            }
            items(list.orEmpty(), key = { it.id }) { w ->
                val def = w.def()
                ListItem(
                    headlineContent = { Text(w.name) },
                    supportingContent = { def?.let { Text(WorkoutText.summary(it, s.unitSystem), style = MaterialTheme.typography.bodySmall) } },
                    trailingContent = { IconButton(onClick = { vm.delete(w.id) }) { Icon(Icons.Filled.Delete, "Delete ${w.name}") } },
                    modifier = Modifier.clickable { nav.navigate(if (def?.plan != null) PacePlanRoute(w.id) else RunWorkoutEditRoute(w.id)) },
                )
                HorizontalDivider()
            }
            item { Spacer(Modifier.padding(40.dp)) }
        }
    }
}

// ---------------------------------------------------------------- editor

@HiltViewModel
class RunWorkoutEditViewModel @Inject constructor(
    private val repo: RunWorkoutRepository,
    private val settingsRepo: SettingsRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val id = handle.toRoute<RunWorkoutEditRoute>().id
    val name = MutableStateFlow("")
    val notes = MutableStateFlow("")
    val blocks = MutableStateFlow<List<EBlock>>(emptyList())
    /** Finish and save at the end (#35): null = Settings default. */
    val autoFinish = MutableStateFlow<Boolean?>(null)
    val problems = MutableStateFlow<List<String>>(emptyList())
    val settings = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    init {
        viewModelScope.launch {
            val u = settingsRepo.settings.first().unitSystem
            val def = if (id > 0) repo.get(id)?.def() else null
            if (def != null) { name.value = def.name; notes.value = def.notes; autoFinish.value = def.autoFinish; blocks.value = RunWorkoutEditing.toEdit(def, u) }
            else blocks.value = listOf(
                EBlock(RunWorkoutEditing.key(), null, listOf(EStep(RunWorkoutEditing.key(), StepType.WARMUP, true, "10", "easy"))),
                EBlock(RunWorkoutEditing.key(), 5, listOf(
                    EStep(RunWorkoutEditing.key(), StepType.WORK, false, "400", "interval"),
                    EStep(RunWorkoutEditing.key(), StepType.RECOVERY, true, "1:30"),
                )),
                EBlock(RunWorkoutEditing.key(), null, listOf(EStep(RunWorkoutEditing.key(), StepType.COOLDOWN, true, "10", "easy"))),
            )
        }
    }

    fun updateStep(block: Long, step: EStep) {
        blocks.value = blocks.value.map { b -> if (b.key == block) b.copy(steps = b.steps.map { if (it.key == step.key) step else it }) else b }
    }
    fun setRepeat(block: Long, n: Int) { blocks.value = blocks.value.map { if (it.key == block) it.copy(repeat = n) else it } }
    fun addStep(repeat: Boolean) {
        val k = RunWorkoutEditing::key
        blocks.value = blocks.value + if (repeat) EBlock(k(), 4, listOf(EStep(k(), StepType.WORK, false, "400"), EStep(k(), StepType.RECOVERY, true, "1:30")))
        else EBlock(k(), null, listOf(EStep(k())))
    }
    fun addInner(block: Long) {
        blocks.value = blocks.value.map { if (it.key == block) it.copy(steps = it.steps + EStep(RunWorkoutEditing.key(), StepType.RECOVERY)) else it }
    }
    fun removeStep(block: Long, step: Long) {
        blocks.value = blocks.value.mapNotNull { b ->
            if (b.key != block) b else b.copy(steps = b.steps.filter { it.key != step }).takeIf { it.steps.isNotEmpty() }
        }
    }
    fun move(block: Long, by: Int) {
        val l = blocks.value.toMutableList(); val i = l.indexOfFirst { it.key == block }; val j = i + by
        if (i < 0 || j !in l.indices) return
        l.add(j, l.removeAt(i)); blocks.value = l
    }

    fun save(done: () -> Unit) = viewModelScope.launch {
        val (def, errs) = RunWorkoutEditing.build(name.value, notes.value, blocks.value, settings.value.unitSystem, autoFinish.value)
        problems.value = errs
        if (def != null) { repo.save(id, def); done() }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RunWorkoutEditScreen(nav: NavController, vm: RunWorkoutEditViewModel = hiltViewModel()) {
    val name by vm.name.collectAsStateWithLifecycle()
    val notes by vm.notes.collectAsStateWithLifecycle()
    val blocks by vm.blocks.collectAsStateWithLifecycle()
    val problems by vm.problems.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val u = s.unitSystem
    Scaffold(topBar = {
        BackTopBar(if (vm.id > 0) "Edit workout" else "New workout", { nav.popBackStack() }) {
            TextButton(onClick = { vm.save { nav.popBackStack() } }) { Text("Save") }
        }
    }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { OutlinedTextField(name, { vm.name.value = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
            item {
                val unit = if (u == UnitSystem.METRIC) "/km" else "/mi"
                Text(
                    "Time: minutes (12), m:ss (1:30) or seconds (90 s). Distance: meters (400) or km/mi (1.5 km, 1 mi). " +
                        "Pace: a zone from your running goal, or a range like 4:50-5:00 ($unit). \"Not faster\" only warns when you go faster (easy runs).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(blocks, key = { it.key }) { b ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (b.repeat != null) {
                                Text("Repeat", style = MaterialTheme.typography.titleSmall)
                                OutlinedTextField(
                                    b.repeat.toString(), { t -> t.filter(Char::isDigit).take(2).toIntOrNull()?.let { vm.setRepeat(b.key, it) } },
                                    singleLine = true, modifier = Modifier.padding(horizontal = 8.dp).fillMaxWidth(0.25f),
                                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                                )
                                Text("times", Modifier.weight(1f))
                            } else Spacer(Modifier.weight(1f))
                            TextButton(onClick = { vm.move(b.key, -1) }) { Text("↑") }
                            TextButton(onClick = { vm.move(b.key, 1) }) { Text("↓") }
                        }
                        b.steps.forEachIndexed { i, st ->
                            if (i > 0) HorizontalDivider()
                            StepEditor(st, u, onChange = { vm.updateStep(b.key, it) }, onRemove = { vm.removeStep(b.key, st.key) })
                        }
                        if (b.repeat != null) TextButton(onClick = { vm.addInner(b.key) }) { Text("Add step to repeat") }
                    }
                }
            }
            item {
                val af by vm.autoFinish.collectAsStateWithLifecycle()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("When the last step ends", style = MaterialTheme.typography.titleSmall)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(af == null, { vm.autoFinish.value = null }, { Text("Default (${if (s.autoFinish) "finish" else "keep recording"})") })
                        FilterChip(af == true, { vm.autoFinish.value = true }, { Text("Finish & save") })
                        FilterChip(af == false, { vm.autoFinish.value = false }, { Text("Keep recording") })
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.addStep(false) }) { Text("Add step") }
                    OutlinedButton(onClick = { vm.addStep(true) }) { Text("Add repeat") }
                }
            }
            item { OutlinedTextField(notes, { vm.notes.value = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth()) }
            if (problems.isNotEmpty()) item {
                Column { problems.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }
            }
            item {
                val preview = RunWorkoutEditing.build(name.ifBlank { "x" }, "", blocks, u).first
                preview?.let { d ->
                    val (sec, m) = WorkoutText.totals(d)
                    Text(
                        "${StepEngine.flatten(d).size} steps" + (if (sec > 0) " · ${fmtDuration(sec)} timed" else "") + (if (m > 0) " · ${WorkoutText.shortDistance(m, u)} measured" else ""),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            item { Button(onClick = { vm.save { nav.popBackStack() } }, modifier = Modifier.fillMaxWidth()) { Text("Save workout") } }
            item { Spacer(Modifier.padding(16.dp)) }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StepEditor(st: EStep, u: UnitSystem, onChange: (EStep) -> Unit, onRemove: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StepType.entries.forEach { t -> FilterChip(st.type == t, { onChange(st.copy(type = t)) }, { Text(t.title) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(st.isTime, { onChange(st.copy(isTime = true, length = "")) }, { Text("Time") })
            FilterChip(!st.isTime, { onChange(st.copy(isTime = false, length = "")) }, { Text("Distance") })
            OutlinedTextField(
                st.length, { onChange(st.copy(length = it)) }, singleLine = true, modifier = Modifier.weight(1f),
                label = { Text(if (st.isTime) "e.g. 10 or 1:30" else if (u == UnitSystem.METRIC) "e.g. 400 or 1.5 km" else "e.g. 400 or 1 mi") },
            )
            IconButton(onClick = onRemove) { Icon(Icons.Filled.Delete, "Remove step") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(st.pace.isBlank(), { onChange(st.copy(pace = "")) }, { Text("No pace") })
            RunWorkoutEditing.zones.forEach { z ->
                FilterChip(st.pace.equals(z, true), { onChange(st.copy(pace = z)) }, { Text(z.replaceFirstChar { it.titlecase() }) })
            }
        }
        val custom = st.pace.isNotBlank() && st.pace.lowercase() !in RunWorkoutEditing.zones
        OutlinedTextField(
            if (custom) st.pace else "", { onChange(st.copy(pace = it)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Custom pace ${if (u == UnitSystem.METRIC) "/km" else "/mi"}, e.g. 4:50-5:00") },
        )
        if (st.pace.isNotBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(st.limit == null, { onChange(st.copy(limit = null)) }, { Text("Range") })
            FilterChip(st.limit == PaceLimit.SLOWER, { onChange(st.copy(limit = PaceLimit.SLOWER)) }, { Text("Not faster") })
            FilterChip(st.limit == PaceLimit.FASTER, { onChange(st.copy(limit = PaceLimit.FASTER)) }, { Text("Not slower") })
        }
        OutlinedTextField(st.note, { onChange(st.copy(note = it)) }, singleLine = true, label = { Text("Note (spoken)") }, modifier = Modifier.fillMaxWidth())
    }
}

// ---------------------------------------------------------------- import

@HiltViewModel
class RunWorkoutImportViewModel @Inject constructor(private val repo: RunWorkoutRepository, inbox: SharedTextInbox) : ViewModel() {
    val text = MutableStateFlow(inbox.text.value.orEmpty().also { inbox.text.value = null })
    val parsed = MutableStateFlow<RunWorkoutTransfer.Parsed?>(null)
    val done = MutableStateFlow<String?>(null)
    val previews = MutableStateFlow<Map<String, dev.gritmark.workout.data.ItemPreview>>(emptyMap())
    init { if (text.value.isNotBlank()) preview() }
    fun setText(t: String) { text.value = t; parsed.value = null; done.value = null }
    fun preview() = viewModelScope.launch {
        val p = RunWorkoutTransfer.parse(text.value)
        previews.value = repo.preview(p.workouts).associateBy { it.name }
        parsed.value = p
    }
    fun import() = viewModelScope.launch {
        val defs = parsed.value?.workouts.orEmpty()
        if (defs.isEmpty()) return@launch
        val n = repo.import(defs)
        done.value = "Imported $n workout${if (n == 1) "" else "s"}. Pick one on the Move tab before you start a run."
    }
}

@Composable
fun RunWorkoutImportScreen(nav: NavController, vm: RunWorkoutImportViewModel = hiltViewModel(), settingsVm: RunWorkoutsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val text by vm.text.collectAsStateWithLifecycle()
    val parsed by vm.parsed.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    val previews by vm.previews.collectAsStateWithLifecycle()
    val s by settingsVm.settings.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()?.let { vm.setText(it); vm.preview() }
    }
    Scaffold(topBar = { BackTopBar("Import run workouts", { nav.popBackStack() }) }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("Paste workouts, pick a .json file, or share one from another app to Gritmark.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item { dev.gritmark.core.ui.components.TemplateHelp(dev.gritmark.core.ui.components.ImportTemplate.RUN_WORKOUTS) }
            item { dev.gritmark.core.ui.components.TemplateActions(dev.gritmark.core.ui.components.ImportTemplate.RUN_WORKOUTS, onUse = vm::setText) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pick.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) { Text("Pick file") }
                    Button(enabled = text.isNotBlank(), onClick = vm::preview) { Text("Preview") }
                }
            }
            item { OutlinedTextField(text, vm::setText, label = { Text("Workout JSON") }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 280.dp)) }
            done?.let { msg -> item { SectionCard("Done") { Text(msg); Button(onClick = { nav.popBackStack() }) { Text("Back") } } } }
            val r = parsed
            if (r != null && done == null) {
                if (r.problems.isNotEmpty()) item { SectionCard("Notes") { r.problems.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) } } }
                items(r.workouts) { d ->
                    SectionCard(d.name) {
                        previews[d.name]?.let { p ->
                            dev.gritmark.core.ui.components.StatusBadge(p.status)
                            p.changes.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        }
                        Text(WorkoutText.summary(d, s.unitSystem), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (r.workouts.isNotEmpty()) item {
                    Button(onClick = vm::import, modifier = Modifier.fillMaxWidth()) { Text("Import ${r.workouts.size} workout${if (r.workouts.size == 1) "" else "s"}") }
                }
            }
            item { Spacer(Modifier.padding(16.dp)) }
        }
    }
}
