package dev.gritmark.nutrition.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import dev.gritmark.core.ui.components.NumberInputDialog
import dev.gritmark.core.ui.components.SectionCard
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.nutrition.data.NutritionMath
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import dev.gritmark.nutrition.data.RecipeIngredient
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class RecipeEditViewModel @Inject constructor(private val repo: NutritionRepository, handle: SavedStateHandle) : ViewModel() {
    val id = handle.toRoute<RecipeEditRoute>().foodId
    val food = repo.observeFood(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val recipe = repo.observeRecipe(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val ingredients = repo.observeIngredients(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val targets = repo.observeTargets().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun update(name: String, servings: Double) = viewModelScope.launch { repo.updateRecipe(id, name, servings) }
    fun remove(i: RecipeIngredient) = viewModelScope.launch { repo.removeIngredient(i) }
    fun setGrams(i: RecipeIngredient, g: Double) = viewModelScope.launch { repo.updateIngredient(i.copy(grams = g)) }
    fun delete(then: () -> Unit) = viewModelScope.launch { repo.archiveFood(id); then() }
}

@Composable
fun RecipeEditScreen(nav: NavController, vm: RecipeEditViewModel = hiltViewModel()) {
    val food by vm.food.collectAsStateWithLifecycle()
    val recipe by vm.recipe.collectAsStateWithLifecycle()
    val items by vm.ingredients.collectAsStateWithLifecycle()
    val targets by vm.targets.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var servings by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var editGrams by remember { mutableStateOf<RecipeIngredient?>(null) }
    LaunchedEffect(food, recipe) {
        if (!loaded && food != null && recipe != null) { name = food!!.food.name; servings = Format.number(recipe!!.servings, 2); loaded = true }
    }
    fun push() { val s = servings.replace(',', '.').toDoubleOrNull(); if (name.isNotBlank() && s != null && s > 0) vm.update(name.trim(), s) }

    Scaffold(
        topBar = { BackTopBar("Recipe", { nav.popBackStack() }) { TextButton(onClick = { vm.delete { nav.popBackStack() } }) { Text("Delete") } } },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { nav.navigate(AddFoodRoute(LocalDate.now().toString(), "", recipeId = vm.id)) },
                icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add ingredient") },
            )
        },
    ) { p ->
        LazyColumn(Modifier.fillMaxSize().padding(p).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedTextField(name, { name = it; push() }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            item { DecimalField("Servings", servings, Modifier.fillMaxWidth()) { servings = it; push() } }
            item {
                val f = food
                if (f != null) SectionCard("Per serving (${Format.number(f.food.defaultServingGrams)} g)") {
                    val per = NutritionMath.scale(f.per100g, f.food.defaultServingGrams)
                    Text("${(per[Nutrients.ENERGY] ?: 0.0).toInt()} kcal", style = MaterialTheme.typography.titleLarge)
                    NutrientTable(per, targets, showAll = false)
                }
            }
            item { Text("Ingredients", style = MaterialTheme.typography.titleMedium) }
            if (items.isEmpty()) item { Hint("Add ingredients with the button below.") }
            items(items, key = { it.item.id }) { i ->
                val kcal = (i.food.per100g[Nutrients.ENERGY] ?: 0.0) * i.item.grams / 100
                ListItem(
                    headlineContent = { Text(i.food.food.name) },
                    supportingContent = { Text("${Format.number(i.item.grams)} g · ${kcal.toInt()} kcal") },
                    trailingContent = {
                        Row {
                            TextButton(onClick = { editGrams = i.item }) { Text("Amount") }
                            IconButton(onClick = { vm.remove(i.item) }) { Icon(Icons.Filled.Delete, "Remove ingredient") }
                        }
                    },
                )
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(40.dp)) }
        }
    }
    editGrams?.let { i ->
        NumberInputDialog("Amount", "grams", Format.number(i.grams), { editGrams = null }) { vm.setGrams(i, it); editGrams = null }
    }
}
