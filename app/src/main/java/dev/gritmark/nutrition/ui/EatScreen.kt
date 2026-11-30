package dev.gritmark.nutrition.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.time.Dates
import dev.gritmark.core.ui.components.ProgressRow
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.TabTopBar
import dev.gritmark.nutrition.data.DiaryEntryWithFood
import dev.gritmark.nutrition.data.Meal
import dev.gritmark.nutrition.data.NutritionMath
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import dev.gritmark.workout.ui.NameDialog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class EatViewModel @Inject constructor(private val repo: NutritionRepository) : ViewModel() {
    val date = MutableStateFlow(LocalDate.now())
    val entries = date.flatMapLatest { repo.observeDay(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val targets = repo.observeTargets().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun shift(days: Long) { date.value = date.value.plusDays(days) }
    fun copyFromYesterday(meal: Meal, done: (Int) -> Unit) = viewModelScope.launch { done(repo.copyMeal(date.value.minusDays(1), date.value, meal)) }
    fun saveMeal(name: String, meal: Meal) = viewModelScope.launch { repo.saveMeal(name, date.value, meal) }
    fun delete(e: DiaryEntryWithFood) = viewModelScope.launch { repo.deleteEntry(e.entry) }
}

fun DiaryEntryWithFood.nutrients() = NutritionMath.scale(food.per100g, entry.grams)

@Composable
fun EatScreen(nav: NavController, onSettings: () -> Unit, vm: EatViewModel = hiltViewModel()) {
    val date by vm.date.collectAsStateWithLifecycle()
    val entries by vm.entries.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    val totals = NutritionMath.sum(entries.map { it.nutrients() })
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var saveMealFor by remember { mutableStateOf<Meal?>(null) }

    Scaffold(
        topBar = {
            TabTopBar("Eat", onSettings) {
                IconButton(onClick = { nav.navigate(NutrientTargetsRoute) }) { Icon(Icons.Filled.Tune, "Targets") }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    IconButton(onClick = { vm.shift(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous day") }
                    Text(Dates.dayTitle(date), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    IconButton(onClick = { vm.shift(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next day") }
                }
            }
            item {
                SectionCard(null, Modifier.clickable { nav.navigate(DayNutrientsRoute(date.toString())) }) {
                    DaySummary(totals, targets)
                    Text("Tap for all nutrients", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Meal.entries.forEach { meal ->
                val list = entries.filter { it.entry.meal == meal }
                item(key = meal.name) {
                    MealCard(
                        meal, list,
                        onAdd = { nav.navigate(AddFoodRoute(date.toString(), meal.name)) },
                        onOpen = { e -> nav.navigate(FoodDetailRoute(e.food.food.id, date.toString(), meal.name, entryId = e.entry.id)) },
                        onDelete = vm::delete,
                        onCopyYesterday = {
                            vm.copyFromYesterday(meal) { n ->
                                scope.launch { snackbar.showSnackbar(if (n == 0) "Nothing logged for ${meal.title.lowercase()} yesterday" else "Copied $n item(s)") }
                            }
                        },
                        onSaveMeal = { saveMealFor = meal },
                    )
                }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(24.dp)) }
        }
    }
    saveMealFor?.let { meal ->
        NameDialog("Save ${meal.title.lowercase()} as a meal", "", { saveMealFor = null }) { name ->
            vm.saveMeal(name, meal); saveMealFor = null
            scope.launch { snackbar.showSnackbar("Saved \"$name\"") }
        }
    }
}

@Composable
fun DaySummary(totals: Map<String, Double>, targets: Map<String, Double?>) {
    val kcal = totals[Nutrients.ENERGY] ?: 0.0
    val kcalTarget = targets[Nutrients.ENERGY]
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        Column {
            Text("${kcal.toInt()} kcal", style = MaterialTheme.typography.headlineSmall)
            Text("eaten", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (kcalTarget != null) Column(horizontalAlignment = Alignment.End) {
            val left = kcalTarget - kcal
            Text("${kotlin.math.abs(left).toInt()} kcal", style = MaterialTheme.typography.titleLarge)
            Text(if (left >= 0) "left of ${kcalTarget.toInt()}" else "over ${kcalTarget.toInt()}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    ProgressRow("Energy", kcal, kcalTarget, "kcal")
    ProgressRow("Protein", totals[Nutrients.PROTEIN] ?: 0.0, targets[Nutrients.PROTEIN], "g", MaterialTheme.colorScheme.secondary)
    ProgressRow("Carbs", totals[Nutrients.CARBS] ?: 0.0, targets[Nutrients.CARBS], "g", MaterialTheme.colorScheme.tertiary)
    ProgressRow("Fat", totals[Nutrients.FAT] ?: 0.0, targets[Nutrients.FAT], "g", MaterialTheme.colorScheme.error)
    ProgressRow("Fiber", totals[Nutrients.FIBER] ?: 0.0, targets[Nutrients.FIBER], "g")
}

@Composable
private fun MealCard(
    meal: Meal, list: List<DiaryEntryWithFood>,
    onAdd: () -> Unit, onOpen: (DiaryEntryWithFood) -> Unit, onDelete: (DiaryEntryWithFood) -> Unit,
    onCopyYesterday: () -> Unit, onSaveMeal: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val kcal = list.sumOf { it.nutrients()[Nutrients.ENERGY] ?: 0.0 }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(meal.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("${kcal.toInt()} kcal", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "${meal.title} options") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Copy from yesterday") }, onClick = { menu = false; onCopyYesterday() })
                        DropdownMenuItem({ Text("Save as meal") }, enabled = list.isNotEmpty(), onClick = { menu = false; onSaveMeal() })
                    }
                }
            }
            list.forEach { e ->
                HorizontalDivider()
                EntryRow(e, onOpen, onDelete)
            }
            TextButton(onClick = onAdd, modifier = Modifier.padding(start = 8.dp)) {
                Icon(Icons.Filled.Add, null); Text("Add food", modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}

@Composable
private fun EntryRow(e: DiaryEntryWithFood, onOpen: (DiaryEntryWithFood) -> Unit, onDelete: (DiaryEntryWithFood) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(e) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(e.food.food.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(amountLabel(e), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("${(e.nutrients()[Nutrients.ENERGY] ?: 0.0).toInt()}", style = MaterialTheme.typography.bodyLarge)
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Entry options") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Delete") }, onClick = { menu = false; onDelete(e) })
            }
        }
    }
}

fun amountLabel(e: DiaryEntryWithFood): String {
    if (e.food.food.source == dev.gritmark.nutrition.data.FoodSource.QUICK) return "Quick add"
    val g = dev.gritmark.core.units.Format.number(e.entry.grams)
    val label = e.entry.servingLabel
    val qty = e.entry.servingQty
    return if (label != null && qty != null && label != "g") "${dev.gritmark.core.units.Format.number(qty, 2)} × $label ($g g)" else "$g g"
}
