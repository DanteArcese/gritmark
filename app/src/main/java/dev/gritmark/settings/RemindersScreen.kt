package dev.gritmark.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.remind.Reminder
import dev.gritmark.core.remind.ReminderMath
import dev.gritmark.core.remind.ReminderType
import dev.gritmark.core.remind.Reminders
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.plan.data.PlanTransfer
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable object RemindersRoute

@HiltViewModel
class RemindersViewModel @Inject constructor(private val repo: SettingsRepository) : ViewModel() {
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    fun update(f: (Reminders) -> Reminders) = viewModelScope.launch { repo.setReminders(f(repo.settings.first().reminders)) }
    fun set(t: ReminderType, r: Reminder) = update { it.with(t, r) }
}

private data class Row(val type: ReminderType, val title: String, val help: String, val days: Boolean)

private val rows = listOf(
    Row(ReminderType.TRAINING, "Training", "On training days: today's planned session (with a plan) or a nudge to train. Skipped once you've trained.", true),
    Row(ReminderType.MISSED, "Missed-session nudge", "One evening reminder on training days if nothing is logged yet.", false),
    Row(ReminderType.WEIGH_IN, "Weigh-in", "Skipped if you've already logged today's weight.", true),
    Row(ReminderType.FOOD, "Food log", "Daily, if you've logged fewer entries than the minimum.", false),
    Row(ReminderType.STREAK, "Weekly goal at risk", "Daily check against your weekly session goal: only when you need a session on every remaining day.", false),
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RemindersScreen(onBack: () -> Unit, vm: RemindersViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val r = s.reminders
    val context = LocalContext.current
    val is24h = android.text.format.DateFormat.is24HourFormat(context)
    var picking by remember { mutableStateOf<ReminderType?>(null) }
    fun canNotify() = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(canNotify()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }

    Scaffold(topBar = { BackTopBar("Reminders", onBack) }) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "All reminders are off until you turn them on, and stay quiet when the thing is already done. Each has its own notification channel, so you can also silence it in Android settings.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!allowed) OutlinedButton(onClick = { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow notifications") }
            rows.forEach { row ->
                val rem = r.of(row.type)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(row.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Switch(rem.enabled, modifier = Modifier.testTag("reminder-${row.type.name}"), onCheckedChange = { on ->
                                vm.set(row.type, (if (row.type == ReminderType.MISSED) r.missed else rem).copy(enabled = on))
                                if (on && !canNotify() && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                            })
                        }
                        Text(row.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (rem.enabled) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("At", Modifier.padding(end = 8.dp))
                                TextButton(onClick = { picking = row.type }) { Text(ReminderMath.clock(rem.minute, is24h)) }
                            }
                            if (row.days) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                (1..7).forEach { d ->
                                    FilterChip(d in rem.days, { vm.set(row.type, rem.copy(days = if (d in rem.days) rem.days - d else rem.days + d)) }, { Text(PlanTransfer.dayName(d)) })
                                }
                            }
                            if (row.type == ReminderType.MISSED) Text(
                                if (r.training.days.size == 7) "Every day" else "On " + r.training.days.sorted().joinToString { PlanTransfer.dayName(it) } + " (your training days)",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (row.type == ReminderType.FOOD) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.Center) {
                                Text("Fewer than", Modifier.padding(end = 4.dp).align(Alignment.CenterVertically))
                                (1..5).forEach { n -> FilterChip(r.foodMinEntries == n, { vm.update { it.copy(foodMinEntries = n) } }, { Text("$n") }) }
                                Text("entries", Modifier.padding(start = 4.dp).align(Alignment.CenterVertically))
                            }
                            if (row.type == ReminderType.STREAK && s.weeklySessionGoal <= 0) Text(
                                "Set a weekly session goal in Settings first.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.padding(16.dp))
        }
    }

    picking?.let { t ->
        val rem = if (t == ReminderType.MISSED) r.missed else r.of(t)
        val state = rememberTimePickerState(rem.minute / 60, rem.minute % 60, is24h)
        AlertDialog(
            onDismissRequest = { picking = null },
            text = { TimePicker(state) },
            confirmButton = { TextButton(onClick = { vm.set(t, rem.copy(minute = state.hour * 60 + state.minute)); picking = null }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { picking = null }) { Text("Cancel") } },
        )
    }
}
