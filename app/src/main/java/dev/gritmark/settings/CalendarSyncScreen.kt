package dev.gritmark.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.remind.ReminderMath
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.plan.calendar.CalendarPrefs
import dev.gritmark.plan.calendar.CalendarPrefsStore
import dev.gritmark.plan.calendar.CalendarSync
import dev.gritmark.plan.calendar.DeviceCalendar
import dev.gritmark.plan.data.PlanTransfer
import dev.gritmark.plan.data.SessionKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.time.LocalDate
import javax.inject.Inject

@Serializable object CalendarSyncRoute

@HiltViewModel
class CalendarSyncViewModel @Inject constructor(
    private val store: CalendarPrefsStore,
    val sync: CalendarSync,
) : ViewModel() {
    val prefs = store.prefs.stateIn(viewModelScope, SharingStarted.Eagerly, CalendarPrefs())
    val calendars = MutableStateFlow<List<DeviceCalendar>>(emptyList())
    val message = MutableStateFlow<String?>(null)

    fun refreshCalendars() = viewModelScope.launch {
        calendars.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { sync.calendars() }
    }
    fun update(f: (CalendarPrefs) -> CalendarPrefs) = viewModelScope.launch { store.update(f) }
    fun pick(id: Long) = update { it.copy(calendarId = id, enabled = true) }
    fun createLocal() = viewModelScope.launch {
        val id = sync.createLocalCalendar()
        if (id == null) message.value = "Couldn't create a calendar on this phone. Pick an existing one."
        else { store.update { it.copy(calendarId = id, enabled = true) }; refreshCalendars() }
    }
    fun turnOff(removeUpcoming: Boolean) = viewModelScope.launch {
        store.update { it.copy(enabled = false) }
        if (removeUpcoming) message.value = "Removed ${sync.remove(LocalDate.now())} upcoming events"
    }
    fun removeAll() = viewModelScope.launch { message.value = "Removed ${sync.remove(null)} Gritmark events" }
    fun syncNow() = viewModelScope.launch { message.value = sync.sync()?.message }
}

private val kinds = listOf(SessionKind.LIFT to "Lifts", SessionKind.RUN to "Runs", SessionKind.OTHER to "Other sessions")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarSyncScreen(onBack: () -> Unit, vm: CalendarSyncViewModel = hiltViewModel()) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val calendars by vm.calendars.collectAsStateWithLifecycle()
    val last by vm.sync.lastResult.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val is24h = android.text.format.DateFormat.is24HourFormat(context)
    var granted by remember { mutableStateOf(vm.sync.hasPermission()) }
    var rationale by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var confirmOff by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    // (kind, weekday or null for the default time)
    var picking by remember { mutableStateOf<Pair<SessionKind, Int?>?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        granted = r.values.all { it } && vm.sync.hasPermission()
        if (granted) { vm.refreshCalendars(); choosing = true }
    }
    LaunchedEffect(granted) { if (granted) vm.refreshCalendars() }
    val chosen = calendars.firstOrNull { it.id == prefs.calendarId && it.writable }

    Scaffold(topBar = { BackTopBar("Calendar sync", onBack) }) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Puts your active training plan's sessions in a calendar on this phone and keeps them up to date as the plan changes. " +
                    "Gritmark writes to Android's calendar storage only; if you pick a Google calendar, Android syncs it to Google Calendar. " +
                    "Only events Gritmark created are ever changed or removed.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Sync training plan", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Switch(prefs.enabled, modifier = Modifier.testTag("calendar-sync"), onCheckedChange = { on ->
                            when {
                                !on -> confirmOff = true
                                !granted -> rationale = true
                                prefs.calendarId < 0 || (calendars.isNotEmpty() && chosen == null) -> choosing = true
                                else -> vm.update { it.copy(enabled = true) }
                            }
                        })
                    }
                    if (prefs.enabled && !granted) Text("Calendar permission is off, so nothing is synced.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if (granted) ListItem(
                        headlineContent = { Text("Calendar") },
                        supportingContent = { Text(chosen?.let { label(it) } ?: if (prefs.calendarId >= 0) "Not found: pick another" else "Not chosen") },
                        modifier = Modifier.clickable { vm.refreshCalendars(); choosing = true },
                    )
                    if (prefs.enabled && granted) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(last?.message ?: "Syncs whenever the plan changes", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                            color = if (last?.ok == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = vm::syncNow) { Text("Sync now") }
                    }
                }
            }

            Text("Times", style = MaterialTheme.typography.titleMedium)
            kinds.forEach { (kind, title) ->
                val slot = prefs.slot(kind)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { picking = kind to null }) { Text(ReminderMath.clock(slot.minute, is24h)) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(30, 45, 60, 75, 90, 120).forEach { m ->
                                FilterChip(slot.durationMin == m, { vm.update { it.withSlot(kind, slot.copy(durationMin = m)) } }, { Text(if (m < 60 || m % 60 != 0) "$m min" else "${m / 60} h") })
                            }
                        }
                        if (kind == SessionKind.RUN) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Use the run workout's or pace plan's length when known", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Switch(prefs.runLengthFromWorkout, { on -> vm.update { it.copy(runLengthFromWorkout = on) } })
                        }
                        Text("Different time on some days:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            (1..7).forEach { d ->
                                val o = prefs.overrides[CalendarPrefs.overrideKey(kind, d)]
                                FilterChip(o != null, { picking = kind to d }, { Text(PlanTransfer.dayName(d) + (o?.let { " " + ReminderMath.clock(it, is24h) } ?: "")) })
                            }
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Add ✓ to done sessions", modifier = Modifier.weight(1f))
                Switch(prefs.markDone, { on -> vm.update { it.copy(markDone = on) } })
            }
            Text("Skipped sessions are taken off the calendar. Several sessions of one kind on a day follow one another.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (granted) OutlinedButton(onClick = { confirmRemove = true }) { Text("Remove all Gritmark events") }
            Text("Prefer not to give calendar access? Export a plan as an .ics file from Training plans (⋮ → Export to calendar) and open it in your calendar app; it uses the times above.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.padding(16.dp))
        }
    }

    if (rationale) AlertDialog(
        onDismissRequest = { rationale = false },
        title = { Text("Allow calendar access?") },
        text = { Text("Gritmark needs to read your calendars (to list them and find the events it made) and write events for your plan's sessions. Your diary, body and location data are never written to the calendar.") },
        confirmButton = { TextButton(onClick = { rationale = false; ask.launch(CalendarSync.PERMISSIONS) }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { rationale = false }) { Text("Not now") } },
    )
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("Sync to which calendar?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                calendars.forEach { c ->
                    val note = calendarNote(c)
                    Row(
                        Modifier.fillMaxWidth().then(if (c.writable) Modifier.clickable { vm.pick(c.id); choosing = false } else Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(c.id == prefs.calendarId, { vm.pick(c.id); choosing = false }, enabled = c.writable)
                        Column {
                            Text(label(c), color = if (c.writable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (calendars.none { it.writable }) Text("No calendars you can add events to were found.")
                Text(
                    "Missing a calendar? Android only shares calendars that are synced to this phone: in Google Calendar, Settings → the calendar → Sync. " +
                        "Calendars shared with you need \"Make changes to events\" access.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (calendars.none { it.isLocal && it.name == "Gritmark" }) TextButton(onClick = { vm.createLocal(); choosing = false }) { Text("Create a \"Gritmark\" calendar on this phone") }
                Text("A Google calendar shows the sessions in Google Calendar everywhere; a calendar on this phone keeps them here only.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text("Close") } },
    )
    if (confirmOff) AlertDialog(
        onDismissRequest = { confirmOff = false },
        title = { Text("Turn off calendar sync?") },
        text = { Text("Remove the upcoming sessions Gritmark put in your calendar? Past ones stay.") },
        confirmButton = { TextButton(onClick = { confirmOff = false; vm.turnOff(true) }) { Text("Remove upcoming") } },
        dismissButton = { TextButton(onClick = { confirmOff = false; vm.turnOff(false) }) { Text("Keep them") } },
    )
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text("Remove all Gritmark events?") },
        text = { Text("Deletes every event Gritmark created, past and upcoming, from all calendars. Sync stays ${if (prefs.enabled) "on and puts the plan back next time it changes" else "off"}.") },
        confirmButton = { TextButton(onClick = { confirmRemove = false; vm.removeAll() }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
    )
    message?.let { m ->
        AlertDialog(onDismissRequest = { vm.message.value = null }, text = { Text(m) }, confirmButton = { TextButton(onClick = { vm.message.value = null }) { Text("OK") } })
    }
    picking?.let { (kind, day) ->
        val minute = if (day == null) prefs.slot(kind).minute else prefs.minuteFor(kind, day)
        val state = rememberTimePickerState(minute / 60, minute % 60, is24h)
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text(kinds.first { it.first == kind }.second + (day?.let { " on " + PlanTransfer.dayName(it) } ?: "")) },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton(onClick = {
                    val m = state.hour * 60 + state.minute
                    vm.update { if (day == null) it.withSlot(kind, it.slot(kind).copy(minute = m)) else it.withOverride(kind, day, m) }
                    picking = null
                }) { Text("OK") }
            },
            dismissButton = {
                Row {
                    if (day != null && prefs.overrides.containsKey(CalendarPrefs.overrideKey(kind, day))) TextButton(onClick = { vm.update { it.withOverride(kind, day, null) }; picking = null }) { Text("Use default") }
                    TextButton(onClick = { picking = null }) { Text("Cancel") }
                }
            },
        )
    }
}

private fun label(c: DeviceCalendar) = when {
    c.isLocal -> c.name + " (this phone)"
    c.isPrimary -> "My calendar · ${c.account}"
    c.account.isBlank() || c.account == c.name -> c.name
    else -> "${c.name} · ${c.account}"
}

/** Why a calendar can't be picked, or what to know before picking it. */
private fun calendarNote(c: DeviceCalendar): String? = when {
    !c.writable -> "View-only: can't add events"
    !c.synced && !c.isLocal -> "Not synced: events would stay on this phone"
    !c.visible -> "Hidden in your calendar app"
    else -> null
}
