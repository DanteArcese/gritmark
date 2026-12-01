package dev.gritmark.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.core.body.BodyRepository
import dev.gritmark.core.body.BodyWeightEntry
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.components.BarChart
import dev.gritmark.core.ui.components.ChartPoint
import dev.gritmark.core.ui.components.LineChart
import dev.gritmark.core.ui.components.NumberInputDialog
import dev.gritmark.core.ui.components.ProgressRow
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.TabTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.Units
import dev.gritmark.nutrition.data.NutritionMath
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import dev.gritmark.nutrition.ui.nutrients
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class NutrientAverages(val days: Int, val perDay: Map<String, Double>)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ProgressViewModel @Inject constructor(
    private val body: BodyRepository,
    workouts: WorkoutRepository,
    activities: ActivityRepository,
    private val nutrition: NutritionRepository,
    settings: SettingsRepository,
    val links: dev.gritmark.core.remind.ReminderLinks,
    measurements: dev.gritmark.core.body.MeasurementRepository,
) : ViewModel() {
    val measurements = measurements.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val today = LocalDate.now()
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    val weights = body.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val weeklyVolume = workouts.observeHistory().map { list ->
        Trends.weekly(list, { Dates.toDate(it.startedAt) }, { it.volumeKg }, 12, today)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val weeklyDistance = activities.observeFinished().map { list ->
        Trends.weekly(list, { Dates.toDate(it.startedAt) }, { it.distanceMeters }, 12, today)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val window = MutableStateFlow(7L)
    /** Averages over days that have at least one diary entry (unlogged days would drag it to zero). */
    val averages = window.flatMapLatest { days ->
        nutrition.observeRange(today.minusDays(days - 1), today).map { entries ->
            val byDay = entries.groupBy { it.entry.date }
            val n = byDay.size
            val sum = NutritionMath.sum(entries.map { it.nutrients() })
            NutrientAverages(n, if (n == 0) emptyMap() else sum.mapValues { it.value / n })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NutrientAverages(0, emptyMap()))
    val targets = nutrition.observeTargets().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun logWeight(kg: Double) = viewModelScope.launch { body.add(kg) }
    fun delete(e: BodyWeightEntry) = viewModelScope.launch { body.delete(e) }
}

@Composable
fun ProgressScreen(nav: androidx.navigation.NavController, onSettings: () -> Unit, vm: ProgressViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val weights by vm.weights.collectAsStateWithLifecycle()
    val volume by vm.weeklyVolume.collectAsStateWithLifecycle()
    val distance by vm.weeklyDistance.collectAsStateWithLifecycle()
    val window by vm.window.collectAsStateWithLifecycle()
    val avg by vm.averages.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    var logWeight by remember { mutableStateOf(false) }
    // A weigh-in reminder was tapped: open the log dialog straight away.
    val weighIn by vm.links.openWeighIn.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(weighIn) { if (weighIn) { logWeight = true; vm.links.openWeighIn.value = false } }
    var showAll by remember { mutableStateOf(false) }
    val u = s.unitSystem

    Scaffold(topBar = { TabTopBar("Progress", onSettings) }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { dev.gritmark.activity.goal.RunningGoalCard(nav, showPrompt = true, withChart = true) }
            item {
                SectionCard("Body weight") {
                    val pts = weights.map { Dates.toDate(it.timestamp) to it.weightKg }
                    val trend = Trends.weightTrend(pts)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            trend.lastOrNull()?.let { "Trend ${Format.weight(it.second, u)}" } ?: "No weigh-ins yet",
                            style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { logWeight = true }) { Icon(Icons.Filled.Add, null); Text("Log") }
                    }
                    trend.firstOrNull { !it.first.isBefore(LocalDate.now().minusDays(30)) }?.let { start ->
                        val change = trend.last().second - start.second
                        if (trend.size > 1) Text(
                            "${if (change >= 0) "+" else "−"}${Format.weight(kotlin.math.abs(change), u)} over the last 30 days",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (pts.size >= 2) {
                        val recent = pts.filter { !it.first.isBefore(LocalDate.now().minusDays(180)) }.sortedBy { it.first }
                        val recentTrend = trend.filter { !it.first.isBefore(LocalDate.now().minusDays(180)) }
                        LineChart(
                            recent.map { ChartPoint(it.first.toEpochDay().toDouble(), Units.weightFromKg(it.second, u)) },
                            trend = recentTrend.map { ChartPoint(it.first.toEpochDay().toDouble(), Units.weightFromKg(it.second, u)) },
                            yLabel = { Format.number(it) }, xLabel = { LocalDate.ofEpochDay(it.toLong()).let { d -> "${d.month.name.take(3).lowercase().replaceFirstChar(Char::uppercase)} ${d.dayOfMonth}" } },
                        )
                    }
                    weights.take(5).forEach { e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${Dates.day(e.timestamp)}  ${Format.weight(e.weightKg, u)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            IconButton(onClick = { vm.delete(e) }) { Icon(Icons.Filled.Close, "Delete weigh-in") }
                        }
                    }
                }
            }
            item { CheckInCard(onChangeGoal = onSettings) }
            item {
                val ms by vm.measurements.collectAsStateWithLifecycle()
                RecompCard(ms, weights, s) { nav.navigate(MeasurementsRoute) }
            }
            item {
                SectionCard("Weekly training volume (${Units.weightUnit(u)})") {
                    BarChart(volume.map { Dates.short(Dates.startOfDay(it.first)).substringAfter(' ') to Units.weightFromKg(it.second, u) }, valueLabel = { Format.number(it, 0) })
                }
            }
            item {
                SectionCard("Weekly distance (${Units.distanceUnit(u)})") {
                    BarChart(distance.map { Dates.short(Dates.startOfDay(it.first)).substringAfter(' ') to Units.distanceFromMeters(it.second, u) }, valueLabel = { Format.number(it) }, color = MaterialTheme.colorScheme.tertiary)
                }
            }
            item {
                SectionCard("Nutrition averages") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(window == 7L, { vm.window.value = 7 }, { Text("7 days") })
                        FilterChip(window == 30L, { vm.window.value = 30 }, { Text("30 days") })
                    }
                    if (avg.days == 0) Text("Log food to see averages.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else {
                        Text("Per logged day (${avg.days} of $window days)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val keys = if (showAll) Nutrients.ALL.map { it.key } else listOf(Nutrients.ENERGY, Nutrients.PROTEIN, Nutrients.CARBS, Nutrients.FAT, Nutrients.FIBER, Nutrients.SODIUM)
                        keys.forEach { k ->
                            val def = Nutrients.byKey.getValue(k)
                            ProgressRow(def.name, avg.perDay[k] ?: 0.0, targets[k], def.unit.label)
                        }
                        TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Fewer" else "All nutrients") }
                    }
                }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(16.dp)) }
        }
    }
    if (logWeight) NumberInputDialog(
        "Log body weight", Units.weightUnit(u), Format.number(Units.weightFromKg(s.bodyWeightKg, u)), { logWeight = false },
    ) { vm.logWeight(Units.weightToKg(it, u)); logWeight = false }
}

