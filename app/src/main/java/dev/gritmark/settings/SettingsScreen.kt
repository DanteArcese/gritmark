package dev.gritmark.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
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
    val health: HealthConnectManager,
) : ViewModel() {
    val healthGranted = health.granted
    fun refreshHealth() = viewModelScope.launch { health.refreshGranted() }
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())
    fun setUnits(v: UnitSystem) = viewModelScope.launch { repo.setUnitSystem(v) }
    fun setTheme(v: ThemeMode) = viewModelScope.launch { repo.setThemeMode(v) }
    fun setBodyWeight(kg: Double) = viewModelScope.launch { repo.setBodyWeightKg(kg) }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    var editWeight by remember { mutableStateOf(false) }

    Scaffold(topBar = { BackTopBar("Settings", onBack) }) { p ->
        Column(Modifier.fillMaxSize().padding(p).verticalScroll(rememberScrollState())) {
            SettingHeader("Units")
            ChipRow(UnitSystem.entries, s.unitSystem, { if (it == UnitSystem.METRIC) "Metric (kg, km)" else "Imperial (lb, mi)" }, vm::setUnits)

            SettingHeader("Theme")
            ChipRow(ThemeMode.entries, s.themeMode, { it.name.lowercase().replaceFirstChar(Char::uppercase) }, vm::setTheme)

            SettingHeader("Body")
            ListItem(
                headlineContent = { Text("Body weight") },
                supportingContent = { Text("Used for calorie burn estimates") },
                trailingContent = { Text(Format.weight(s.bodyWeightKg, s.unitSystem)) },
                modifier = Modifier.clickable { editWeight = true },
            )

            SettingHeader("Health Connect")
            HealthConnectSection(vm)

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
