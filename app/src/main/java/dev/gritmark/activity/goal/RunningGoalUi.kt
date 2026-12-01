package dev.gritmark.activity.goal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.data.EffortPoint
import dev.gritmark.activity.track.BestEffortDistance
import dev.gritmark.activity.ui.ActivityDetailRoute
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.components.ChartPoint
import dev.gritmark.core.ui.components.LineChart
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.core.units.Units
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject

@Serializable object RunningGoalRoute

fun UserSettings.runningGoal(): RunningGoal? {
    val d = runCatching { BestEffortDistance.valueOf(goalDistance) }.getOrNull() ?: return null
    if (goalSeconds <= 0) return null
    return RunningGoal(d, goalSeconds, goalRaceDate.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
}

/** Pace text for a time over a distance, in the user's unit. */
fun paceText(seconds: Double, meters: Double, u: UnitSystem) = Format.pace(meters / seconds, u)

fun secPerKmText(secPerKm: Double, u: UnitSystem) = Format.pace(1000.0 / secPerKm, u).substringBefore(" ")

data class GoalStatus(
    val goal: RunningGoal,
    val best: Double?,
    val predicted: Boolean,
    val history: List<EffortPoint>,
    val zones: List<PaceRange>,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class RunningGoalViewModel @Inject constructor(private val settingsRepo: SettingsRepository, activities: ActivityRepository) : ViewModel() {
    val settings = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    /** Goal + current estimate (recent 90 days first, else all time) + history + paces. */
    val status = settingsRepo.settings.flatMapLatest { s ->
        val goal = s.runningGoal() ?: return@flatMapLatest flowOf(null)
        val since = System.currentTimeMillis() - 90L * 86_400_000
        combine(activities.observeBestEffortsSince(since), activities.observeBestEfforts(), activities.observeEffortHistory(goal.distance.name)) { recent, all, history ->
            fun map(rows: List<dev.gritmark.activity.data.BestEffortRow>) =
                rows.mapNotNull { r -> runCatching { BestEffortDistance.valueOf(r.distanceKey) }.getOrNull()?.let { it to r.seconds } }.toMap()
            val est = RunningMath.estimate(goal.distance, map(recent)) ?: RunningMath.estimate(goal.distance, map(all))
            val fiveK = RunningMath.estimate(BestEffortDistance.K5, map(recent).ifEmpty { map(all) })?.first
            GoalStatus(goal, est?.first, est?.second ?: false, history, fiveK?.let { RunningMath.zones(it) }.orEmpty())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun save(d: BestEffortDistance, seconds: Long, date: LocalDate?) = viewModelScope.launch { settingsRepo.setRunningGoal(d.name, seconds, date?.toString() ?: "") }
    fun clear() = viewModelScope.launch { settingsRepo.setRunningGoal("", 0, "") }
}

/** Goal card for Today and Progress. Shows a prompt when [showPrompt] and no goal is set. */
@Composable
fun RunningGoalCard(nav: NavController, showPrompt: Boolean, withChart: Boolean, vm: RunningGoalViewModel = hiltViewModel()) {
    val st by vm.status.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val u = s.unitSystem
    val status = st
    if (status == null) {
        if (showPrompt) SectionCard("Running goal") {
            Text("Training for a race? Set a target time to see the pace you need, your current best and a countdown.", style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { nav.navigate(RunningGoalRoute) }) { Text("Set a goal") }
        }
        return
    }
    val g = status.goal
    val title = "${g.distance.label} in ${Format.clock(g.targetSeconds)}" + (g.raceDate?.let { d ->
        val days = RunningMath.daysUntil(d)
        when { days > 1 -> " · $days days to go"; days == 1L -> " · tomorrow"; days == 0L -> " · race day!"; else -> "" }
    } ?: "")
    SectionCard(title, Modifier.clickable { nav.navigate(RunningGoalRoute) }) {
        Text("Target pace ${paceText(g.targetSeconds.toDouble(), g.distance.meters, u)}", style = MaterialTheme.typography.titleMedium)
        val best = status.best
        if (best == null) Text("Record a run of ${g.distance.label} or more to see where you are.", style = MaterialTheme.typography.bodyMedium)
        else {
            val gap = best - g.targetSeconds
            Text(
                (if (status.predicted) "Predicted now: " else "Best: ") + "${Format.clock(best.toLong())} (${paceText(best, g.distance.meters, u)})" +
                    if (gap > 0) " · ${Format.clock(gap.toLong())} to go" else " · goal reached!",
                style = MaterialTheme.typography.bodyMedium,
                color = if (gap <= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
            )
            if (status.predicted) Text("Estimated from your other best efforts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (withChart && status.history.size >= 1) {
            val pts = status.history.map { ChartPoint(it.startedAt.toDouble(), it.seconds / 60.0) }
            val xs = pts.map { it.x }
            LineChart(
                pts, trend = listOf(ChartPoint(xs.min(), g.targetSeconds / 60.0), ChartPoint(maxOf(xs.max(), xs.min() + 86_400_000.0), g.targetSeconds / 60.0)),
                yLabel = { Format.clock((it * 60).toLong()) }, xLabel = { Dates.short(it.toLong()) },
            )
            Text("Line: your ${g.distance.label} efforts · flat line: goal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            status.history.filter { it.isRace }.takeLast(3).forEach { r ->
                Text("🏁 ${Dates.short(r.startedAt)} ${r.title}: ${Format.clock(r.seconds.toLong())}", style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.clickable { nav.navigate(ActivityDetailRoute(r.activityId)) })
            }
        }
        if (withChart && status.zones.isNotEmpty()) {
            Text("Training paces (from your current 5K)", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
            status.zones.forEach { z ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(z.name, style = MaterialTheme.typography.bodyMedium)
                    Text("${secPerKmText(z.fastSecPerKm, u)}–${secPerKmText(z.slowSecPerKm, u)} ${Units.paceUnit(u)}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RunningGoalScreen(nav: NavController, vm: RunningGoalViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val current = s.runningGoal()
    var distance by remember(current) { mutableStateOf(current?.distance ?: BestEffortDistance.K5) }
    var time by remember(current) { mutableStateOf(current?.let { Format.clock(it.targetSeconds) } ?: "") }
    var date by remember(current) { mutableStateOf(current?.raceDate) }
    var pick by remember { mutableStateOf(false) }
    val seconds = RunningMath.parseTime(time)

    Scaffold(topBar = { BackTopBar("Running goal", { nav.popBackStack() }) {
        if (current != null) TextButton(onClick = { vm.clear(); nav.popBackStack() }) { Text("Clear") }
    } }) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Distance", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RunningMath.goalDistances.forEach { d -> FilterChip(distance == d, { distance = d }, { Text(d.label) }) }
            }
            OutlinedTextField(time, { time = it }, label = { Text("Target time (mm:ss or h:mm:ss)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (seconds != null) Text("Pace: ${paceText(seconds.toDouble(), distance.meters, s.unitSystem)}", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pick = true }) { Text(date?.let { "Race on ${Dates.dayYear(Dates.startOfDay(it))}" } ?: "Add race date") }
                if (date != null) TextButton(onClick = { date = null }) { Text("No date") }
            }
            Button(enabled = seconds != null, onClick = { vm.save(distance, seconds!!, date); nav.popBackStack() }, modifier = Modifier.fillMaxWidth()) { Text("Save goal") }
            if (seconds != null) OutlinedButton(onClick = { nav.navigate(dev.gritmark.activity.workout.PacePlanRoute(0, distance.meters, seconds.toDouble())) }, modifier = Modifier.fillMaxWidth()) {
                Text("Make a race pace plan")
            }
            Text("Tip: mark a run as a race or time trial from its summary to highlight it on the goal chart.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (pick) {
        val state = rememberDatePickerState(initialSelectedDateMillis = (date ?: LocalDate.now().plusWeeks(12)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pick = false },
            confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }; pick = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pick = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}
