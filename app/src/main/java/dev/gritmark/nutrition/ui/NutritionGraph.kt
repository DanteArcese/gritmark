package dev.gritmark.nutrition.ui

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

fun NavGraphBuilder.nutritionGraph(nav: NavController) {
    composable<AddFoodRoute> { AddFoodScreen(nav) }
    composable<FoodDetailRoute> { FoodDetailScreen(nav) }
    composable<BarcodeScanRoute> { BarcodeScanScreen(nav) }
    composable<CustomFoodRoute> { CustomFoodScreen(nav) }
    composable<RecipeEditRoute> { RecipeEditScreen(nav) }
    composable<NutrientTargetsRoute> { NutrientTargetsScreen(nav) }
    composable<DayNutrientsRoute> { DayNutrientsScreen(nav) }
}
