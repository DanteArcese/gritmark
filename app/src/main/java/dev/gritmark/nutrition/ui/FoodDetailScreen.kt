package dev.gritmark.nutrition.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.core.units.Units
import dev.gritmark.nutrition.api.format
import dev.gritmark.nutrition.data.DiaryEntry
import dev.gritmark.nutrition.data.FoodSource
import dev.gritmark.nutrition.data.FoodWithNutrients
import dev.gritmark.nutrition.data.Meal
import dev.gritmark.nutrition.data.NutritionMath
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import dev.gritmark.nutrition.data.Portion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** A serving choice: label shown, grams per one unit. */
data class ServingChoice(val label: String, val grams: Double)

object Servings {
    /** Food's own servings first, then grams and ounces. */
    fun choices(f: FoodWithNutrients): List<ServingChoice> {
        val own = f.servings.map { ServingChoice(it.label, it.grams) }.ifEmpty {
            f.food.defaultServingLabel?.let { listOf(ServingChoice(it, f.food.defaultServingGrams)) } ?: emptyList()
        }
        return (own + ServingChoice("g", 1.0) + ServingChoice("oz", Units.GRAMS_PER_OUNCE)).distinctBy { it.label }
    }
}

@HiltViewModel
class FoodDetailViewModel @Inject constructor(private val repo: NutritionRepository, handle: SavedStateHandle) : ViewModel() {
    val route = handle.toRoute<FoodDetailRoute>()
    val food = repo.observeFood(route.foodId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val targets = repo.observeTargets().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    val entry = MutableStateFlow<DiaryEntry?>(null)

    init { if (route.entryId > 0) viewModelScope.launch { entry.value = repo.entry(route.entryId) } }

    fun favorite(fav: Boolean) = viewModelScope.launch { repo.setFavorite(route.foodId, fav) }

    fun save(meal: Meal?, p: Portion, then: () -> Unit) = viewModelScope.launch {
        val e = entry.value
        when {
            route.recipeId > 0 -> repo.addIngredient(route.recipeId, route.foodId, p.grams)
            e != null -> repo.updateEntry(e.copy(grams = p.grams, servingLabel = p.label, servingQty = p.qty, meal = meal ?: e.meal))
            else -> repo.addEntry(LocalDate.parse(route.date), meal ?: Meal.SNACK, route.foodId, p)
        }
        then()
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun FoodDetailScreen(nav: NavController, vm: FoodDetailViewModel = hiltViewModel()) {
    val f by vm.food.collectAsStateWithLifecycle()
    val entry by vm.entry.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    val food = f ?: return
    val r = vm.route
    val choices = remember(food) { Servings.choices(food) }
    var choice by remember(food.food.id) { mutableStateOf(choices.first()) }
    var qtyText by remember(food.food.id) { mutableStateOf(if (choice.label == "g") "100" else "1") }
    var meal by remember { mutableStateOf(r.meal.takeIf { it.isNotBlank() }?.let { Meal.valueOf(it) }) }
    LaunchedEffect(entry) {
        entry?.let { e ->
            meal = e.meal
            val c = choices.firstOrNull { it.label == e.servingLabel }
            if (c != null && e.servingQty != null) { choice = c; qtyText = Format.number(e.servingQty, 2) }
            else { choice = choices.first { it.label == "g" }; qtyText = Format.number(e.grams, 1) }
        }
    }
    val qty = qtyText.replace(',', '.').toDoubleOrNull()
    val grams = (qty ?: 0.0) * choice.grams
    val amounts = NutritionMath.scale(food.per100g, grams)
    val mode = when { r.recipeId > 0 -> "Add to recipe"; r.entryId > 0 -> "Save"; else -> "Add" }

    Scaffold(topBar = {
        BackTopBar(food.food.name, { nav.popBackStack() }) {
            IconButton(onClick = { vm.favorite(!food.food.isFavorite) }) {
                Icon(if (food.food.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder, if (food.food.isFavorite) "Unfavorite" else "Favorite")
            }
            when (food.food.source) {
                FoodSource.CUSTOM -> TextButton(onClick = { nav.navigate(CustomFoodRoute(food.food.id)) }) { Text("Edit") }
                FoodSource.RECIPE -> TextButton(onClick = { nav.navigate(RecipeEditRoute(food.food.id)) }) { Text("Edit") }
            }
        }
    }) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                listOfNotNull(food.food.brand, sourceLabel(food.food.source)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DecimalField("Amount", qtyText, Modifier.fillMaxWidth()) { qtyText = it }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { c ->
                    FilterChip(choice == c, {
                        // Keep the same weight when switching units.
                        if (qty != null && grams > 0) qtyText = Format.number(grams / c.grams, 2)
                        choice = c
                    }, { Text(if (c.label == "g" || c.label == "oz") c.label else "${c.label} (${Format.number(c.grams)} g)") })
                }
            }
            if (r.recipeId == 0L) {
                Text("Meal", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Meal.entries.forEach { m -> FilterChip(meal == m, { meal = m }, { Text(m.title) }) }
                }
            }
            Button(
                enabled = qty != null && grams > 0 && (meal != null || r.recipeId > 0),
                onClick = { vm.save(meal, Portion(grams, choice.label, qty)) { if (!nav.popBackStack<AddFoodRoute>(inclusive = true)) nav.popBackStack() } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("$mode · ${Format.number(grams)} g") }

            SectionCard("Nutrition for this amount") {
                Text("${(amounts[Nutrients.ENERGY] ?: 0.0).toInt()} kcal", style = MaterialTheme.typography.headlineSmall)
                NutrientTable(amounts, targets, showAll = false)
            }
            var all by remember { mutableStateOf(false) }
            TextButton(onClick = { all = !all }) { Text(if (all) "Hide details" else "All nutrients") }
            if (all) SectionCard(null) { NutrientTable(amounts, targets, showAll = true) }
            if (food.per100g.size <= 4) Hint("This food only lists a few nutrients, so micronutrient totals will be incomplete.")
        }
    }
}

fun sourceLabel(s: String) = when (s) {
    FoodSource.USDA -> "USDA"; FoodSource.OFF -> "Open Food Facts"; FoodSource.CUSTOM -> "Custom food"; FoodSource.RECIPE -> "Recipe"; else -> null
}

/** Rows "name   amount unit   % of target". [showAll] false = main label nutrients only. */
@Composable
fun NutrientTable(amounts: Map<String, Double>, targets: Map<String, Double?>, showAll: Boolean) {
    val keys = if (showAll) Nutrients.ALL.map { it.key }.filter { it in amounts }
    else listOf(Nutrients.PROTEIN, Nutrients.CARBS, Nutrients.FIBER, Nutrients.SUGARS, Nutrients.FAT, "sat_fat", Nutrients.SODIUM)
    keys.forEach { k ->
        val def = Nutrients.byKey.getValue(k)
        val v = amounts[k]
        val t = targets[k]
        Row(Modifier.fillMaxWidth()) {
            Text(def.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(if (v == null) "—" else "${def.format(v)} ${def.unit.label}", style = MaterialTheme.typography.bodyMedium)
            Text(
                if (v != null && t != null && t > 0) "${(v / t * 100).toInt()}%" else "",
                Modifier.padding(start = 12.dp).weight(0.3f), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
    }
}
