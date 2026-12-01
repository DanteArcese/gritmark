package dev.gritmark.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.activity.data.Activity
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.record.RecordingController
import dev.gritmark.activity.ui.ActivityDetailRoute
import dev.gritmark.activity.ui.RecordingRoute
import dev.gritmark.activity.ui.paceOrSpeed
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.components.ProgressRow
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.components.StatBlock
import dev.gritmark.core.ui.nav.EatRoute
import dev.gritmark.core.ui.nav.TabTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.nutrition.data.NutritionMath
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import dev.gritmark.nutrition.ui.nutrients
import dev.gritmark.progress.EnergyMath
import dev.gritmark.progress.Trends
import dev.gritmark.workout.data.WorkoutRepository
import dev.gritmark.workout.data.WorkoutSummary
import dev.gritmark.workout.ui.LiveWorkoutRoute
import dev.gritmark.workout.ui.WorkoutDetailRoute
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class TodayState(
    val settings: UserSettings = UserSettings(),
    val totals: Map<String, Double> = emptyMap(),
    val targets: Map<String, Double?> = emptyMap(),
    val workouts: List<WorkoutSummary> = emptyList(),
    val activities: List<Activity> = emptyList(),
    val weekSessions: Int = 0,
    val weekDistance: Double = 0.0,
    val trainingStreak: Int = 0,
    val loggingStreak: Int = 0,
) {
    val exerciseKcal: Double get() =
        workouts.sumOf { EnergyMath.strength(settings.bodyWeightKg, ((it.endedAt ?: it.startedAt) - it.startedAt) / 1000) } +
            activities.sumOf { EnergyMath.activity(it.type, settings.bodyWeightKg, it.distanceMeters, it.movingSeconds, it.elevationGainMeters) }
    val burnKcal: Double get() = EnergyMath.restingPerDay(settings.bodyWeightKg) + exerciseKcal
}

@HiltViewModel
class TodayViewModel @Inject constructor(
    workouts: WorkoutRepository,
    activities: ActivityRepository,
    nutrition: NutritionRepository,
    settings: SettingsRepository,
    recorder: RecordingController,
    val updates: dev.gritmark.core.update.UpdateManager,
) : ViewModel() {
    fun installUpdate(r: dev.gritmark.core.update.ReleaseInfo) = viewModelScope.launch { updates.install(r, interactive = true) }
    private val today = LocalDate.now()
    val activeWorkout = workouts.observeActiveWorkout().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val recording = recorder.stats

    val state = combine(
        settings.settings,
        nutrition.observeDay(today),
        nutrition.observeTargets(),
        combine(workouts.observeHistory(), activities.observeFinished()) { w, a -> w to a },
        nutrition.observeLoggedDates(),
    ) { s, diary, targets, (ws, acts), loggedDates ->
        val weekStart = Dates.startOfDay(Trends.weekStart(today))
        val dayStart = Dates.startOfDay(today)
        val trainingDays = (ws.map { Dates.toDate(it.startedAt) } + acts.map { Dates.toDate(it.startedAt) }).toSet()
        TodayState(
            settings = s,
            totals = NutritionMath.sum(diary.map { it.nutrients() }),
            targets = targets,
            workouts = ws.filter { it.startedAt >= dayStart },
            activities = acts.filter { it.startedAt >= dayStart },
            weekSessions = ws.count { it.startedAt >= weekStart } + acts.count { it.startedAt >= weekStart },
            weekDistance = acts.filter { it.startedAt >= weekStart }.sumOf { it.distanceMeters },
            trainingStreak = Trends.streak(trainingDays, today),
            loggingStreak = Trends.streak(loggedDates.toSet(), today),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TodayState())

    init { viewModelScope.launch { recorder.restore() } }
}

@Composable
fun TodayScreen(nav: NavController, onSettings: () -> Unit, vm: TodayViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val activeWorkout by vm.activeWorkout.collectAsStateWithLifecycle()
    val recording by vm.recording.collectAsStateWithLifecycle()
    val u = st.settings.unitSystem

    Scaffold(topBar = { TabTopBar("Today", onSettings) }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text(Dates.dayYear(System.currentTimeMillis()), style = MaterialTheme.typography.titleMedium) }
            item { UpdateCard(vm, onSettings) }
            item { dev.gritmark.plan.ui.TodayPlanCard(nav) }
            item { dev.gritmark.activity.goal.RunningGoalCard(nav, showPrompt = false, withChart = false) }
            item { dev.gritmark.progress.CheckInCard(onChangeGoal = onSettings, compact = true) }
            item { CrashCard(onReport = { nav.navigate(dev.gritmark.core.feedback.FeedbackRoute(fromCrash = true)) }) }
            activeWorkout?.let { w ->
                item { Banner("${w.name} in progress", "Started ${Dates.time(w.startedAt)}", Icons.Filled.FitnessCenter) { nav.navigate(LiveWorkoutRoute) } }
            }
            recording?.let { r ->
                item { Banner("${r.type.title} recording", "${Format.distance(r.distanceMeters, u)} · ${Format.clock(r.movingSeconds)}", Icons.Filled.PlayArrow) { nav.navigate(RecordingRoute) } }
            }
            item {
                SectionCard("Energy", Modifier.clickable { nav.navigate(EatRoute) }) {
                    val eaten = st.totals[Nutrients.ENERGY] ?: 0.0
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatBlock("Eaten", "${eaten.toInt()} kcal")
                        StatBlock("Est. burn", "${st.burnKcal.toInt()} kcal")
                        StatBlock(if (eaten <= st.burnKcal) "Deficit" else "Surplus", "${kotlin.math.abs(st.burnKcal - eaten).toInt()} kcal")
                    }
                    Text(
                        "Burn ≈ resting (${EnergyMath.restingPerDay(st.settings.bodyWeightKg).toInt()}) + exercise (${st.exerciseKcal.toInt()}). A rough estimate from body weight.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ProgressRow("Energy target", eaten, st.targets[Nutrients.ENERGY], "kcal")
                    ProgressRow("Protein", st.totals[Nutrients.PROTEIN] ?: 0.0, st.targets[Nutrients.PROTEIN], "g", MaterialTheme.colorScheme.secondary)
                    ProgressRow("Carbs", st.totals[Nutrients.CARBS] ?: 0.0, st.targets[Nutrients.CARBS], "g", MaterialTheme.colorScheme.tertiary)
                    ProgressRow("Fat", st.totals[Nutrients.FAT] ?: 0.0, st.targets[Nutrients.FAT], "g", MaterialTheme.colorScheme.error)
                }
            }
            item {
                SectionCard("Today's training") {
                    if (st.workouts.isEmpty() && st.activities.isEmpty()) {
                        Text("Nothing yet. Start a workout on Train or a run on Move.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    st.workouts.forEach { w ->
                        ListItem(
                            headlineContent = { Text(w.name) },
                            supportingContent = { Text("${w.setCount} sets · ${Format.weight(w.volumeKg, u)} volume") },
                            leadingContent = { Icon(Icons.Filled.FitnessCenter, null) },
                            modifier = Modifier.clickable { nav.navigate(WorkoutDetailRoute(w.id)) },
                        )
                    }
                    st.activities.forEach { a ->
                        ListItem(
                            headlineContent = { Text(a.title) },
                            supportingContent = { Text("${Format.distance(a.distanceMeters, u)} · ${Format.clock(a.movingSeconds)} · ${paceOrSpeed(a.type, a.avgSpeedMps, u)}") },
                            leadingContent = { Icon(Icons.Filled.PlayArrow, null) },
                            modifier = Modifier.clickable { nav.navigate(ActivityDetailRoute(a.id)) },
                        )
                    }
                }
            }
            item {
                SectionCard("This week") {
                    val g = st.settings
                    if (g.weeklySessionGoal > 0) ProgressRow("Sessions", st.weekSessions.toDouble(), g.weeklySessionGoal.toDouble(), "")
                    else Text("Sessions: ${st.weekSessions}")
                    if (g.weeklyDistanceGoalM > 0) ProgressRow(
                        "Distance", dev.gritmark.core.units.Units.distanceFromMeters(st.weekDistance, u),
                        dev.gritmark.core.units.Units.distanceFromMeters(g.weeklyDistanceGoalM, u), dev.gritmark.core.units.Units.distanceUnit(u),
                    ) else Text("Distance: ${Format.distance(st.weekDistance, u)}")
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatBlock("Training streak", "${st.trainingStreak} day${if (st.trainingStreak == 1) "" else "s"}")
                        StatBlock("Food log streak", "${st.loggingStreak} day${if (st.loggingStreak == 1) "" else "s"}")
                    }
                }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(16.dp)) }
        }
    }
}

@Composable
private fun Banner(title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null)
            Column(Modifier.padding(start = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(sub, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun UpdateCard(vm: TodayViewModel, onSettings: () -> Unit) {
    val st by vm.updates.state.collectAsStateWithLifecycle()
    val s = st
    if (s !is dev.gritmark.core.update.UpdateState.Available && s !is dev.gritmark.core.update.UpdateState.Downloading) return
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                when (s) {
                    is dev.gritmark.core.update.UpdateState.Available -> {
                        Text("Gritmark ${s.release.versionName} is ready", style = MaterialTheme.typography.titleMedium)
                        Text("Installing restarts the app. Your data stays.", style = MaterialTheme.typography.bodySmall)
                    }
                    is dev.gritmark.core.update.UpdateState.Downloading -> Text("Downloading ${s.release.versionName}… ${(s.progress * 100).toInt()}%")
                    else -> Unit
                }
            }
            if (s is dev.gritmark.core.update.UpdateState.Available) {
                if (vm.updates.canInstall()) androidx.compose.material3.Button(onClick = { vm.installUpdate(s.release) }) { Text("Update") }
                else androidx.compose.material3.TextButton(onClick = onSettings) { Text("Set up") }
            }
        }
    }
}

@Composable
private fun CrashCard(onReport: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var crash by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(dev.gritmark.core.feedback.CrashLog.read(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { crash = dev.gritmark.core.feedback.CrashLog.read(context); onPauseOrDispose {} }
    if (crash == null) return
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text("Gritmark closed unexpectedly last time", style = MaterialTheme.typography.titleMedium)
            Text("Sending the crash report helps fix it. You'll see exactly what's sent.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                androidx.compose.material3.Button(onClick = onReport) { Text("Report") }
                androidx.compose.material3.TextButton(onClick = { dev.gritmark.core.feedback.CrashLog.clear(context); crash = null }) { Text("Dismiss") }
            }
        }
    }
}
