package dev.gritmark.workout.history

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.workout.data.Exercise
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable object HistoryImportRoute

@HiltViewModel
class HistoryImportViewModel @Inject constructor(private val importer: HistoryImporter, private val settings: SettingsRepository) : ViewModel() {
    val text = MutableStateFlow<String?>(null)
    val inLb = MutableStateFlow(false)
    val preview = MutableStateFlow<HistoryImporter.Preview?>(null)
    val library = MutableStateFlow<List<Exercise>>(emptyList())
    /** Export name → chosen library exercise id (null = create a custom exercise). */
    val mapping = MutableStateFlow<Map<String, Long?>>(emptyMap())
    val result = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)

    init { viewModelScope.launch { inLb.value = settings.settings.first().unitSystem == UnitSystem.IMPERIAL; library.value = importer.library() } }

    fun load(t: String) { text.value = t; result.value = null; reparse() }
    fun setLb(v: Boolean) { inLb.value = v; reparse() }
    fun map(name: String, id: Long?) { mapping.value = mapping.value + (name to id) }

    private fun reparse() = viewModelScope.launch {
        val t = text.value ?: return@launch
        busy.value = true
        val p = withContext(Dispatchers.Default) { HistoryFormats.parse(t, inLb.value) }
        val pv = importer.preview(p)
        preview.value = pv
        mapping.value = pv.matches.mapValues { it.value?.id } + mapping.value.filterKeys { it in pv.matches }
        busy.value = false
    }

    fun import() = viewModelScope.launch {
        val p = preview.value ?: return@launch
        busy.value = true
        val r = importer.import(p.parsed, mapping.value)
        busy.value = false
        result.value = "Imported ${r.workouts} workout${if (r.workouts == 1) "" else "s"} (${r.sets} sets)" +
            (if (r.created > 0) ", created ${r.created} custom exercise${if (r.created == 1) "" else "s"}" else "") +
            (if (r.skipped > 0) ". ${r.skipped} already in your history were skipped." else ".")
        preview.value = null
    }
}

@Composable
fun HistoryImportScreen(nav: NavController, vm: HistoryImportViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val pv by vm.preview.collectAsStateWithLifecycle()
    val lb by vm.inLb.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val mapping by vm.mapping.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()?.let(vm::load)
    }
    Scaffold(topBar = { BackTopBar("Import lifting history", { nav.popBackStack() }) }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(
                    "Bring workouts over from Strong, Hevy or any app that exports CSV (or the generic CSV below). They're saved as finished workouts, so last-time numbers, records and charts use them. The file stays on your phone.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item { OutlinedButton(onClick = { pick.launch(arrayOf("text/*", "application/csv", "application/octet-stream")) }) { Text("Pick export file") } }
            item {
                var pasted by remember { mutableStateOf("") }
                androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Another app or a spreadsheet? Use the generic CSV: copy the template, or copy the AI prompt and give an assistant your log, then paste the result here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    dev.gritmark.core.ui.components.TemplateActions(dev.gritmark.core.ui.components.ImportTemplate.HISTORY, onUse = { pasted = it })
                    androidx.compose.material3.OutlinedTextField(pasted, { pasted = it }, label = { Text("Or paste CSV") }, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 240.dp))
                    Button(enabled = pasted.isNotBlank(), onClick = { vm.load(pasted) }) { Text("Read pasted CSV") }
                }
            }
            result?.let { r -> item { SectionCard("Done") { Text(r); Button(onClick = { nav.popBackStack() }) { Text("Back") } } } }
            if (busy) item { Text("Reading…") }
            val v = pv
            if (v != null && !busy) {
                val parsed = v.parsed
                if (parsed.problems.isNotEmpty()) item { SectionCard("Notes") { parsed.problems.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) } } }
                if (parsed.format != null && parsed.workouts.isNotEmpty()) {
                    item {
                        SectionCard("${parsed.format.title} export") {
                            val first = parsed.workouts.first().start.toLocalDate(); val last = parsed.workouts.last().start.toLocalDate()
                            Text("${parsed.workouts.size} workouts · ${parsed.workouts.sumOf { it.setCount }} sets · ${Dates.dayYear(Dates.startOfDay(first))} – ${Dates.dayYear(Dates.startOfDay(last))}")
                            if (v.duplicates > 0) Text("${v.duplicates} already in your history (skipped)", style = MaterialTheme.typography.bodySmall)
                            val matched = v.matches.count { it.value != null }
                            Text("$matched of ${v.matches.size} exercises matched your library", style = MaterialTheme.typography.bodySmall)
                            if (parsed.unitAmbiguous) {
                                Text("Weights in this file are in:", style = MaterialTheme.typography.labelLarge)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(!lb, { vm.setLb(false) }, { Text("kg") })
                                    FilterChip(lb, { vm.setLb(true) }, { Text("lb") })
                                }
                            }
                        }
                    }
                    val names = v.matches.keys.sortedWith(compareBy({ v.matches[it] != null }, { it }))
                    item { Text("Exercises", style = MaterialTheme.typography.titleMedium) }
                    items(names, key = { it }) { name -> MappingRow(name, mapping[name], library) { vm.map(name, it) } }
                    item {
                        Button(onClick = vm::import, enabled = v.fresh > 0, modifier = Modifier.fillMaxWidth()) {
                            Text(if (v.fresh > 0) "Import ${v.fresh} workout${if (v.fresh == 1) "" else "s"}" else "Nothing new to import")
                        }
                    }
                }
            }
            item { Spacer(Modifier.padding(16.dp)) }
        }
    }
}

@Composable
private fun MappingRow(name: String, chosen: Long?, library: List<Exercise>, onChoose: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val ex = library.firstOrNull { it.id == chosen }
    ListItem(
        headlineContent = { Text(name) },
        supportingContent = { Text(if (ex != null) "→ ${ex.name}" else "→ new custom exercise", color = if (ex == null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingContent = {
            Box {
                TextButton(onClick = { open = true }) { Text("Change") }
                DropdownMenu(open, { open = false }, modifier = Modifier.heightIn(max = 420.dp)) {
                    DropdownMenuItem({ Text("New custom exercise") }, onClick = { onChoose(null); open = false })
                    library.sortedBy { it.name }.forEach { e -> DropdownMenuItem({ Text(e.name) }, onClick = { onChoose(e.id); open = false }) }
                }
            }
        },
    )
}
