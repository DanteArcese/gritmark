package dev.gritmark.nutrition.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import java.time.LocalDate

object FoodSource {
    const val USDA = "USDA"
    const val OFF = "OFF"
    const val CUSTOM = "CUSTOM"
    const val RECIPE = "RECIPE"
    /** Calories/macros typed straight into the diary. Hidden from search. */
    const val QUICK = "QUICK"
}

enum class Meal(val title: String) { BREAKFAST("Breakfast"), LUNCH("Lunch"), DINNER("Dinner"), SNACK("Snacks") }

@Entity(
    tableName = "foods",
    indices = [Index(value = ["source", "sourceId"], unique = true), Index("barcode"), Index("name"), Index("lastUsedAt")],
)
data class Food(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: String,
    /** FDC id, OFF barcode, or a generated id for custom foods (keeps the unique index happy). */
    val sourceId: String,
    val barcode: String? = null,
    val name: String,
    val brand: String? = null,
    val defaultServingGrams: Double = 100.0,
    val defaultServingLabel: String? = null,
    val lastUsedAt: Long? = null,
    val isFavorite: Boolean = false,
    val archived: Boolean = false,
)

@Entity(
    tableName = "food_nutrients",
    primaryKeys = ["foodId", "nutrientKey"],
    foreignKeys = [ForeignKey(Food::class, ["id"], ["foodId"], onDelete = ForeignKey.CASCADE)],
)
data class FoodNutrient(val foodId: Long, val nutrientKey: String, val amountPer100g: Double)

@Entity(
    tableName = "serving_sizes",
    foreignKeys = [ForeignKey(Food::class, ["id"], ["foodId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("foodId")],
)
data class ServingSize(@PrimaryKey(autoGenerate = true) val id: Long = 0, val foodId: Long, val label: String, val grams: Double)

@Entity(
    tableName = "recipes",
    foreignKeys = [ForeignKey(Food::class, ["id"], ["foodId"], onDelete = ForeignKey.CASCADE)],
)
data class Recipe(@PrimaryKey val foodId: Long, val servings: Double)

@Entity(
    tableName = "recipe_ingredients",
    foreignKeys = [
        ForeignKey(Food::class, ["id"], ["recipeFoodId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Food::class, ["id"], ["ingredientFoodId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("recipeFoodId"), Index("ingredientFoodId")],
)
data class RecipeIngredient(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recipeFoodId: Long,
    val ingredientFoodId: Long,
    val grams: Double,
)

@Entity(
    tableName = "diary_entries",
    foreignKeys = [ForeignKey(Food::class, ["id"], ["foodId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("date"), Index("foodId")],
)
data class DiaryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    val meal: Meal,
    val foodId: Long,
    val grams: Double,
    /** What the user picked, for display ("2 × 1 slice"). Grams are the source of truth. */
    val servingLabel: String? = null,
    val servingQty: Double? = null,
    val loggedAt: Long,
)

@Entity(tableName = "saved_meals")
data class SavedMeal(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(
    tableName = "saved_meal_items",
    foreignKeys = [
        ForeignKey(SavedMeal::class, ["id"], ["mealId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Food::class, ["id"], ["foodId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("mealId"), Index("foodId")],
)
data class SavedMealItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mealId: Long,
    val foodId: Long,
    val grams: Double,
    val servingLabel: String? = null,
    val servingQty: Double? = null,
)

/** Overrides the default (FDA Daily Value) target for one nutrient. Null amount = not tracked. */
@Entity(tableName = "nutrient_targets")
data class NutrientTarget(@PrimaryKey val nutrientKey: String, val amount: Double?)

data class FoodWithNutrients(
    @Embedded val food: Food,
    @Relation(parentColumn = "id", entityColumn = "foodId") val nutrients: List<FoodNutrient>,
    @Relation(parentColumn = "id", entityColumn = "foodId") val servings: List<ServingSize>,
) {
    val per100g: Map<String, Double> get() = nutrients.associate { it.nutrientKey to it.amountPer100g }
}

data class DiaryEntryWithFood(
    @Embedded val entry: DiaryEntry,
    @Relation(entity = Food::class, parentColumn = "foodId", entityColumn = "id") val food: FoodWithNutrients,
)

data class SavedMealWithItems(
    @Embedded val meal: SavedMeal,
    @Relation(parentColumn = "id", entityColumn = "mealId") val items: List<SavedMealItem>,
)

data class RecipeIngredientWithFood(
    @Embedded val item: RecipeIngredient,
    @Relation(entity = Food::class, parentColumn = "ingredientFoodId", entityColumn = "id") val food: FoodWithNutrients,
)
