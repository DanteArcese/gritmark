package dev.gritmark.workout.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.stateIn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.workout.data.Equipment
import dev.gritmark.workout.data.Exercise
import dev.gritmark.workout.data.Muscles
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ExerciseEditViewModel @Inject constructor(private val repo: WorkoutRepository, handle: SavedStateHandle, settingsRepo: dev.gritmark.core.settings.SettingsRepository) : ViewModel() {
    val settings = settingsRepo.settings.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, dev.gritmark.core.settings.UserSettings())
    val id = handle.toRoute<ExerciseEditRoute>().id
    suspend fun load(): Exercise? = if (id > 0) repo.getExercise(id) else null
    fun save(e: Exercise, then: () -> Unit) = viewModelScope.launch { repo.saveExercise(e); then() }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ExerciseEditScreen(nav: NavController, vm: ExerciseEditViewModel = hiltViewModel()) {
    var original by remember { mutableStateOf<Exercise?>(null) }
    var name by remember { mutableStateOf("") }
    var primary by remember { mutableStateOf(Muscles.ALL.first()) }
    var secondary by remember { mutableStateOf(setOf<String>()) }
    var equipment by remember { mutableStateOf(Equipment.ALL.first()) }
    var usesBar by remember { mutableStateOf(false) }
    var bar by remember { mutableStateOf("") }
    val st by vm.settings.collectAsStateWithLifecycle()
    val u = st.unitSystem
    LaunchedEffect(vm.id) {
        vm.load()?.let { e ->
            original = e; name = e.name; primary = e.primaryMuscle; secondary = e.secondaryMuscles.toSet(); equipment = e.equipment
            usesBar = e.usesBar; bar = e.barKg?.let { dev.gritmark.core.units.Format.number(dev.gritmark.core.units.Units.weightFromKg(it, u), 2) }.orEmpty()
        }
    }

    Scaffold(topBar = {
        BackTopBar(if (vm.id > 0) "Edit exercise" else "New exercise", { nav.popBackStack() }) {
            if (original != null) TextButton(onClick = { vm.save(original!!.copy(archived = true)) { nav.popBackStack() } }) { Text("Archive") }
        }
    }) { p ->
        Column(
            Modifier.fillMaxSize().padding(p).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Primary muscle", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Muscles.ALL.forEach { m -> FilterChip(primary == m, { primary = m }, { Text(m) }) }
            }
            Text("Secondary muscles", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Muscles.ALL.filter { it != primary }.forEach { m ->
                    FilterChip(m in secondary, { secondary = if (m in secondary) secondary - m else secondary + m }, { Text(m) })
                }
            }
            Text("Equipment", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Equipment.ALL.forEach { m -> FilterChip(equipment == m, { equipment = m }, { Text(m) }) }
            }
            val onBar = equipment == "Barbell" || usesBar || name.contains("smith", ignoreCase = true)
            if (equipment != "Barbell") androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Loaded on a bar")
                    Text("E.g. a Smith machine: warm-ups start with the empty bar and the plate calculator works.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.Switch(usesBar, { usesBar = it })
            }
            if (onBar) OutlinedTextField(
                bar, { bar = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("Bar weight (${dev.gritmark.core.units.Units.weightUnit(u)})") },
                placeholder = { Text("blank = ${dev.gritmark.core.units.Format.weight(st.barbell.bar(u == dev.gritmark.core.units.UnitSystem.IMPERIAL), u)} from Settings") },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
            )
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    val base = original ?: Exercise(name = "", primaryMuscle = primary, equipment = equipment)
                    val barKg = bar.replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && onBar }?.let { dev.gritmark.core.units.Units.weightToKg(it, u) }
                    vm.save(base.copy(name = name.trim(), primaryMuscle = primary, secondaryMuscles = (secondary - primary).toList(), equipment = equipment,
                        usesBar = usesBar && equipment != "Barbell", barKg = barKg)) { nav.popBackStack() }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save") }
        }
    }
}
