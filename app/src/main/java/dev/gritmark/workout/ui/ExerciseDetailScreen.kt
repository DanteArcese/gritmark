package dev.gritmark.workout.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.components.ChartPoint
import dev.gritmark.core.ui.components.LineChart
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.Units
import dev.gritmark.workout.data.PersonalRecordCalculator
import dev.gritmark.workout.data.PrSet
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class ExerciseDetailViewModel @Inject constructor(repo: WorkoutRepository, settings: SettingsRepository, handle: SavedStateHandle) : ViewModel() {
    val id = handle.toRoute<ExerciseDetailRoute>().id
    val exercise = repo.observeExercise(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val history = repo.observeExerciseHistory(id)
    val records = history.map { PersonalRecordCalculator.compute(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val sessions = history.map { PersonalRecordCalculator.sessions(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
}

@Composable
fun ExerciseDetailScreen(nav: NavController, vm: ExerciseDetailViewModel = hiltViewModel()) {
    val e by vm.exercise.collectAsStateWithLifecycle()
    val pr by vm.records.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val u = s.unitSystem
    fun w(kg: Double) = Format.weight(kg, u)
    fun set(p: PrSet) = "${w(p.weightKg)} × ${p.reps} · ${Dates.short(p.atMillis)}"

    Scaffold(topBar = {
        BackTopBar(e?.name ?: "Exercise", { nav.popBackStack() }) {
            TextButton(onClick = { nav.navigate(ExerciseEditRoute(vm.id)) }) { Text("Edit") }
        }
    }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            e?.let { ex -> item { Text("${ex.primaryMuscle}${if (ex.secondaryMuscles.isNotEmpty()) " (+ ${ex.secondaryMuscles.joinToString()})" else ""} · ${ex.equipment}", style = MaterialTheme.typography.bodyMedium) } }
            item {
                SectionCard("Personal records") {
                    val r = pr
                    if (r == null || r.heaviest == null) Text("Finish a workout with this exercise to see records.", style = MaterialTheme.typography.bodyMedium)
                    else {
                        PrLine("Heaviest weight", set(r.heaviest))
                        r.best1Rm?.let { (v, ps) -> PrLine("Best est. 1RM", "${w(v)} (from ${w(ps.weightKg)} × ${ps.reps})") }
                        r.bestSetVolume?.let { PrLine("Best set volume", "${w(it.weightKg * it.reps)} (${set(it)})") }
                        r.bestWorkoutVolume?.let { (v, at) -> PrLine("Best workout volume", "${w(v)} · ${Dates.short(at)}") }
                    }
                }
            }
            if (sessions.isNotEmpty()) {
                item {
                    SectionCard("Estimated 1RM") {
                        LineChart(
                            sessions.map { ChartPoint(it.atMillis.toDouble(), Units.weightFromKg(it.best1RmKg, u)) },
                            yLabel = { Format.number(it, 0) }, xLabel = { Dates.short(it.toLong()) },
                        )
                    }
                }
                item {
                    SectionCard("Volume per workout (${Units.weightUnit(u)})") {
                        LineChart(
                            sessions.map { ChartPoint(it.atMillis.toDouble(), Units.weightFromKg(it.volumeKg, u)) },
                            yLabel = { Format.number(it, 0) }, xLabel = { Dates.short(it.toLong()) },
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }
            pr?.mostRepsByWeight?.takeIf { it.isNotEmpty() }?.let { list ->
                item {
                    SectionCard("Most reps at each weight") {
                        list.take(15).forEach { PrLine(w(it.weightKg), "${it.reps} reps · ${Dates.short(it.atMillis)}") }
                    }
                }
            }
            item { Spacer80() }
        }
    }
}

@Composable
private fun PrLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
