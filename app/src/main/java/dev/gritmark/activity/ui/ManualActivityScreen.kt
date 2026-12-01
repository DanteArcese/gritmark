package dev.gritmark.activity.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import dev.gritmark.activity.data.Activity
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.core.units.Units
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** Add an activity by hand, or edit one without a GPS track (#11). */
@Serializable data class ManualActivityRoute(val id: Long = 0)

/** "45:00", "1:05:30", "45" (minutes) → seconds. */
fun parseDuration(s: String): Long? {
    val t = s.trim()
    t.toLongOrNull()?.let { return it * 60 }
    val p = t.split(":").map { it.toLongOrNull() ?: return null }
    return when (p.size) { 2 -> p[0] * 60 + p[1]; 3 -> p[0] * 3600 + p[1] * 60 + p[2]; else -> null }?.takeIf { it > 0 }
}

@HiltViewModel
class ManualActivityViewModel @Inject constructor(
    private val repo: ActivityRepository,
    settings: SettingsRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val id = handle.toRoute<ManualActivityRoute>().id
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    val existing = MutableStateFlow<Activity?>(null)
    val loaded = MutableStateFlow(id == 0L)
    init { if (id > 0) viewModelScope.launch { existing.value = repo.get(id); loaded.value = true } }
    fun save(a: Activity, then: (Long) -> Unit) = viewModelScope.launch {
        val saved = repo.saveManual(a)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { then(saved) }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ManualActivityScreen(nav: NavController, vm: ManualActivityViewModel = hiltViewModel()) {
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val e by vm.existing.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    if (!loaded) return
    val u = s.unitSystem
    val zone = ZoneId.systemDefault()
    var type by remember(e) { mutableStateOf(e?.type ?: ActivityType.RUN) }
    var indoor by remember(e) { mutableStateOf(e?.indoor ?: false) }
    var start by remember(e) { mutableStateOf(e?.startedAt ?: (System.currentTimeMillis() - 3_600_000)) }
    var duration by remember(e) { mutableStateOf(e?.movingSeconds?.let { Format.clock(it) } ?: "") }
    var distance by remember(e) { mutableStateOf(e?.distanceMeters?.takeIf { it > 0 }?.let { Format.number(Units.distanceFromMeters(it, u), 2) } ?: "") }
    var climb by remember(e) { mutableStateOf(e?.elevationGainMeters?.takeIf { it > 0 }?.let { Format.number(Units.elevationFromMeters(it, u), 0) } ?: "") }
    var title by remember(e) { mutableStateOf(e?.title.orEmpty()) }
    var notes by remember(e) { mutableStateOf(e?.notes.orEmpty()) }
    var race by remember(e) { mutableStateOf(e?.isRace ?: false) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    val secs = parseDuration(duration)
    val meters = distance.replace(',', '.').toDoubleOrNull()?.let { it * Units.metersPerDistanceUnit(u) }

    Scaffold(topBar = { BackTopBar(if (e == null) "Add activity" else "Edit activity", { nav.popBackStack() }) }) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActivityType.entries.forEach { t -> FilterChip(type == t, { type = t }, { Text(t.title) }) }
            }
            if (type != ActivityType.HIKE) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (type == ActivityType.RIDE) "Indoor (trainer)" else "Indoor (treadmill)", Modifier.weight(1f))
                Switch(indoor, { indoor = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { pickDate = true }) { Text(Dates.dayYear(start)) }
                TextButton(onClick = { pickTime = true }) { Text(Dates.time(start)) }
            }
            OutlinedTextField(duration, { duration = it }, label = { Text("Moving time (h:mm:ss or minutes)") }, singleLine = true, isError = duration.isNotBlank() && secs == null, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(distance, { distance = it }, label = { Text("Distance (${Units.distanceUnit(u)})") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            if (secs != null && meters != null && meters > 0) Text(
                if (type.showsPace) "Pace ${Format.pace(meters / secs, u)}" else "Speed ${Format.speed(meters / secs, u)}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            )
            OutlinedTextField(climb, { climb = it }, label = { Text("Climb (${Units.elevationUnit(u)}, optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(title, { title = it }, label = { Text("Title (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())
            if (type == ActivityType.RUN) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Race / time trial")
                    Text("Counts as a best effort when the distance is a standard one (1 km, mile, 5K, 10K, half).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(race, { race = it })
            }
            Button(enabled = secs != null, onClick = {
                val c = climb.replace(',', '.').toDoubleOrNull()?.let { if (u == UnitSystem.METRIC) it else it / 3.28084 } ?: 0.0
                val base = e ?: Activity(type = type, startedAt = start, title = "")
                vm.save(base.copy(
                    type = type, indoor = indoor && type != ActivityType.HIKE, startedAt = start, movingSeconds = secs ?: 0,
                    distanceMeters = meters ?: 0.0, elevationGainMeters = c, title = title.trim(), notes = notes.trim(),
                    isRace = race && type == ActivityType.RUN,
                )) { id -> nav.popBackStack(); if (e == null) nav.navigate(ActivityDetailRoute(id)) }
            }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
    }
    val at = Instant.ofEpochMilli(start).atZone(zone)
    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = at.toLocalDate().toEpochDay() * 86_400_000)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms -> start = LocalDate.ofEpochDay(ms / 86_400_000).atTime(at.toLocalTime()).atZone(zone).toInstant().toEpochMilli() }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    if (pickTime) {
        val state = rememberTimePickerState(at.hour, at.minute, android.text.format.DateFormat.is24HourFormat(LocalContext.current))
        AlertDialog(
            onDismissRequest = { pickTime = false },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton(onClick = { start = at.toLocalDate().atTime(state.hour, state.minute).atZone(zone).toInstant().toEpochMilli(); pickTime = false }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
        )
    }
}
