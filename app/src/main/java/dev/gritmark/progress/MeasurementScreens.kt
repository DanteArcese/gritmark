package dev.gritmark.progress

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
import dev.gritmark.core.body.BodyMeasurement
import dev.gritmark.core.body.BodyRepository
import dev.gritmark.core.body.Measure
import dev.gritmark.core.body.MeasurementRepository
import dev.gritmark.core.body.NavyBodyFat
import dev.gritmark.core.body.Recomp
import dev.gritmark.core.health.HealthConnectManager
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.time.LocalDate
import javax.inject.Inject

@Serializable object MeasurementsRoute
@Serializable data class MeasurementEditRoute(val id: Long = 0)

/** Manual body fat, else the Navy estimate from that entry's tape measurements. */
fun bodyFatOf(m: BodyMeasurement, s: UserSettings): Pair<Double, Boolean>? =
    m.bodyFatPct?.let { it to false } ?: NavyBodyFat.estimate(s.sex, s.heightM.takeIf { it > 0 }, m.waistM, m.neckM, m.hipsM)?.let { it to true }

private fun fmt(m: Measure, v: Double, u: UnitSystem) = if (m.isLength) Format.bodyLength(v, u) else "${Format.number(v)} %"
private fun dateLabel(x: Double) = LocalDate.ofEpochDay(x.toLong()).let { d -> "${d.month.name.take(3).lowercase().replaceFirstChar(Char::uppercase)} ${d.dayOfMonth}" }

@HiltViewModel
class MeasurementsViewModel @Inject constructor(
    private val repo: MeasurementRepository,
    body: BodyRepository,
    private val settingsRepo: SettingsRepository,
    val health: HealthConnectManager,
) : ViewModel() {
    val list = repo.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val weights = body.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val settings = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    fun setBody(heightM: Double, sex: String) = viewModelScope.launch { settingsRepo.setBody(heightM, sex) }
    fun importBodyFat(done: (Int) -> Unit) = viewModelScope.launch { done(repo.importBodyFat()) }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MeasurementsScreen(nav: NavController, vm: MeasurementsViewModel = hiltViewModel()) {
    val list by vm.list.collectAsStateWithLifecycle()
    val weights by vm.weights.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val u = s.unitSystem
    var menu by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val hc = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()
    ) { vm.importBodyFat { n -> scope.launch { snackbar.showSnackbar(if (n == 0) "No new body-fat readings" else "Imported $n body-fat readings") } } }

    Scaffold(
        topBar = {
            BackTopBar("Body measurements", { nav.popBackStack() }) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Import body fat from Health Connect") }, onClick = {
                            menu = false
                            if (vm.health.status() == dev.gritmark.core.health.HealthConnectStatus.AVAILABLE) hc.launch(vm.health.permissions)
                            else scope.launch { snackbar.showSnackbar("Health Connect isn't available") }
                        })
                    }
                }
            }
        },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { nav.navigate(MeasurementEditRoute()) }, modifier = Modifier.testTag("add-measurement"), icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Measure") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { p ->
        val entries = list.orEmpty()
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { RecompCard(entries, weights, s) }
            item {
                val available = Measure.entries.filter { m -> entries.any { m.get(it) != null } || (m == Measure.BODY_FAT && entries.any { bodyFatOf(it, s) != null }) }
                var chosen by remember { mutableStateOf(Measure.WAIST) }
                if (available.isNotEmpty()) SectionCard("Over time") {
                    val pick = if (chosen in available) chosen else available.first()
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { available.forEach { m -> FilterChip(m == pick, { chosen = m }, { Text(m.title) }) } }
                    val pts = entries.mapNotNull { e ->
                        val v = if (pick == Measure.BODY_FAT) bodyFatOf(e, s)?.first else pick.get(e)
                        v?.let { ChartPoint(Dates.toDate(e.timestamp).toEpochDay().toDouble(), if (pick.isLength) Units.bodyLengthFromMeters(it, u) else it) }
                    }.sortedBy { it.x }
                    if (pts.size >= 2) LineChart(pts, yLabel = { Format.number(it) }, xLabel = ::dateLabel)
                    else Text("Log it twice to see a chart.", style = MaterialTheme.typography.bodySmall)
                }
            }
            item { BodyInfoCard(s, vm::setBody) }
            if (entries.isNotEmpty()) item { Text("Entries", style = MaterialTheme.typography.titleMedium) }
            items(entries, key = { it.id }) { e ->
                val parts = Measure.entries.filter { it != Measure.BODY_FAT }.mapNotNull { m -> m.get(e)?.let { "${m.title} ${fmt(m, it, u)}" } } +
                    listOfNotNull(bodyFatOf(e, s)?.let { (v, est) -> "Body fat ${Format.number(v)} %${if (est) " (Navy est.)" else ""}" })
                ListItem(
                    overlineContent = { Text(Dates.dayYear(e.timestamp) + if (e.healthConnectId != null) " · Health Connect" else "") },
                    headlineContent = { Text(parts.joinToString(" · ").ifEmpty { "—" }) },
                    supportingContent = e.note.takeIf { it.isNotBlank() }?.let { { Text(it) } },
                    modifier = Modifier.clickable { nav.navigate(MeasurementEditRoute(e.id)) },
                )
                HorizontalDivider()
            }
            item { Spacer(Modifier.padding(40.dp)) }
        }
    }
}

/** Weight trend vs. waist: the numbers that tell a recomposition apart from just losing weight. */
@Composable
fun RecompCard(entries: List<BodyMeasurement>, weights: List<dev.gritmark.core.body.BodyWeightEntry>, s: UserSettings, onOpen: (() -> Unit)? = null) {
    val u = s.unitSystem
    val today = LocalDate.now()
    val trend = Trends.weightTrend(weights.map { Dates.toDate(it.timestamp) to it.weightKg })
    val waist = entries.mapNotNull { e -> e.waistM?.let { Dates.toDate(e.timestamp) to it } }
    val c = Recomp.change(trend, waist, today)
    SectionCard("Weight vs. waist") {
        if (waist.isEmpty()) Text("Measure your waist every couple of weeks. With weight it shows whether you're losing fat, gaining muscle, or both.", style = MaterialTheme.typography.bodyMedium)
        else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column { Text("Waist", style = MaterialTheme.typography.labelMedium); Text(Format.bodyLength(waist.maxBy { it.first }.second, u), style = MaterialTheme.typography.titleLarge) }
                trend.lastOrNull()?.let { Column { Text("Weight trend", style = MaterialTheme.typography.labelMedium); Text(Format.weight(it.second, u), style = MaterialTheme.typography.titleLarge) } }
                entries.firstNotNullOfOrNull { bodyFatOf(it, s) }?.let { (v, est) ->
                    Column { Text(if (est) "Body fat (est.)" else "Body fat", style = MaterialTheme.typography.labelMedium); Text("${Format.number(v)} %", style = MaterialTheme.typography.titleLarge) }
                }
            }
            val parts = listOfNotNull(
                c.weightKg?.let { "weight ${sign(it)}${Format.weight(kotlin.math.abs(it), u)}" },
                c.waistM?.let { "waist ${sign(it)}${Format.bodyLength(kotlin.math.abs(it), u)}" },
            )
            if (parts.isNotEmpty()) Text("Last ${c.days / 7} weeks: ${parts.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium)
            c.verdict()?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
            // Same 12-week x axis for both lines, so they can be read together.
            val from = today.minusWeeks(12).toEpochDay().toDouble()
            val wPts = trend.filter { it.first.toEpochDay() >= from }.map { ChartPoint(it.first.toEpochDay().toDouble(), Units.weightFromKg(it.second, u)) }
            val cPts = waist.filter { it.first.toEpochDay() >= from }.sortedBy { it.first }.map { ChartPoint(it.first.toEpochDay().toDouble(), Units.bodyLengthFromMeters(it.second, u)) }
            if (wPts.size >= 2) { Text("Weight trend (${Units.weightUnit(u)})", style = MaterialTheme.typography.labelMedium); LineChart(wPts, yLabel = { Format.number(it) }, xLabel = ::dateLabel) }
            if (cPts.size >= 2) { Text("Waist (${Units.bodyLengthUnit(u)})", style = MaterialTheme.typography.labelMedium); LineChart(cPts, yLabel = { Format.number(it) }, xLabel = ::dateLabel, color = MaterialTheme.colorScheme.tertiary) }
        }
        onOpen?.let { TextButton(onClick = it) { Text(if (entries.isEmpty()) "Log measurements" else "All measurements") } }
    }
}

private fun sign(v: Double) = if (v >= 0) "+" else "−"

@Composable
private fun BodyInfoCard(s: UserSettings, onSave: (Double, String) -> Unit) {
    val u = s.unitSystem
    var height by remember(s.heightM, u) { mutableStateOf(if (s.heightM > 0) Format.number(Units.bodyLengthFromMeters(s.heightM, u)) else "") }
    SectionCard("For the body-fat estimate") {
        Text("Gritmark estimates body fat with the U.S. Navy tape method from height, neck and waist (and hips for women). It's a rough guide, typically within a few percent.", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                height, { t -> height = t; Format.run { t.replace(',', '.').toDoubleOrNull() }?.let { v -> onSave(Units.bodyLengthToMeters(v, u), s.sex) } },
                label = { Text("Height (${Units.bodyLengthUnit(u)})") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            FilterChip(s.sex == "M", { onSave(s.heightM, if (s.sex == "M") "" else "M") }, { Text("Male") })
            FilterChip(s.sex == "F", { onSave(s.heightM, if (s.sex == "F") "" else "F") }, { Text("Female") })
        }
    }
}

// ---------------------------------------------------------------- edit

@HiltViewModel
class MeasurementEditViewModel @Inject constructor(
    private val repo: MeasurementRepository,
    settings: SettingsRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val id = handle.toRoute<MeasurementEditRoute>().id
    val settings = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    val entry = MutableStateFlow<BodyMeasurement?>(null)
    init { viewModelScope.launch { entry.value = (if (id > 0) repo.get(id) else null) ?: BodyMeasurement(timestamp = System.currentTimeMillis()) } }
    fun save(m: BodyMeasurement, then: () -> Unit) = viewModelScope.launch { repo.save(m); then() }
    fun delete(then: () -> Unit) = viewModelScope.launch { entry.value?.takeIf { it.id > 0 }?.let { repo.delete(it) }; then() }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MeasurementEditScreen(nav: NavController, vm: MeasurementEditViewModel = hiltViewModel()) {
    val e = vm.entry.collectAsStateWithLifecycle().value ?: return
    val s by vm.settings.collectAsStateWithLifecycle()
    val u = s.unitSystem
    val texts = remember(e.id) {
        Measure.entries.associateWith { m -> mutableStateOf(m.get(e)?.let { Format.number(if (m.isLength) Units.bodyLengthFromMeters(it, u) else it) }.orEmpty()) }
    }
    var at by remember(e.id) { mutableStateOf(e.timestamp) }
    var note by remember(e.id) { mutableStateOf(e.note) }
    var pickDate by remember { mutableStateOf(false) }
    fun build(): BodyMeasurement = Measure.entries.fold(e.copy(timestamp = at, note = note.trim())) { acc, m ->
        val v = texts.getValue(m).value.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
        m.set(acc, v?.let { if (m.isLength) Units.bodyLengthToMeters(it, u) else it.coerceAtMost(75.0) })
    }
    Scaffold(topBar = {
        BackTopBar(if (e.id > 0) "Edit measurements" else "Measurements", { nav.popBackStack() }) {
            if (e.id > 0) TextButton(onClick = { vm.delete { nav.popBackStack() } }) { Text("Delete") }
        }
    }) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Dates.dayYear(at), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { pickDate = true }) { Text("Change date") }
            }
            Text("Fill in what you measured; everything is optional. Waist every 2 weeks is a good habit.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Measure.entries.forEach { m ->
                OutlinedTextField(
                    texts.getValue(m).value, { texts.getValue(m).value = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) },
                    label = { Text("${m.title} (${if (m.isLength) Units.bodyLengthUnit(u) else "%"})") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
            val b = build()
            NavyBodyFat.estimate(s.sex, s.heightM.takeIf { it > 0 }, b.waistM, b.neckM, b.hipsM)?.let {
                Text("Navy estimate: ${Format.number(it)} % body fat", color = MaterialTheme.colorScheme.primary)
            } ?: if (s.heightM <= 0 || s.sex.isBlank()) Text("Set your height and sex on the measurements screen for a body-fat estimate.", style = MaterialTheme.typography.bodySmall) else Unit
            OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
            Button(onClick = { vm.save(build()) { nav.popBackStack() } }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
    }
    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = Dates.toDate(at).toEpochDay() * 86_400_000)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms -> at = Dates.startOfDay(LocalDate.ofEpochDay(ms / 86_400_000)) + 12 * 3_600_000 }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}
