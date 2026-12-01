package dev.gritmark.activity.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.util.Locale
import javax.inject.Inject

/** Create or edit a pace plan (#26); [distanceM]/[goalSeconds] prefill it (e.g. from the running goal). */
@Serializable data class PacePlanRoute(val id: Long = 0, val distanceM: Double = 0.0, val goalSeconds: Double = 0.0)

private val distances = listOf("1 km" to 1000.0, "Mile" to 1609.344, "5K" to 5000.0, "10K" to 10000.0, "Half" to 21097.5, "Marathon" to 42195.0)

fun clockText(s: Double): String {
    val t = Math.round(s); val h = t / 3600; val m = (t % 3600) / 60; val r = t % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, r) else String.format(Locale.US, "%d:%02d", m, r)
}

@HiltViewModel
class PacePlanViewModel @Inject constructor(private val repo: RunWorkoutRepository, settings: SettingsRepository, handle: SavedStateHandle) : ViewModel() {
    val route = handle.toRoute<PacePlanRoute>()
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    val existing = MutableStateFlow<RunWorkoutDef?>(null)
    val loaded = MutableStateFlow(route.id == 0L)
    init { if (route.id > 0) viewModelScope.launch { existing.value = repo.get(route.id)?.def(); loaded.value = true } }
    fun save(name: String, plan: PacePlan, then: () -> Unit) = viewModelScope.launch {
        repo.save(route.id, PacePlans.toDef(name, plan))
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { then() }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PacePlanScreen(nav: NavController, vm: PacePlanViewModel = hiltViewModel()) {
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val e by vm.existing.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    if (!loaded) return
    val start = e?.plan
    val r = vm.route
    var distance by remember(e) { mutableStateOf(start?.distanceM ?: r.distanceM.takeIf { it > 0 } ?: 5000.0) }
    var distanceText by remember(e) { mutableStateOf("") }
    var goal by remember(e) { mutableStateOf(clockText(start?.goalSeconds ?: r.goalSeconds.takeIf { it > 0 } ?: 1500.0)) }
    var miles by remember(e) { mutableStateOf(start?.let { it.splitM > 1500 } ?: (s.unitSystem == UnitSystem.IMPERIAL)) }
    var strategy by remember(e) { mutableStateOf(start?.strategy ?: PacePlans.EVEN) }
    var name by remember(e) { mutableStateOf(e?.name.orEmpty()) }
    val splits = remember(e) { mutableStateListOf<String>().apply { start?.splitSeconds?.forEach { add(clockText(it)) } } }
    val goalSeconds = RunWorkoutTransfer.duration(goal)
    val splitM = if (miles) 1609.344 else 1000.0
    fun regenerate() {
        val g = goalSeconds ?: return
        val p = PacePlans.generate(distance, g, splitM, if (strategy == PacePlans.NEGATIVE) PacePlans.NEGATIVE else PacePlans.EVEN)
        splits.clear(); p.splitSeconds.forEach { splits.add(clockText(it)) }
    }
    if (splits.isEmpty() && goalSeconds != null) regenerate()
    val parsed = splits.map { RunWorkoutTransfer.duration(it) }
    val plan = if (parsed.all { it != null } && parsed.isNotEmpty() && parsed.size == PacePlans.splitCount(distance, splitM))
        PacePlan(distance, goalSeconds ?: parsed.sumOf { it!! }, splitM, parsed.map { it!! }, strategy) else null
    val unit = if (miles) "Mile" else "Km"

    Scaffold(topBar = { BackTopBar(if (r.id > 0) "Edit pace plan" else "New pace plan", { nav.popBackStack() }) }) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Distance", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                distances.forEach { (label, m) -> FilterChip(kotlin.math.abs(distance - m) < 1, { distance = m; distanceText = ""; splits.clear() }, { Text(label) }) }
            }
            OutlinedTextField(distanceText, { t ->
                distanceText = t
                RunWorkoutTransfer.raceDistance(t)?.takeIf { it >= 100 }?.let { distance = it; splits.clear() }
            }, label = { Text("Other distance (e.g. 8 km, 3 mi)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(goal, { goal = it; if (RunWorkoutTransfer.duration(it) != null) splits.clear() }, label = { Text("Goal time (m:ss or h:mm:ss)") }, singleLine = true,
                isError = goalSeconds == null, modifier = Modifier.fillMaxWidth())
            goalSeconds?.let { Text("Average ${Format.pace(distance / it, s.unitSystem)}", style = MaterialTheme.typography.bodyMedium) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(!miles, { miles = false; splits.clear() }, { Text("Km splits") })
                FilterChip(miles, { miles = true; splits.clear() }, { Text("Mile splits") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(strategy == PacePlans.EVEN, { strategy = PacePlans.EVEN; splits.clear() }, { Text("Even") })
                FilterChip(strategy == PacePlans.NEGATIVE, { strategy = PacePlans.NEGATIVE; splits.clear() }, { Text("Negative (−5 s each)") })
                if (strategy == PacePlans.CUSTOM) FilterChip(true, {}, { Text("Custom") })
            }
            Text("Splits (edit any to customise)", style = MaterialTheme.typography.labelLarge)
            splits.forEachIndexed { i, t ->
                val last = i == splits.lastIndex && distance % splitM > 1
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (last) "Last ${WorkoutText.shortDistance(distance - splitM * i, s.unitSystem)}" else "$unit ${i + 1}", Modifier.width(110.dp))
                    OutlinedTextField(t, { v -> splits[i] = v; strategy = PacePlans.CUSTOM }, singleLine = true, modifier = Modifier.weight(1f),
                        isError = RunWorkoutTransfer.duration(t) == null)
                }
            }
            plan?.let { pl ->
                val diff = pl.plannedSeconds - (goalSeconds ?: pl.plannedSeconds)
                Text(
                    "Total ${clockText(pl.plannedSeconds)}" + if (kotlin.math.abs(diff) >= 1) " (${if (diff > 0) "+" else "−"}${Math.round(kotlin.math.abs(diff))} s vs goal)" else "",
                    style = MaterialTheme.typography.titleMedium, color = if (kotlin.math.abs(diff) >= 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, placeholder = { Text("${Cues.distanceWords(distance, !miles)} in ${goal}") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(enabled = plan != null, onClick = {
                val pl = plan ?: return@Button
                vm.save(name.trim().ifBlank { "${WorkoutText.shortDistance(distance, if (miles) UnitSystem.IMPERIAL else UnitSystem.METRIC)} in ${clockText(pl.goalSeconds)}" }, pl) { nav.popBackStack() }
            }, modifier = Modifier.fillMaxWidth()) { Text("Save pace plan") }
            Text("Pick it on Move before you start. Each split is announced with its target, how far ahead or behind you are, and your projected finish.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
