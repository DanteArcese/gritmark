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
    fun finish(then: (Long?) -> Unit) = viewModelScope.launch { then(recorder.finish()) }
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

    Scaffold(topBar = { BackTopBar(live?.type?.title ?: "Recording", { nav.popBackStack() }) }) { p ->
        if (live == null) { EmptyState("Not recording", "Start from the Move tab.", Modifier.padding(p)); return@Scaffold }
        Column(Modifier.fillMaxSize().padding(p)) {
            RouteMap(live.route, Modifier.fillMaxWidth().weight(1f), follow = true, planned = live.planned)
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val status = when {
                    live.status == RecordingStatus.PAUSED -> "Paused"
                    live.route.isEmpty() -> "Waiting for GPS… (${live.gpsAccuracy?.let { "±${it.toInt()} m" } ?: "no fix yet"})"
                    live.autoPaused -> "Auto-paused"
                    else -> "Recording · GPS ±${live.gpsAccuracy?.toInt() ?: "?"} m"
                }
                Text(status, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                live.remainingMeters?.let { left ->
                    Text("${live.plannedName ?: "Route"}: ${Format.distance(left, u)} to go", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                }
                Row(Modifier.fillMaxWidth()) {
                    BigStat("Time", Format.clock(live.movingSeconds), Modifier.weight(1f))
                    BigStat("Distance", Format.distance(live.distanceMeters, u), Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth()) {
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
    if (confirmFinish) AlertDialog(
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
