package dev.gritmark.nutrition.ui

import kotlinx.serialization.Serializable

/** recipeId > 0: picking an ingredient for that recipe instead of logging to the diary. */
@Serializable data class AddFoodRoute(val date: String, val meal: String, val recipeId: Long = 0)
/** entryId > 0 edits an existing diary entry. */
@Serializable data class FoodDetailRoute(val foodId: Long, val date: String = "", val meal: String = "", val entryId: Long = 0, val recipeId: Long = 0)
@Serializable data class BarcodeScanRoute(val date: String, val meal: String, val recipeId: Long = 0)
@Serializable data class CustomFoodRoute(val foodId: Long = 0, val barcode: String = "", val date: String = "", val meal: String = "", val recipeId: Long = 0)
@Serializable data class RecipeEditRoute(val foodId: Long)
@Serializable object NutrientTargetsRoute
@Serializable data class DayNutrientsRoute(val date: String)
