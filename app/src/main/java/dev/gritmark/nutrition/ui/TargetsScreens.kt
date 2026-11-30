package dev.gritmark.nutrition.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.components.ProgressRow
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.nutrition.api.format
import dev.gritmark.nutrition.data.NutrientDef
import dev.gritmark.nutrition.data.NutrientGroup
import dev.gritmark.nutrition.data.NutritionMath
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class TargetsViewModel @Inject constructor(private val repo: NutritionRepository) : ViewModel() {
    val targets = repo.observeTargets().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    fun set(key: String, v: Double?) = viewModelScope.launch { repo.setTarget(key, v) }
    fun reset(key: String) = viewModelScope.launch { repo.resetTarget(key) }
}

@Composable
fun NutrientTargetsScreen(nav: NavController, vm: TargetsViewModel = hiltViewModel()) {
    val targets by vm.targets.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<NutrientDef?>(null) }
    Scaffold(topBar = { BackTopBar("Daily targets", { nav.popBackStack() }) }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p)) {
            item { Hint("Defaults are the FDA Daily Values for adults. Tap a nutrient to change it.") }
            NutrientGroup.entries.forEach { g ->
                item { Text(g.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp)) }
                items(Nutrients.ALL.filter { it.group == g }, key = { it.key }) { def ->
                    val t = targets[def.key]
                    ListItem(
                        headlineContent = { Text(def.name) },
                        supportingContent = { if (def.isLimit) Text("Limit (stay under)") },
                        trailingContent = { Text(t?.let { "${def.format(it)} ${def.unit.label}" } ?: "not set") },
                        modifier = Modifier.clickable { editing = def },
                    )
                }
            }
        }
    }
    editing?.let { def ->
        var text by remember(def.key) { mutableStateOf(targets[def.key]?.let { def.format(it) } ?: "") }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(def.name) },
            text = { DecimalField("Target (${def.unit.label})", text) { text = it } },
            confirmButton = {
                TextButton(onClick = { vm.set(def.key, text.replace(',', '.').toDoubleOrNull()); editing = null }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { vm.reset(def.key); editing = null }) { Text("Reset to default") }
            },
        )
    }
}

@HiltViewModel
class DayNutrientsViewModel @Inject constructor(repo: NutritionRepository, handle: SavedStateHandle) : ViewModel() {
    val date: LocalDate = LocalDate.parse(handle.toRoute<DayNutrientsRoute>().date)
    val totals = repo.observeDay(date).map { list -> NutritionMath.sum(list.map { it.nutrients() }) to list.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap<String, Double>() to 0)
    val targets = repo.observeTargets().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
}

@Composable
fun DayNutrientsScreen(nav: NavController, vm: DayNutrientsViewModel = hiltViewModel()) {
    val (totals, count) = vm.totals.collectAsStateWithLifecycle().value
    val targets by vm.targets.collectAsStateWithLifecycle()
    val (pP, pC, pF) = NutritionMath.macroSplit(totals)
    Scaffold(topBar = { BackTopBar("Nutrients · ${Dates.dayTitle(vm.date)}", { nav.popBackStack() }) }) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard("Energy split") {
                    Text("Protein ${(pP * 100).toInt()}% · Carbs ${(pC * 100).toInt()}% · Fat ${(pF * 100).toInt()}%")
                    Text("$count item(s) logged. Foods with missing data count as zero.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            NutrientGroup.entries.forEach { g ->
                item {
                    SectionCard(g.title) {
                        Nutrients.ALL.filter { it.group == g }.forEach { def ->
                            val v = totals[def.key] ?: 0.0
                            val t = targets[def.key]
                            val over = def.isLimit && t != null && v > t
                            ProgressRow(
                                def.name + if (def.isLimit) " (limit)" else "", v, t, def.unit.label,
                                if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(16.dp)) }
        }
    }
}
