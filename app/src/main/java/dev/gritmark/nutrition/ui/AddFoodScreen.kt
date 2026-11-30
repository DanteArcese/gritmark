package dev.gritmark.nutrition.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.nutrition.api.RemoteFood
import dev.gritmark.nutrition.data.FoodSource
import dev.gritmark.nutrition.data.FoodWithNutrients
import dev.gritmark.nutrition.data.Meal
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import dev.gritmark.workout.ui.NameDialog
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class SearchState(
    val query: String = "",
    val local: List<FoodWithNutrients> = emptyList(),
    val remote: List<RemoteFood> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class AddFoodViewModel @Inject constructor(private val repo: NutritionRepository, handle: SavedStateHandle) : ViewModel() {
    val route = handle.toRoute<AddFoodRoute>()
    val date: LocalDate? = route.date.takeIf { it.isNotBlank() }?.let(LocalDate::parse)
    /** Starts as the meal you tapped (or a guess from the time of day) and can be switched on screen. */
    val meal = MutableStateFlow(route.meal.takeIf { it.isNotBlank() }?.let { Meal.valueOf(it) })
    val recent = repo.observeRecent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val favorites = repo.observeFavorites().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val mine = repo.observeMine().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val savedMeals = repo.observeSavedMeals().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val search = MutableStateFlow(SearchState())
    val importing = MutableStateFlow(false)
    val demoKey get() = repo.usingDemoKey
    private var job: Job? = null

    fun onQuery(q: String) {
        search.value = search.value.copy(query = q, error = null)
        job?.cancel()
        if (q.isBlank()) { search.value = SearchState(); return }
        job = viewModelScope.launch {
            delay(350)
            search.value = search.value.copy(local = repo.searchLocal(q))
            if (q.trim().length < 2) return@launch
            search.value = search.value.copy(loading = true)
            val result = runCatching { repo.searchOnline(q) }
            search.value = search.value.copy(
                loading = false,
                remote = result.getOrDefault(emptyList()),
                error = result.exceptionOrNull()?.let { it.message ?: "Couldn't reach the food database. Check your connection." },
            )
        }
    }

    fun import(r: RemoteFood, then: (Long) -> Unit) = viewModelScope.launch {
        importing.value = true
        val id = runCatching { repo.import(r) }
        importing.value = false
        id.onSuccess(then).onFailure { search.value = search.value.copy(error = "Couldn't save that food: ${it.message}") }
    }

    fun quickAdd(name: String, kcal: Double, p: Double, c: Double, f: Double, then: () -> Unit) = viewModelScope.launch {
        repo.quickAdd(date ?: return@launch, meal.value ?: return@launch, name, kcal, p, c, f); then()
    }

    fun logMeal(id: Long, then: () -> Unit) = viewModelScope.launch {
        repo.logSavedMeal(id, date ?: return@launch, meal.value ?: return@launch); then()
    }

    fun deleteMeal(id: Long) = viewModelScope.launch { repo.deleteSavedMeal(id) }
    fun createRecipe(name: String, then: (Long) -> Unit) = viewModelScope.launch { then(repo.createRecipe(name)) }
}

@Composable
fun AddFoodScreen(nav: NavController, vm: AddFoodViewModel = hiltViewModel()) {
    val s by vm.search.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val mine by vm.mine.collectAsStateWithLifecycle()
    val meals by vm.savedMeals.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val forRecipe = vm.route.recipeId > 0
    var tab by remember { mutableIntStateOf(0) }
    var quickAdd by remember { mutableStateOf(false) }
    var newRecipe by remember { mutableStateOf(false) }
    val meal by vm.meal.collectAsStateWithLifecycle()
    val r = vm.route.copy(meal = meal?.name ?: vm.route.meal)

    fun open(foodId: Long) = nav.navigate(FoodDetailRoute(foodId, r.date, r.meal, recipeId = r.recipeId))

    Scaffold(topBar = {
        BackTopBar(if (forRecipe) "Add ingredient" else "Add to ${meal?.title ?: "diary"}", { nav.popBackStack() }) {
            IconButton(onClick = { nav.navigate(BarcodeScanRoute(r.date, r.meal, r.recipeId)) }) { Icon(Icons.Filled.QrCodeScanner, "Scan barcode") }
        }
    }) { p ->
        Column(Modifier.fillMaxSize().padding(p)) {
            OutlinedTextField(
                s.query, vm::onQuery,
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (s.query.isNotEmpty()) IconButton(onClick = { vm.onQuery("") }) { Icon(Icons.Filled.Clear, "Clear") } },
                placeholder = { Text("Search foods") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            if (!forRecipe && meal != null) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Meal.entries.forEach { m -> androidx.compose.material3.FilterChip(meal == m, { vm.meal.value = m }, { Text(m.title) }) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!forRecipe) AssistChip(onClick = { quickAdd = true }, label = { Text("Quick add") })
                AssistChip(onClick = { nav.navigate(CustomFoodRoute(date = r.date, meal = r.meal, recipeId = r.recipeId)) }, label = { Text("Create food") })
                if (!forRecipe) AssistChip(onClick = { newRecipe = true }, label = { Text("Create recipe") })
            }
            if (importing) Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 12.dp)); Text("Loading food details…")
            }
            if (s.query.isNotBlank()) {
                SearchResults(s, vm.demoKey, ::open) { remote -> vm.import(remote, ::open) }
            } else {
                val tabs = if (forRecipe) listOf("Recent", "Favorites", "My foods") else listOf("Recent", "Favorites", "Meals", "My foods")
                PrimaryTabRow(selectedTabIndex = tab.coerceAtMost(tabs.lastIndex)) {
                    tabs.forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
                }
                when (tabs.getOrNull(tab)) {
                    "Recent" -> LocalList(recent, "Foods you log show up here.", ::open)
                    "Favorites" -> LocalList(favorites, "Star a food to keep it here.", ::open)
                    "My foods" -> LocalList(mine, "Your custom foods and recipes.", ::open)
                    "Meals" -> LazyColumn(Modifier.fillMaxSize()) {
                        if (meals.isEmpty()) item { Hint("Save a meal from its menu on the Eat screen.") }
                        items(meals, key = { it.meal.id }) { m ->
                            var confirm by remember { mutableStateOf(false) }
                            ListItem(
                                headlineContent = { Text(m.meal.name) },
                                supportingContent = { Text("${m.items.size} item(s)") },
                                trailingContent = { TextButton(onClick = { confirm = true }) { Text("Delete") } },
                                modifier = Modifier.clickable { vm.logMeal(m.meal.id) { nav.popBackStack() } },
                            )
                            HorizontalDivider()
                            if (confirm) AlertDialog(
                                onDismissRequest = { confirm = false }, title = { Text("Delete \"${m.meal.name}\"?") },
                                confirmButton = { TextButton(onClick = { confirm = false; vm.deleteMeal(m.meal.id) }) { Text("Delete") } },
                                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
                            )
                        }
                    }
                }
            }
        }
    }
    if (quickAdd) QuickAddDialog({ quickAdd = false }) { name, kcal, pr, c, f -> quickAdd = false; vm.quickAdd(name, kcal, pr, c, f) { nav.popBackStack() } }
    if (newRecipe) NameDialog("New recipe", "", { newRecipe = false }) { name -> newRecipe = false; vm.createRecipe(name) { nav.navigate(RecipeEditRoute(it)) } }
}

@Composable
private fun SearchResults(s: SearchState, demoKey: Boolean, open: (Long) -> Unit, import: (RemoteFood) -> Unit) {
    val localIds = s.local.mapNotNull { f -> f.food.sourceId.takeIf { f.food.source == FoodSource.USDA } }.toSet()
    LazyColumn(Modifier.fillMaxSize()) {
        if (s.local.isNotEmpty()) item { Header("Saved on this phone") }
        items(s.local, key = { "l${it.food.id}" }) { f -> FoodRow(f.food.name, f.food.brand, f.per100g[Nutrients.ENERGY], f.food.defaultServingLabel, f.food.defaultServingGrams) { open(f.food.id) } }
        item { Header("USDA FoodData Central") }
        if (s.loading) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        s.error?.let { item { Hint(it) } }
        if (!s.loading && s.error == null && s.remote.isEmpty() && s.query.trim().length >= 2) item { Hint("No matches. Try fewer words, or create the food yourself.") }
        items(s.remote.filter { it.sourceId !in localIds }, key = { "r${it.sourceId}" }) { r ->
            FoodRow(r.name, r.brand, r.per100g[Nutrients.ENERGY], r.servings.firstOrNull()?.first, r.servings.firstOrNull()?.second ?: 100.0) { import(r) }
        }
        if (demoKey) item { Hint("Using USDA's shared demo key (few searches per hour). Add your own key to local.properties for unlimited search.") }
    }
}

@Composable
private fun LocalList(list: List<FoodWithNutrients>, empty: String, open: (Long) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        if (list.isEmpty()) item { Hint(empty) }
        items(list, key = { it.food.id }) { f -> FoodRow(f.food.name, f.food.brand, f.per100g[Nutrients.ENERGY], f.food.defaultServingLabel, f.food.defaultServingGrams) { open(f.food.id) } }
    }
}

@Composable
fun FoodRow(name: String, brand: String?, kcalPer100: Double?, servingLabel: String?, servingGrams: Double, onClick: () -> Unit) {
    val kcal = kcalPer100?.let { it * servingGrams / 100 }
    val serving = if (servingLabel != null) "$servingLabel (${dev.gritmark.core.units.Format.number(servingGrams)} g)" else "${dev.gritmark.core.units.Format.number(servingGrams)} g"
    ListItem(
        headlineContent = { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(listOfNotNull(brand, serving).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = { kcal?.let { Text("${it.toInt()} kcal") } },
        modifier = Modifier.clickable(onClick = onClick),
    )
    HorizontalDivider()
}

@Composable private fun Header(t: String) =
    Text(t, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))

@Composable fun Hint(t: String) =
    Text(t, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))

@Composable
private fun QuickAddDialog(onDismiss: () -> Unit, onAdd: (String, Double, Double, Double, Double) -> Unit) {
    var name by remember { mutableStateOf("") }
    var kcal by remember { mutableStateOf("") }
    var p by remember { mutableStateOf("") }
    var c by remember { mutableStateOf("") }
    var f by remember { mutableStateOf("") }
    fun d(s: String) = s.replace(',', '.').toDoubleOrNull() ?: 0.0
    val kcalValue = kcal.replace(',', '.').toDoubleOrNull()
        ?: dev.gritmark.nutrition.data.NutritionMath.kcalFromMacros(d(p), d(c), d(f)).takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick add") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Label (optional)") }, singleLine = true)
                DecimalField("Calories (kcal)", kcal) { kcal = it }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DecimalField("Protein g", p, Modifier.weight(1f)) { p = it }
                    DecimalField("Carbs g", c, Modifier.weight(1f)) { c = it }
                    DecimalField("Fat g", f, Modifier.weight(1f)) { f = it }
                }
                if (kcal.isBlank() && kcalValue != null) Text("≈ ${kcalValue.toInt()} kcal from macros", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = kcalValue != null, onClick = { onAdd(name, kcalValue!!, d(p), d(c), d(f)) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun DecimalField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { v -> if (v.isEmpty() || v.replace(',', '.').toDoubleOrNull() != null) onChange(v) },
        label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
    )
}
