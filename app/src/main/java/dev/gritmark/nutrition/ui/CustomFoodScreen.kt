package dev.gritmark.nutrition.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.gritmark.core.ui.nav.BackTopBar
import dev.gritmark.core.units.Format
import dev.gritmark.nutrition.api.format
import dev.gritmark.nutrition.data.FoodWithNutrients
import dev.gritmark.nutrition.data.NutritionMath
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CustomFoodViewModel @Inject constructor(private val repo: NutritionRepository, handle: SavedStateHandle) : ViewModel() {
    val route = handle.toRoute<CustomFoodRoute>()
    suspend fun load(): FoodWithNutrients? = if (route.foodId > 0) repo.food(route.foodId) else null
    fun save(name: String, brand: String, barcode: String, label: String, grams: Double, perServing: Map<String, Double>, then: (Long) -> Unit) =
        viewModelScope.launch { then(repo.saveCustomFood(route.foodId, name, brand, barcode, label, grams, perServing)) }
    fun archive(then: () -> Unit) = viewModelScope.launch { repo.archiveFood(route.foodId); then() }
}

private val MAIN = listOf(Nutrients.ENERGY, Nutrients.PROTEIN, Nutrients.CARBS, Nutrients.FIBER, Nutrients.SUGARS, Nutrients.FAT, "sat_fat", Nutrients.SODIUM)

@Composable
fun CustomFoodScreen(nav: NavController, vm: CustomFoodViewModel = hiltViewModel()) {
    val r = vm.route
    var name by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf("") }
    var barcode by remember { mutableStateOf(r.barcode) }
    var label by remember { mutableStateOf("1 serving") }
    var grams by remember { mutableStateOf("100") }
    val values = remember { mutableStateMapOf<String, String>() }
    var more by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.load()?.let { f ->
            name = f.food.name; brand = f.food.brand.orEmpty(); barcode = f.food.barcode.orEmpty()
            label = f.food.defaultServingLabel.orEmpty(); grams = Format.number(f.food.defaultServingGrams)
            NutritionMath.scale(f.per100g, f.food.defaultServingGrams).forEach { (k, v) -> values[k] = Nutrients.byKey[k]?.format(v) ?: "" }
            more = f.per100g.keys.any { it !in MAIN }
        }
    }
    val g = grams.replace(',', '.').toDoubleOrNull()
    val valid = name.isNotBlank() && g != null && g > 0 && values[Nutrients.ENERGY]?.replace(',', '.')?.toDoubleOrNull() != null

    Scaffold(topBar = {
        BackTopBar(if (r.foodId > 0) "Edit food" else "Create food", { nav.popBackStack() }) {
            if (r.foodId > 0) TextButton(onClick = { vm.archive { nav.popBackStack() } }) { Text("Archive") }
        }
    }) { p ->
        Column(Modifier.fillMaxSize().padding(p).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (r.barcode.isNotBlank() && r.foodId == 0L) Hint("Barcode ${r.barcode} wasn't found online. Enter the label and it'll be recognised next time.")
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(brand, { brand = it }, label = { Text("Brand (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(barcode, { barcode = it.filter(Char::isDigit) }, label = { Text("Barcode (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(label, { label = it }, label = { Text("Serving") }, singleLine = true, modifier = Modifier.weight(1f))
                DecimalField("Grams", grams, Modifier.weight(0.6f)) { grams = it }
            }
            Text("Per serving", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            val keys = if (more) Nutrients.ALL.map { it.key } else MAIN
            keys.forEach { k ->
                val def = Nutrients.byKey.getValue(k)
                DecimalField("${def.name} (${def.unit.label})", values[k] ?: "", Modifier.fillMaxWidth()) { values[k] = it }
            }
            if (!more) TextButton(onClick = { more = true }) { Text("More nutrients") }
            Button(
                enabled = valid,
                onClick = {
                    val per = values.mapNotNull { (k, v) -> v.replace(',', '.').toDoubleOrNull()?.let { k to it } }.toMap()
                    vm.save(name.trim(), brand.trim(), barcode, label.trim(), g!!, per) { id ->
                        if (r.foodId > 0) nav.popBackStack()
                        else nav.navigate(FoodDetailRoute(id, r.date, r.meal, recipeId = r.recipeId)) { popUpTo<CustomFoodRoute> { inclusive = true } }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save") }
        }
    }
}
