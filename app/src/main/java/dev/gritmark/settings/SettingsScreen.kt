package dev.gritmark.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.backup.BackupManager
import androidx.core.net.toUri
import dev.gritmark.core.body.BodyRepository
import dev.gritmark.core.update.ReleaseInfo
import dev.gritmark.core.update.UpdateManager
import dev.gritmark.core.update.UpdateState
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.core.health.HealthConnectStatus
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.settings.ThemeMode
import dev.gritmark.core.settings.UserSettings
import dev.gritmark.core.ui.components.NumberInputDialog
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.core.units.Units
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val body: BodyRepository,
    private val backups: BackupManager,
    val health: HealthConnectManager,
    val updates: UpdateManager,
    calendar: dev.gritmark.plan.calendar.CalendarPrefsStore,
    private val autoBackup: dev.gritmark.core.backup.AutoBackup,
) : ViewModel() {
    val autoBackupPrefs = autoBackup.prefs
    val autoBackupRunning = kotlinx.coroutines.flow.MutableStateFlow(false)
    fun chooseBackupTarget(uri: android.net.Uri, mode: dev.gritmark.core.backup.AutoBackupMode, label: String) = viewModelScope.launch {
        autoBackup.choose(uri, mode, label); backUpNow()
    }
    fun setAutoBackup(on: Boolean) = viewModelScope.launch { autoBackup.setEnabled(on) }
    fun setAutoBackupDays(d: Int) = viewModelScope.launch { autoBackup.setEveryDays(d) }
    fun backUpNow() = viewModelScope.launch {
        autoBackupRunning.value = true
        try { autoBackup.run(force = true) } finally { autoBackupRunning.value = false }
    }
    val calendarPrefs = calendar.prefs
    fun setAutoUpdate(v: Boolean) = viewModelScope.launch { repo.setAutoUpdate(v) }
    fun setBodyGoal(g: dev.gritmark.progress.BodyGoal) = viewModelScope.launch { repo.setBodyGoal(g) }
    fun setBarbell(b: dev.gritmark.workout.data.BarbellSetup) = viewModelScope.launch { repo.setBarbell(b) }
    fun setVoiceCues(v: Boolean) = viewModelScope.launch { repo.setVoiceCues(v) }
    fun setSpokenSplits(v: Boolean) = viewModelScope.launch { repo.setSpokenSplits(v) }
    fun setOffPaceAlerts(v: Boolean) = viewModelScope.launch { repo.setOffPaceAlerts(v) }
    fun setAutoFinish(v: Boolean) = viewModelScope.launch { repo.setAutoFinish(v) }
    fun checkUpdates() = viewModelScope.launch { updates.check() }
    fun installUpdate(r: ReleaseInfo) = viewModelScope.launch { updates.install(r, interactive = true) }
    val backupMessage = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    fun backup(out: java.io.OutputStream?) = viewModelScope.launch {
        backupMessage.value = runCatching { out?.use { backups.backup(it) } ?: error("Couldn't open the file") }
            .fold({ "Backup saved." }, { "Backup failed: ${it.message}" })
    }

    fun restore(input: java.io.InputStream?, restart: () -> Unit) = viewModelScope.launch {
        runCatching { input?.use { backups.restore(it) } ?: error("Couldn't open the file") }
            .onSuccess { restart() }
            .onFailure { backupMessage.value = "Restore failed: ${it.message}" }
    }
    val healthGranted = health.granted
    fun refreshHealth() = viewModelScope.launch { health.refreshGranted() }
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    fun setUnits(v: UnitSystem) = viewModelScope.launch { repo.setUnitSystem(v) }
    fun setTheme(v: ThemeMode) = viewModelScope.launch { repo.setThemeMode(v) }
    fun setBodyWeight(kg: Double) = viewModelScope.launch { body.add(kg) }
    fun setSessionGoal(n: Int) = viewModelScope.launch { repo.setWeeklySessionGoal(n) }
    fun setDistanceGoal(m: Double) = viewModelScope.launch { repo.setWeeklyDistanceGoalM(m) }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onFeedback: () -> Unit = {}, onReminders: () -> Unit = {}, onCalendar: () -> Unit = {}, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    var editWeight by remember { mutableStateOf(false) }
    var editSessions by remember { mutableStateOf(false) }
    var editDistance by remember { mutableStateOf(false) }

    Scaffold(topBar = { BackTopBar("Settings", onBack) }) { p ->
        Column(Modifier.fillMaxSize().padding(p).verticalScroll(rememberScrollState())) {
            SettingHeader("Units")
            ChipRow(UnitSystem.entries, s.unitSystem, { if (it == UnitSystem.METRIC) "Metric (kg, km)" else "Imperial (lb, mi)" }, vm::setUnits)

            SettingHeader("Theme")
            ChipRow(ThemeMode.entries, s.themeMode, { it.name.lowercase().replaceFirstChar(Char::uppercase) }, vm::setTheme)

            SettingHeader("Body")
            ListItem(
                headlineContent = { Text("Body weight") },
                supportingContent = { Text("Used for calorie burn estimates. Changing it logs a weigh-in.") },
                trailingContent = { Text(Format.weight(s.bodyWeightKg, s.unitSystem)) },
                modifier = Modifier.clickable { editWeight = true },
            )

            SettingHeader("Weekly goals")
            ListItem(
                headlineContent = { Text("Sessions per week") },
                supportingContent = { Text("Workouts, runs, rides, walks and hikes") },
                trailingContent = { Text(if (s.weeklySessionGoal > 0) s.weeklySessionGoal.toString() else "Off") },
                modifier = Modifier.clickable { editSessions = true },
            )
            ListItem(
                headlineContent = { Text("Distance per week") },
                trailingContent = { Text(if (s.weeklyDistanceGoalM > 0) Format.distance(s.weeklyDistanceGoalM, s.unitSystem) else "Off") },
                modifier = Modifier.clickable { editDistance = true },
            )

            SettingHeader("Body goal")
            BodyGoalSection(s, vm)

            SettingHeader("Barbell")
            BarbellSection(s, vm)

            SettingHeader("Reminders")
            ListItem(
                headlineContent = { Text("Reminders") },
                supportingContent = {
                    val on = dev.gritmark.core.remind.ReminderType.entries.count { s.reminders.of(it).enabled }
                    Text(if (on == 0) "Training, weigh-in, food log and weekly goal: all off" else "$on on")
                },
                modifier = Modifier.clickable(onClick = onReminders),
            )
            ListItem(
                headlineContent = { Text("Calendar sync") },
                supportingContent = {
                    val on by vm.calendarPrefs.collectAsStateWithLifecycle(dev.gritmark.plan.calendar.CalendarPrefs())
                    Text(if (on.enabled) "On: training plan sessions go to your calendar" else "Off: put training plan sessions in your phone's calendar")
                },
                modifier = Modifier.clickable(onClick = onCalendar),
            )

            SettingHeader("Recording")
            ListItem(
                headlineContent = { Text("Voice cues") },
                supportingContent = { Text("Speaks workout steps (and splits, if on) using the phone's text-to-speech. Steps also beep and vibrate.") },
                trailingContent = { androidx.compose.material3.Switch(checked = s.voiceCues, onCheckedChange = vm::setVoiceCues) },
            )
            ListItem(
                headlineContent = { Text("Announce splits") },
                supportingContent = { Text("Every ${if (s.unitSystem == UnitSystem.METRIC) "kilometer" else "mile"}: distance, time and split pace") },
                trailingContent = { androidx.compose.material3.Switch(checked = s.spokenSplits, onCheckedChange = vm::setSpokenSplits) },
            )
            ListItem(
                headlineContent = { Text("Off-pace alerts") },
                supportingContent = { Text("In steps with a pace target: a beep and \"speed up\" or \"ease off\" after ~20 s off pace, at most once a minute. \"Not faster\" targets only say ease off.") },
                trailingContent = { androidx.compose.material3.Switch(checked = s.offPaceAlerts, onCheckedChange = vm::setOffPaceAlerts) },
            )
            ListItem(
                headlineContent = { Text("Finish workouts automatically") },
                supportingContent = { Text("When a workout's last step ends: a spoken summary, then the run is saved after 10 s unless you tap Keep recording. Each workout can override this.") },
                trailingContent = { androidx.compose.material3.Switch(checked = s.autoFinish, onCheckedChange = vm::setAutoFinish, modifier = androidx.compose.ui.Modifier.testTag("auto-finish")) },
            )

            SettingHeader("Health Connect")
            HealthConnectSection(vm)

            SettingHeader("Updates")
            UpdatesSection(vm, s)

            SettingHeader("Backup")
            BackupSection(vm)

            SettingHeader("Feedback")
            ListItem(
                headlineContent = { Text("Send feedback") },
                supportingContent = { Text("Report a bug or suggest an idea; opens a pre-filled GitHub issue") },
                modifier = Modifier.clickable(onClick = onFeedback),
            )

            SettingHeader("Privacy")
            Text(
                "All your data stays on this phone. Food searches send only the search text or barcode.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
    if (editWeight) {
        NumberInputDialog(
            title = "Body weight",
            label = Units.weightUnit(s.unitSystem),
            initial = Format.number(Units.weightFromKg(s.bodyWeightKg, s.unitSystem)),
            onDismiss = { editWeight = false },
            onConfirm = { vm.setBodyWeight(Units.weightToKg(it, s.unitSystem)); editWeight = false },
        )
    }
    if (editSessions) NumberInputDialog("Sessions per week", "0 = off", s.weeklySessionGoal.toString(), { editSessions = false }) {
        vm.setSessionGoal(it.toInt().coerceIn(0, 21)); editSessions = false
    }
    if (editDistance) NumberInputDialog(
        "Distance per week", "${Units.distanceUnit(s.unitSystem)} (0 = off)",
        Format.number(Units.distanceFromMeters(s.weeklyDistanceGoalM, s.unitSystem)), { editDistance = false },
    ) { vm.setDistanceGoal((it * Units.metersPerDistanceUnit(s.unitSystem)).coerceAtLeast(0.0)); editDistance = false }
}

@Composable
fun SettingHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) })
        }
    }
}

@Composable
private fun HealthConnectSection(vm: SettingsViewModel) {
    val granted by vm.healthGranted.collectAsStateWithLifecycle()
    val status = remember { vm.health.status() }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()
    ) { vm.refreshHealth() }
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refreshHealth() }
    val have = vm.health.permissions.count { it in granted }
    val total = vm.health.permissions.size
    ListItem(
        headlineContent = { Text("Sync with Health Connect") },
        supportingContent = {
            Text(
                when (status) {
                    HealthConnectStatus.AVAILABLE -> "$have of $total permissions granted. Gritmark writes workouts, activities, nutrition and weight."
                    HealthConnectStatus.NEEDS_UPDATE -> "Update the Health Connect app to enable sync."
                    HealthConnectStatus.UNAVAILABLE -> "Health Connect isn't available on this phone."
                }
            )
        },
        trailingContent = {
            if (status == HealthConnectStatus.AVAILABLE && have < total) {
                androidx.compose.material3.TextButton(onClick = { launcher.launch(vm.health.permissions) }) { Text("Connect") }
            }
        },
    )
}

@Composable
private fun BackupSection(vm: SettingsViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val message by vm.backupMessage.collectAsStateWithLifecycle()
    var confirmRestore by remember { mutableStateOf<android.net.Uri?>(null) }
    val create = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> if (uri != null) vm.backup(context.contentResolver.openOutputStream(uri)) }
    val open = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri -> confirmRestore = uri }

    ListItem(
        headlineContent = { Text("Back up to a file") },
        supportingContent = { Text("Everything you've logged, in one .zip. It isn't encrypted, so store it somewhere private.") },
        modifier = Modifier.clickable { create.launch("gritmark-backup-${java.time.LocalDate.now()}.zip") },
    )
    ListItem(
        headlineContent = { Text("Restore from a file") },
        supportingContent = { Text("Replaces all data on this phone with the backup.") },
        modifier = Modifier.clickable { open.launch(arrayOf("application/zip", "application/octet-stream")) },
    )
    message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp)) }
    AutoBackupSection(vm)
    confirmRestore?.let { uri ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmRestore = null },
            title = { Text("Replace all data?") },
            text = { Text("Everything currently on this phone will be replaced by the backup. Gritmark will restart.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    confirmRestore = null
                    vm.restore(context.contentResolver.openInputStream(uri)) {
                        val restart = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        context.startActivity(restart)
                        Runtime.getRuntime().exit(0) // fresh process so Room and DataStore reopen the restored files
                    }
                }) { Text("Restore") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmRestore = null }) { Text("Cancel") } },
        )
    }
}

/** Automatic backups: a folder (dated copies, last 5 kept) or one file replaced each time. */
@Composable
private fun AutoBackupSection(vm: SettingsViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val p by vm.autoBackupPrefs.collectAsStateWithLifecycle(dev.gritmark.core.backup.AutoBackupPrefs())
    val running by vm.autoBackupRunning.collectAsStateWithLifecycle()
    var choose by remember { mutableStateOf(false) }
    fun label(uri: android.net.Uri, fallback: String): String = runCatching {
        val doc = if (android.provider.DocumentsContract.isTreeUri(uri))
            android.provider.DocumentsContract.buildDocumentUriUsingTree(uri, android.provider.DocumentsContract.getTreeDocumentId(uri)) else uri
        context.contentResolver.query(doc, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: fallback
    val folder = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) vm.chooseBackupTarget(uri, dev.gritmark.core.backup.AutoBackupMode.FOLDER, label(uri, "Chosen folder")) }
    val file = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> if (uri != null) vm.chooseBackupTarget(uri, dev.gritmark.core.backup.AutoBackupMode.FILE, label(uri, "gritmark-backup.zip")) }

    ListItem(
        headlineContent = { Text("Automatic backup") },
        supportingContent = {
            Text(
                if (p.target == null) "Back up on a schedule to a folder or file you choose."
                else "${if (p.everyDays == 1) "Daily" else "Weekly"} to ${p.targetLabel}" +
                    if (p.mode == dev.gritmark.core.backup.AutoBackupMode.FOLDER) " (keeps the last ${p.keep})" else " (replaced each time)"
            )
        },
        trailingContent = {
            androidx.compose.material3.Switch(p.enabled && p.target != null, { on -> if (on && p.target == null) choose = true else vm.setAutoBackup(on) },
                modifier = Modifier.testTag("auto-backup"))
        },
    )
    if (p.enabled && p.target != null) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.FilterChip(p.everyDays == 1, { vm.setAutoBackupDays(1) }, { Text("Daily") })
            androidx.compose.material3.FilterChip(p.everyDays == 7, { vm.setAutoBackupDays(7) }, { Text("Weekly") })
        }
        val now = System.currentTimeMillis()
        val fmt = java.time.format.DateTimeFormatter.ofPattern("MMM d, h:mm a")
        fun at(ms: Long) = fmt.format(java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()))
        val status = when {
            p.lastError != null -> "Last attempt failed: ${p.lastError}" + (p.lastOk?.let { " Last good backup: ${at(it)}." } ?: "")
            p.lastOk != null -> "Last backup: ${at(p.lastOk!!)}" + (p.lastFile?.let { " · $it" } ?: "")
            else -> "No backup yet."
        }
        val bad = p.lastError != null || dev.gritmark.core.backup.AutoBackups.overdue(p.lastOk, now, p.everyDays)
        Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("auto-backup-status"),
            color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.padding(horizontal = 8.dp)) {
            androidx.compose.material3.TextButton(enabled = !running, onClick = { vm.backUpNow() }) { Text(if (running) "Backing up…" else "Back up now") }
            androidx.compose.material3.TextButton(onClick = { choose = true }) { Text("Change location") }
        }
    }
    if (choose) androidx.compose.material3.AlertDialog(
        onDismissRequest = { choose = false },
        title = { Text("Where should backups go?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ListItem(
                    headlineContent = { Text("A folder") },
                    supportingContent = { Text("A new dated copy each time; the last 5 are kept. Works with phone storage, SD cards and cloud apps that offer folders.") },
                    modifier = Modifier.clickable { choose = false; folder.launch(null) },
                )
                ListItem(
                    headlineContent = { Text("One file, replaced each time") },
                    supportingContent = { Text("Pick Google Drive (or any app) in the file picker if it doesn't offer folders.") },
                    modifier = Modifier.clickable { choose = false; file.launch("gritmark-backup.zip") },
                )
                Text("Backups aren't encrypted, so pick somewhere private.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = { choose = false }) { Text("Cancel") } },
    )
}

@Composable
private fun UpdatesSection(vm: SettingsViewModel, s: UserSettings) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state by vm.updates.state.collectAsStateWithLifecycle()
    var canInstall by remember { mutableStateOf(vm.updates.canInstall()) }
    // Re-check after returning from the "Install unknown apps" screen.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { canInstall = vm.updates.canInstall(); onPauseOrDispose {} }

    if (!vm.updates.supported) {
        ListItem(
            headlineContent = { Text("Version ${vm.updates.currentVersion}") },
            supportingContent = {
                Text(
                    if (!dev.gritmark.BuildConfig.SELF_UPDATE) "Updates come from the app store you installed Gritmark from (F-Droid)."
                    else "This is a local build. Automatic updates work in the builds from GitHub Releases."
                )
            },
        )
        return
    }
    ListItem(
        headlineContent = { Text("Update automatically") },
        supportingContent = { Text("Checks GitHub every few hours and installs new versions when you're not using the app or recording. Only the version check goes to GitHub; none of your data.") },
        trailingContent = { androidx.compose.material3.Switch(checked = s.autoUpdate, onCheckedChange = vm::setAutoUpdate) },
    )
    if (!canInstall) ListItem(
        headlineContent = { Text("Allow Gritmark to install updates") },
        supportingContent = { Text("One-time Android permission (\"Install unknown apps\").") },
        modifier = Modifier.clickable {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
        },
    )
    val status = when (val st = state) {
        UpdateState.Idle -> if (s.lastUpdateCheck > 0) "Last checked ${dev.gritmark.core.time.Dates.day(s.lastUpdateCheck)} ${dev.gritmark.core.time.Dates.time(s.lastUpdateCheck)}" else "Not checked yet"
        UpdateState.Checking -> "Checking…"
        is UpdateState.UpToDate -> "You're on the latest version"
        is UpdateState.Available -> "Version ${st.release.versionName} is available"
        is UpdateState.Downloading -> "Downloading ${st.release.versionName}… ${(st.progress * 100).toInt()}%"
        is UpdateState.Installing -> "Installing ${st.release.versionName}…"
        is UpdateState.Failed -> "Update problem: ${st.message}"
    }
    ListItem(
        headlineContent = { Text("Version ${vm.updates.currentVersion}") },
        supportingContent = { Text(status) },
        trailingContent = {
            val st = state
            if (st is UpdateState.Available) androidx.compose.material3.Button(enabled = canInstall, onClick = { vm.installUpdate(st.release) }) { Text("Install") }
            else androidx.compose.material3.TextButton(enabled = st !is UpdateState.Checking && st !is UpdateState.Downloading, onClick = vm::checkUpdates) { Text("Check now") }
        },
    )
}

/** Bar weight, available plates and the warm-up ramp (#15). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BarbellSection(s: UserSettings, vm: SettingsViewModel) {
    val u = s.unitSystem
    val imperial = u == UnitSystem.IMPERIAL
    val b = s.barbell
    val unit = dev.gritmark.core.units.Units.weightUnit(u)
    var bar by remember(b.barKg, u) { mutableStateOf(Format.number(dev.gritmark.core.units.Units.weightFromKg(b.bar(imperial), u), 2)) }
    var scheme by remember(b.warmups) { mutableStateOf(dev.gritmark.workout.data.BarbellMath.schemeText(b.warmups)) }
    val schemeOk = dev.gritmark.workout.data.BarbellMath.parseScheme(scheme) != null
    androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.OutlinedTextField(
            bar, { t -> bar = t; t.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { vm.setBarbell(b.copy(barKg = dev.gritmark.core.units.Units.weightToKg(it, u))) } },
            label = { Text("Bar weight ($unit)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
        )
        Text("Plates you have ($unit, pairs)", style = MaterialTheme.typography.labelLarge)
        val sizes = if (imperial) dev.gritmark.workout.data.BarbellSetup.LB_PLATES + listOf(1.25) else dev.gritmark.workout.data.BarbellSetup.KG_PLATES + listOf(0.5)
        val have = b.plates(imperial).map { Math.round(dev.gritmark.core.units.Units.weightFromKg(it, u) * 100) / 100.0 }.toSet()
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            sizes.forEach { p ->
                androidx.compose.material3.FilterChip(p in have, {
                    val next = (if (p in have) have - p else have + p).filter { it > 0 }
                    if (next.isNotEmpty()) vm.setBarbell(b.copy(platesKg = next.map { dev.gritmark.core.units.Units.weightToKg(it, u) }))
                }, { Text(Format.number(p, 2)) })
            }
        }
        androidx.compose.material3.OutlinedTextField(
            scheme, { t -> scheme = t; dev.gritmark.workout.data.BarbellMath.parseScheme(t)?.let { vm.setBarbell(b.copy(warmups = it)) } },
            label = { Text("Warm-up ramp") }, isError = !schemeOk, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text("Percent of the first working set × reps; \"bar\" is the empty bar. Used by Add warm-ups.") },
        )
    }
}

/** Direction, weekly rate and protein for the calorie / protein suggestions (#14). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BodyGoalSection(s: UserSettings, vm: SettingsViewModel) {
    val g = s.bodyGoal
    val imperial = s.unitSystem == UnitSystem.IMPERIAL
    val rates = if (imperial) listOf(0.25, 0.5, 0.75, 1.0).map { it * dev.gritmark.workout.data.Progression.LB } else listOf(0.1, 0.25, 0.4, 0.5)
    androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            dev.gritmark.progress.GoalDirection.entries.forEach { d -> androidx.compose.material3.FilterChip(g.direction == d, { vm.setBodyGoal(g.copy(direction = d)) }, { Text(d.title) }) }
        }
        if (g.direction != dev.gritmark.progress.GoalDirection.MAINTAIN) {
            Text("Per week", style = MaterialTheme.typography.labelLarge)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                rates.forEach { r -> androidx.compose.material3.FilterChip(kotlin.math.abs(g.rateKgPerWeek - r) < 1e-3, { vm.setBodyGoal(g.copy(rateKgPerWeek = r)) }, { Text(Format.weight(r, s.unitSystem)) }) }
            }
        }
        Text("Protein per kg of body weight", style = MaterialTheme.typography.labelLarge)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            listOf(1.6, 1.8, 2.0, 2.2).forEach { p -> androidx.compose.material3.FilterChip(kotlin.math.abs(g.proteinGPerKg - p) < 1e-3, { vm.setBodyGoal(g.copy(proteinGPerKg = p)) }, { Text("${Format.number(p)} g") }) }
        }
        Text("Progress suggests calorie and protein targets from this and your logged intake and weight trend.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
