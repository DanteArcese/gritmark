package dev.gritmark.workout.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.workout.data.ParseResult
import dev.gritmark.workout.data.RoutineTransfer
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

@Serializable object RoutineImportRoute

/** Text shared into Gritmark from another app (e.g. the Claude app), waiting to be imported. */
@Singleton
class SharedTextInbox @Inject constructor() {
    val text = MutableStateFlow<String?>(null)
}

@HiltViewModel
class RoutineImportViewModel @Inject constructor(
    private val repo: WorkoutRepository,
    inbox: SharedTextInbox,
    settings: dev.gritmark.core.settings.SettingsRepository,
) : ViewModel() {
    val imperial = settings.settings.map { it.unitSystem == dev.gritmark.core.units.UnitSystem.IMPERIAL }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val text = MutableStateFlow(inbox.text.value.orEmpty().also { inbox.text.value = null })
    val parsed = MutableStateFlow<ParseResult?>(null)
    val unmatched = MutableStateFlow<Set<String>>(emptySet())
    val done = MutableStateFlow<String?>(null)
    val checking = MutableStateFlow(false)
    val previews = MutableStateFlow<Map<String, dev.gritmark.workout.data.ItemPreview>>(emptyMap())
    val mode = MutableStateFlow(dev.gritmark.workout.data.ImportMode.UPDATE)
    /** Per-routine overrides of [mode]. */
    val modes = MutableStateFlow<Map<String, dev.gritmark.workout.data.ImportMode>>(emptyMap())
    fun setMode(m: dev.gritmark.workout.data.ImportMode) { mode.value = m; modes.value = emptyMap() }
    fun setMode(name: String, m: dev.gritmark.workout.data.ImportMode) { modes.value = modes.value + (name to m) }
    fun modeOf(name: String) = modes.value[name] ?: mode.value

    init { if (text.value.isNotBlank()) preview() }

    fun setText(t: String) { text.value = t; parsed.value = null; done.value = null }

    fun preview() = viewModelScope.launch {
        checking.value = true
        val r = RoutineTransfer.parse(text.value)
        unmatched.value = repo.unmatchedExercises(r.routines) // before showing, so flags appear with the list
        previews.value = repo.previewRoutines(r.routines).associateBy { it.name }
        parsed.value = r
        checking.value = false
    }

    fun import() = viewModelScope.launch {
        val r = parsed.value ?: return@launch
        val res = repo.importRoutines(r.routines, r.routines.associate { it.name to modeOf(it.name) })
        done.value = listOfNotNull(
            res.routines.takeIf { it > 0 }?.let { "Added $it routine(s)." },
            res.updated.takeIf { it > 0 }?.let { "Updated $it." },
            res.unchanged.takeIf { it > 0 }?.let { "$it unchanged." },
        ).joinToString(" ") + if (res.newExercises.isEmpty()) "" else " New custom exercises: ${res.newExercises.joinToString()}."
    }
}

@Composable
fun RoutineImportScreen(nav: NavController, vm: RoutineImportViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val text by vm.text.collectAsStateWithLifecycle()
    val parsed by vm.parsed.collectAsStateWithLifecycle()
    val unmatched by vm.unmatched.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    val checking by vm.checking.collectAsStateWithLifecycle()
    val imperial by vm.imperial.collectAsStateWithLifecycle()
    val previews by vm.previews.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val modes by vm.modes.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()?.let { vm.setText(it); vm.preview() }
    }

    Scaffold(topBar = { BackTopBar("Import routines", { nav.popBackStack() }) }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(
                    "Paste routines, pick a .json file, or share a reply from another app (e.g. Claude) to Gritmark.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item { dev.gritmark.core.ui.components.TemplateHelp(dev.gritmark.core.ui.components.ImportTemplate.ROUTINES) }
            item { dev.gritmark.core.ui.components.TemplateActions(dev.gritmark.core.ui.components.ImportTemplate.ROUTINES, onUse = vm::setText) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pick.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) { Text("Pick file") }
                    Button(enabled = text.isNotBlank(), onClick = { vm.preview() }) { Text("Preview") }
                }
            }
            item {
                OutlinedTextField(text, vm::setText, label = { Text("Routine JSON") }, modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 320.dp))
            }
            if (checking) item { Text("Checking exercises against your library…", style = MaterialTheme.typography.bodyMedium) }
            done?.let { msg ->
                item { SectionCard("Done") { Text(msg); Button(onClick = { nav.popBackStack() }) { Text("Back to Train") } } }
            }
            val r = parsed
            if (r != null && done == null) {
                if (r.problems.isNotEmpty()) item { SectionCard("Notes") { r.problems.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) } } }
                if (previews.values.any { it.status != dev.gritmark.workout.data.ImportStatus.NEW }) item {
                    dev.gritmark.core.ui.components.ImportModeRow(mode) { vm.setMode(it) }
                }
                items(r.routines) { routine ->
                    SectionCard(routine.name) {
                        dev.gritmark.core.ui.components.PreviewStatus(previews[routine.name], modes[routine.name] ?: mode) { vm.setMode(routine.name, it) }
                        if (routine.notes.isNotBlank()) Text(routine.notes, style = MaterialTheme.typography.bodySmall)
                        routine.exercises.forEach { e ->
                            val reps = if (e.repsMin == e.repsMax) "${e.repsMin}" else "${e.repsMin}–${e.repsMax}"
                            val isNew = e.name in unmatched
                            Text(
                                "${e.name} · ${e.sets} × $reps${dev.gritmark.workout.data.TargetWeights.summary(e.weight?.kg, e.weight?.pct1Rm, e.perSet, imperial)} · ${e.restSeconds}s" + (if (e.warmups != null) " · warm-ups" else "") + if (isNew) "  (new custom exercise)" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isNew) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                if (r.routines.isNotEmpty()) item {
                    val work = r.routines.count { (modes[it.name] ?: mode) == dev.gritmark.workout.data.ImportMode.COPY || previews[it.name]?.status != dev.gritmark.workout.data.ImportStatus.UNCHANGED }
                    Button(onClick = { vm.import() }, enabled = work > 0, modifier = Modifier.fillMaxWidth()) {
                        Text(if (work == 0) "Nothing to change" else "Import ${r.routines.size} routine(s)")
                    }
                }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(16.dp)) }
        }
    }
}
