package dev.gritmark.workout.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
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
import dev.gritmark.core.units.Units
import dev.gritmark.workout.data.Progression
import dev.gritmark.workout.data.ProgressionRule
import dev.gritmark.workout.data.RoutineExerciseWithExercise
import dev.gritmark.workout.data.SetTarget
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable data class RoutineExerciseEditRoute(val itemId: Long)

@HiltViewModel
class RoutineExerciseEditViewModel @Inject constructor(
    private val repo: WorkoutRepository,
    settings: SettingsRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val itemId = handle.toRoute<RoutineExerciseEditRoute>().itemId
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    suspend fun load(): RoutineExerciseWithExercise = repo.observeRoutineItem(itemId).filterNotNull().first()
    fun save(row: RoutineExerciseWithExercise, perSet: List<SetTarget>, simple: Triple<Int, Int, Int>, rest: Int, rule: ProgressionRule, incrementKg: Double?, superset: Boolean, weight: dev.gritmark.workout.data.TargetWeight?, warmups: String?, then: () -> Unit) =
        viewModelScope.launch {
            val (sets, min, max) = simple
            repo.saveRoutineItem(
                row.item.copy(
                    targetSets = if (perSet.isEmpty()) sets else perSet.size,
                    targetRepsMin = perSet.firstOrNull()?.repsMin ?: min, targetRepsMax = perSet.firstOrNull()?.repsMax ?: max,
                    restSeconds = rest, progression = rule, incrementKg = incrementKg, supersetWithNext = superset,
                    targetWeightKg = weight?.kg, targetPct1Rm = weight?.pct1Rm, warmups = warmups,
                ),
                perSet,
            )
            then()
        }
}

/** Editable copy of one set target (text fields). */
private class SetRowState(t: SetTarget, private val imperial: Boolean) {
    var weight by mutableStateOf(dev.gritmark.workout.data.TargetWeights.editText(t.weightKg, t.pct1Rm, imperial))
    val weightOk get() = weight.isBlank() || dev.gritmark.workout.data.TargetWeights.fromEditText(weight, imperial) != null
    var min by mutableStateOf(t.repsMin.toString())
    var max by mutableStateOf(t.repsMax.toString())
    var rpe by mutableStateOf(when { t.rpeMax == null -> ""; t.rpeMin != null && t.rpeMin != t.rpeMax -> "${n(t.rpeMin)}-${n(t.rpeMax)}"; else -> n(t.rpeMax) })
    var amrap by mutableStateOf(t.amrap)
    var pct by mutableStateOf(t.percentOfFirst?.let { n(it * 100) } ?: "")
    fun toTarget(): SetTarget? {
        val a = min.toIntOrNull() ?: return null
        val b = (max.toIntOrNull() ?: a).coerceAtLeast(a)
        val r = Regex("\\d+(\\.\\d+)?").findAll(rpe).map { it.value.toDouble() }.toList()
        if (!weightOk) return null
        val w = dev.gritmark.workout.data.TargetWeights.fromEditText(weight, imperial)
        return SetTarget(a, b, r.minOrNull(), r.maxOrNull(), amrap, pct.replace(',', '.').toDoubleOrNull()?.div(100)?.takeIf { it in 0.3..1.2 }, w?.kg, w?.pct1Rm)
    }
    companion object { fun n(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString() }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RoutineExerciseEditScreen(nav: NavController, vm: RoutineExerciseEditViewModel = hiltViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var row by remember { mutableStateOf<RoutineExerciseWithExercise?>(null) }
    LaunchedEffect(Unit) { row = vm.load() }
    val r = row ?: return
    val u = settings.unitSystem
    val imperial = u == UnitSystem.IMPERIAL
    var weight by remember(r) { mutableStateOf(dev.gritmark.workout.data.TargetWeights.editText(r.item.targetWeightKg, r.item.targetPct1Rm, imperial)) }
    val weightOk = weight.isBlank() || dev.gritmark.workout.data.TargetWeights.fromEditText(weight, imperial) != null
    // Warm-ups (#28): 0 off, 1 Settings' ramp, 2 custom ramp.
    var warmMode by remember(r) { mutableStateOf(when (r.item.warmups) { null -> 0; dev.gritmark.workout.data.Warmups.DEFAULT -> 1; else -> 2 }) }
    var warmText by remember(r) { mutableStateOf(r.item.warmups?.takeIf { it != dev.gritmark.workout.data.Warmups.DEFAULT } ?: dev.gritmark.workout.data.BarbellMath.schemeText(settings.barbell.warmups)) }
    val warmOk = warmMode != 2 || dev.gritmark.workout.data.BarbellMath.parseScheme(warmText)?.isNotEmpty() == true
    val rows = remember(r) { mutableStateListOf<SetRowState>().apply { r.setTargets.sortedBy { it.setIndex }.forEach { add(SetRowState(it.toTarget(), imperial)) } } }
    var perSet by remember(r) { mutableStateOf(r.setTargets.isNotEmpty()) }
    var sets by remember(r) { mutableStateOf(r.item.targetSets.toString()) }
    var min by remember(r) { mutableStateOf(r.item.targetRepsMin.toString()) }
    var max by remember(r) { mutableStateOf(r.item.targetRepsMax.toString()) }
    var rest by remember(r) { mutableStateOf(r.item.restSeconds.toString()) }
    var rule by remember(r) { mutableStateOf(r.item.progression) }
    var increment by remember(r) { mutableStateOf(r.item.incrementKg?.let { Format.number(Units.weightFromKg(it, u), 2) } ?: "") }
    var superset by remember(r) { mutableStateOf(r.item.supersetWithNext) }
    val defaultInc = Progression.defaultIncrementKg(r.exercise, u == UnitSystem.IMPERIAL)

    Scaffold(topBar = { BackTopBar(r.exercise.name, { nav.popBackStack() }) }) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Sets", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!perSet, { perSet = false }, { Text("Same for every set") })
                FilterChip(perSet, {
                    perSet = true
                    if (rows.isEmpty()) repeat(sets.toIntOrNull()?.coerceIn(1, 10) ?: 3) { rows.add(SetRowState(SetTarget(min.toIntOrNull() ?: 8, max.toIntOrNull() ?: 12), imperial)) }
                }, { Text("Per set") })
            }
            if (!perSet) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IntField("Sets", sets, Modifier.weight(1f)) { sets = it }
                IntField("Reps min", min, Modifier.weight(1f)) { min = it }
                IntField("Reps max", max, Modifier.weight(1f)) { max = it }
            } else {
                AssistChip(onClick = {
                    rows.clear()
                    rows.add(SetRowState(SetTarget(5, 5, 8.0, 9.0), imperial))
                    rows.add(SetRowState(SetTarget(8, 8, percentOfFirst = 0.875), imperial))
                    rows.add(SetRowState(SetTarget(8, 8, amrap = true, percentOfFirst = 0.875), imperial))
                    rule = ProgressionRule.TOP_SET
                }, label = { Text("Preset: top set + 2 back-offs (last AMRAP)") })
                rows.forEachIndexed { i, st ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (i == 0) "Set 1" else "Set ${i + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                Checkbox(st.amrap, { st.amrap = it }); Text("AMRAP")
                                IconButton(enabled = rows.size > 1, onClick = { rows.removeAt(i) }) { Icon(Icons.Filled.Close, "Remove set") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                IntField("Reps", st.min, Modifier.weight(1f)) { st.min = it }
                                IntField("to", st.max, Modifier.weight(1f)) { st.max = it }
                                SmallField("RPE", st.rpe, Modifier.weight(1.2f)) { st.rpe = it }
                                if (i > 0) SmallField("% of set 1", st.pct, Modifier.weight(1.4f)) { st.pct = it }
                            }
                            OutlinedTextField(
                                st.weight, { st.weight = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                                label = { Text("Weight (${Units.weightUnit(u)} or % of 1RM)") }, isError = !st.weightOk,
                                placeholder = { Text(if (i == 0) "blank = exercise weight" else "blank = % of set 1 or exercise weight") },
                            )
                        }
                    }
                }
                TextButton(onClick = { rows.add(SetRowState(rows.lastOrNull()?.toTarget()?.copy(weightKg = null, pct1Rm = null) ?: SetTarget(8, 12), imperial)) }) { Text("Add set") }
                Text("RPE is effort out of 10 (RIR 1–2 ≈ RPE 8–9). Back-offs at a % of set 1 follow the top set's weight.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(
                weight, { weight = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), isError = !weightOk,
                label = { Text("Starting weight (${Units.weightUnit(u)}, or e.g. 75%)") },
                supportingText = { Text("Used the first time, before there's history to progress from. 75% means 75% of your estimated 1RM.") },
            )
            Text("Warm-ups", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(warmMode == 0, { warmMode = 0 }, { Text("Off") })
                FilterChip(warmMode == 1, { warmMode = 1 }, { Text("Settings ramp") })
                FilterChip(warmMode == 2, { warmMode = 2 }, { Text("Custom") })
            }
            if (warmMode == 2) OutlinedTextField(
                warmText, { warmText = it }, singleLine = true, isError = !warmOk, modifier = Modifier.fillMaxWidth(),
                label = { Text("Ramp, e.g. bar×10, 60%×5, 80%×2") },
            )
            if (warmMode != 0) Text(
                "Added automatically when a workout starts from this routine, and redone if you change set 1's weight before warming up.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IntField("Rest between sets (seconds)", rest, Modifier.fillMaxWidth()) { rest = it }

            Text("Progression", style = MaterialTheme.typography.titleSmall)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProgressionRule.entries.forEach { pr -> FilterChip(rule == pr, { rule = pr }, { Text(pr.title) }) }
            }
            Text(
                when (rule) {
                    ProgressionRule.NONE -> "Pre-fills last time's weights and reps."
                    ProgressionRule.DOUBLE -> "Stay at a weight until every set reaches the top of its range, then add the increment."
                    ProgressionRule.TOP_SET -> "Add the increment when set 1 hits its reps at or under its RPE (or an AMRAP set beats its target by 3+). Back-offs follow at their %."
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (rule != ProgressionRule.NONE) OutlinedTextField(
                increment, { v -> if (v.isEmpty() || v.replace(',', '.').toDoubleOrNull() != null) increment = v },
                label = { Text("Increment (${Units.weightUnit(u)})") },
                placeholder = { Text("default ${Format.number(Units.weightFromKg(defaultInc, u))}") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Superset with the next exercise")
                    Text("No rest between them; the rest timer runs after the last one.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(superset, { superset = it })
            }
            val targets = rows.mapNotNull { it.toTarget() }
            val ok = (if (perSet) targets.size == rows.size && targets.isNotEmpty() else (sets.toIntOrNull() ?: 0) in 1..20 && (min.toIntOrNull() ?: 0) >= 1 && (max.toIntOrNull() ?: 0) >= (min.toIntOrNull() ?: 99)) &&
                (rest.toIntOrNull() ?: -1) in 0..900 && weightOk && warmOk
            Button(enabled = ok, onClick = {
                vm.save(
                    r, if (perSet) targets else emptyList(),
                    Triple(sets.toIntOrNull() ?: 3, min.toIntOrNull() ?: 8, max.toIntOrNull() ?: 12), rest.toInt(), rule,
                    increment.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { Units.weightToKg(it, u) }, superset,
                    dev.gritmark.workout.data.TargetWeights.fromEditText(weight, imperial),
                    when (warmMode) { 0 -> null; 1 -> dev.gritmark.workout.data.Warmups.DEFAULT; else -> dev.gritmark.workout.data.Warmups.normalize(warmText).first },
                ) { nav.popBackStack() }
            }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
    }
}

@Composable
private fun SmallField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
