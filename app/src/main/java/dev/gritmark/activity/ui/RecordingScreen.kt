package dev.gritmark.activity.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.activity.record.RecordingController
import dev.gritmark.activity.record.RecordingStatus
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.ui.components.EmptyState
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RecordingViewModel @Inject constructor(private val recorder: RecordingController, settings: SettingsRepository) : ViewModel() {
    val stats = recorder.stats
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    fun pause() = recorder.pause()
    fun resume() = recorder.resume()
    fun skipStep() = recorder.skipStep()
    fun keepRecording() = recorder.keepRecording()
    val autoFinished = recorder.autoFinished
    fun finish(distanceM: Double = 0.0, elevationM: Double = 0.0, then: (Long?) -> Unit) = viewModelScope.launch {
        val id = recorder.finish(distanceM, elevationM)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { then(id) }
    }
    fun discard(then: () -> Unit) = viewModelScope.launch { recorder.discard(); then() }
}

@Composable
fun RecordingScreen(nav: NavController, vm: RecordingViewModel = hiltViewModel()) {
    val st by vm.stats.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    var confirmFinish by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val u = s.unitSystem
    val live = st
    // Auto-finish (#35) saved the run: open it.
    val saved by vm.autoFinished.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(saved) {
        saved?.let { id -> vm.autoFinished.value = null; nav.popBackStack(); nav.navigate(ActivityDetailRoute(id)) }
    }

    Scaffold(topBar = { BackTopBar(live?.type?.title ?: "Recording", { nav.popBackStack() }) }) { p ->
        if (live == null) { EmptyState("Not recording", "Start from the Move tab.", Modifier.padding(p)); return@Scaffold }
        Column(Modifier.fillMaxSize().padding(p)) {
            if (live.indoor) androidx.compose.foundation.layout.Spacer(Modifier.weight(0.2f))
            else RouteMap(live.route, Modifier.fillMaxWidth().weight(1f), follow = true, planned = live.planned)
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val status = when {
                    live.indoor -> if (live.status == RecordingStatus.PAUSED) "Paused · indoor" else "Recording indoors · no GPS"
                    live.status == RecordingStatus.PAUSED -> "Paused"
                    live.route.isEmpty() -> "Waiting for GPS… (${live.gpsAccuracy?.let { "±${it.toInt()} m" } ?: "no fix yet"})"
                    live.autoPaused -> "Auto-paused"
                    else -> "Recording · GPS ±${live.gpsAccuracy?.toInt() ?: "?"} m"
                }
                Text(status, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                live.remainingMeters?.let { left ->
                    Text("${live.plannedName ?: "Route"}: ${Format.distance(left, u)} to go", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                }
                live.autoFinishIn?.let { left ->
                    androidx.compose.material3.Card(
                        Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Workout complete. Saving in $left s", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            Button(onClick = vm::keepRecording) { Text("Keep recording") }
                        }
                    }
                }
                live.workout?.let { WorkoutPanel(it, live.status == RecordingStatus.RECORDING, u, vm::skipStep) }
                if (live.indoor) Row(Modifier.fillMaxWidth()) { BigStat("Time", Format.clock(live.movingSeconds), Modifier.weight(1f)) }
                else Row(Modifier.fillMaxWidth()) {
                    BigStat("Time", Format.clock(live.movingSeconds), Modifier.weight(1f))
                    BigStat("Distance", Format.distance(live.distanceMeters, u), Modifier.weight(1f))
                }
                if (!live.indoor) Row(Modifier.fillMaxWidth()) {
                    BigStat(if (live.type.showsPace) "Current pace" else "Speed", paceOrSpeed(live.type, live.currentSpeedMps, u), Modifier.weight(1f))
                    BigStat(if (live.type.showsPace) "Avg pace" else "Avg speed", paceOrSpeed(live.type, live.averageSpeedMps, u), Modifier.weight(1f))
                    BigStat("Climb", Format.elevation(live.elevationGainMeters, u), Modifier.weight(0.7f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (live.status == RecordingStatus.RECORDING) {
                        Button(onClick = vm::pause, modifier = Modifier.weight(1f).height(56.dp)) { Text("Pause") }
                    } else {
                        Button(onClick = { vm.resume() }, modifier = Modifier.weight(1f).height(56.dp)) { Text("Resume") }
                        Button(
                            onClick = { confirmFinish = true }, modifier = Modifier.weight(1f).height(56.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                        ) { Text("Finish") }
                    }
                }
                if (live.status == RecordingStatus.PAUSED) OutlinedButton(onClick = { confirmDiscard = true }, modifier = Modifier.fillMaxWidth()) { Text("Discard") }
            }
        }
    }
    val indoorLive = live?.indoor == true
    if (confirmFinish && indoorLive) IndoorFinishDialog(u, onDismiss = { confirmFinish = false }) { dist, climb ->
        confirmFinish = false
        vm.finish(dist, climb) { id -> nav.popBackStack(); if (id != null) nav.navigate(ActivityDetailRoute(id)) }
    }
    if (confirmFinish && !indoorLive) AlertDialog(
        onDismissRequest = { confirmFinish = false },
        title = { Text("Save activity?") },
        confirmButton = {
            TextButton(onClick = {
                confirmFinish = false
                vm.finish { id -> nav.popBackStack(); if (id != null) nav.navigate(ActivityDetailRoute(id)) }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Cancel") } },
    )
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("Discard this activity?") },
        text = { Text("The recorded route will be deleted.") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; vm.discard { nav.popBackStack() } }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Cancel") } },
    )
}

@Composable
private fun BigStat(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WorkoutPanel(w: dev.gritmark.activity.record.WorkoutLive, recording: Boolean, u: dev.gritmark.core.units.UnitSystem, onSkip: () -> Unit) {
    val wt = dev.gritmark.activity.workout.WorkoutText
    androidx.compose.material3.Card(
        Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val c = w.current
            if (c == null) {
                Text("${w.name}: done", style = MaterialTheme.typography.titleMedium)
                Text("Every step is complete. Keep going or finish the recording.", style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            val pl = w.plan
            Text(
                if (pl != null) "${if (pl.splitM > 1500) "Mile" else "Km"} ${c.index + 1} of ${w.steps.size} · goal ${Format.clock(Math.round(pl.goalSeconds))}"
                else "Step ${c.index + 1} of ${w.steps.size}${c.rep?.let { " · $it" }.orEmpty()}",
                style = MaterialTheme.typography.labelMedium,
            )
            w.planStatus?.let { st ->
                val behind = st.aheadSeconds < -1.5
                Text(
                    dev.gritmark.activity.workout.PlanCues.aheadWords(st.aheadSeconds).replaceFirstChar { it.uppercase() } +
                        (if (kotlin.math.abs(st.aheadSeconds) >= 2) " (${dev.gritmark.activity.workout.WorkoutText.shortDistance(kotlin.math.abs(st.aheadMeters), u)})" else "") +
                        " · projected ${Format.clock(Math.round(st.projectedSeconds))}",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (behind) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                )
                Text("This split: target ${Format.clock(Math.round(st.targetSplitSeconds))}", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.type.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                Text(wt.remaining(c, w.progress.remaining, u), style = MaterialTheme.typography.headlineSmall)
            }
            wt.pace(c.pace, u)?.let { target ->
                val v = w.stepSecPerKm?.let { p -> c.pace?.let { dev.gritmark.activity.workout.compare(p, it) } }
                val color = when (v) { -1 -> MaterialTheme.colorScheme.tertiary; 1 -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.onSecondaryContainer }
                Text("Target $target · step ${wt.paceValue(w.stepSecPerKm, u)}${wt.verdict(v)?.let { " · $it" }.orEmpty()}", color = color, style = MaterialTheme.typography.bodyMedium)
            }
            if (c.note.isNotBlank()) Text(c.note, style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(w.next?.let { "Next: ${it.title(u == dev.gritmark.core.units.UnitSystem.METRIC)}" } ?: "Last step", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                if (recording) TextButton(onClick = onSkip) { Text("Skip step") }
            }
        }
    }
}

/** Indoor finish: the distance (and climb) shown on the treadmill, in the user's units. */
@Composable
private fun IndoorFinishDialog(u: dev.gritmark.core.units.UnitSystem, onDismiss: () -> Unit, onSave: (Double, Double) -> Unit) {
    var dist by remember { mutableStateOf("") }
    var climb by remember { mutableStateOf("") }
    val d = dist.replace(',', '.').toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save indoor activity") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enter what the treadmill (or bike) shows. Pace for the run and each workout step comes from it.", style = MaterialTheme.typography.bodySmall)
                androidx.compose.material3.OutlinedTextField(dist, { dist = it }, singleLine = true, label = { Text("Distance (${dev.gritmark.core.units.Units.distanceUnit(u)})") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                androidx.compose.material3.OutlinedTextField(climb, { climb = it }, singleLine = true, label = { Text("Climb (${dev.gritmark.core.units.Units.elevationUnit(u)}, optional)") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
            }
        },
        confirmButton = {
            TextButton(enabled = d != null && d > 0, onClick = {
                val m = d!! * dev.gritmark.core.units.Units.metersPerDistanceUnit(u)
                val c = climb.replace(',', '.').toDoubleOrNull()?.let { if (u == dev.gritmark.core.units.UnitSystem.METRIC) it else it / 3.28084 } ?: 0.0
                onSave(m, c)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
