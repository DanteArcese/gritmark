package dev.gritmark.nutrition.data

import androidx.room.withTransaction
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.nutrition.api.FoodApi
import dev.gritmark.nutrition.api.RemoteFood
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** A food and how much of it, for display. */
data class Portion(val grams: Double, val label: String?, val qty: Double?)

@Singleton
class NutritionRepository @Inject constructor(
    private val db: GritmarkDatabase,
    private val api: FoodApi,
    private val health: HealthConnectManager,
) {
    private val dao = db.nutritionDao()

    // ---- Diary ----
    fun observeDay(date: LocalDate) = dao.observeDay(date)
    fun observeRange(from: LocalDate, to: LocalDate) = dao.observeRange(from, to)
    fun observeLoggedDates() = dao.observeLoggedDates()

    suspend fun addEntry(date: LocalDate, meal: Meal, foodId: Long, p: Portion, now: Long = System.currentTimeMillis()): Long {
        val id = db.withTransaction {
            dao.touch(foodId, now)
            dao.insertEntry(DiaryEntry(date = date, meal = meal, foodId = foodId, grams = p.grams, servingLabel = p.label, servingQty = p.qty, loggedAt = now))
        }
        syncDay(date)
        return id
    }

    suspend fun updateEntry(e: DiaryEntry) { dao.updateEntry(e); syncDay(e.date) }
    suspend fun entry(id: Long) = dao.entry(id)
    suspend fun deleteEntry(e: DiaryEntry) { dao.deleteEntry(e); syncDay(e.date) }
    suspend fun moveEntry(e: DiaryEntry, meal: Meal) = updateEntry(e.copy(meal = meal))

    /** Copies every entry of [meal] on [from] to the same meal on [to]. Returns how many. */
    suspend fun copyMeal(from: LocalDate, to: LocalDate, meal: Meal, now: Long = System.currentTimeMillis()): Int {
        val src = dao.entries(from, meal)
        dao.insertEntries(src.mapIndexed { i, e -> e.copy(id = 0, date = to, loggedAt = now + i) })
        if (src.isNotEmpty()) syncDay(to)
        return src.size
    }

    suspend fun quickAdd(date: LocalDate, meal: Meal, name: String, kcal: Double, protein: Double, carbs: Double, fat: Double): Long {
        val foodId = db.withTransaction {
            val id = dao.insertFood(Food(source = FoodSource.QUICK, sourceId = UUID.randomUUID().toString(), name = name.ifBlank { "Quick add" }))
            // Stored "per 100 g" with a 100 g entry so the generic math works unchanged.
            dao.insertNutrients(
                mapOf(Nutrients.ENERGY to kcal, Nutrients.PROTEIN to protein, Nutrients.CARBS to carbs, Nutrients.FAT to fat)
                    .filterValues { it > 0 }.map { (k, v) -> FoodNutrient(id, k, v) }
            )
            id
        }
        return addEntry(date, meal, foodId, Portion(100.0, null, null))
    }

    // ---- Foods ----
    fun observeFood(id: Long) = dao.observeFoodFull(id)
    suspend fun food(id: Long) = dao.foodFull(id)
    fun observeRecent() = dao.observeRecent()
    fun observeFavorites() = dao.observeFavorites()
    fun observeMine() = dao.observeMine()
    suspend fun searchLocal(q: String) = dao.searchLocal(q.trim())
    suspend fun setFavorite(id: Long, fav: Boolean) = dao.setFavorite(id, fav)
    suspend fun archiveFood(id: Long) { dao.food(id)?.let { dao.updateFood(it.copy(archived = true)) } }

    val usingDemoKey get() = api.usingDemoKey
    suspend fun searchOnline(q: String): List<RemoteFood> = api.searchUsda(q)

    /**
     * Saves a remote food locally (fetching full USDA details for portions when possible) and
     * returns its id. Re-importing the same food refreshes it in place.
     */
    suspend fun import(remote: RemoteFood): Long {
        val full = if (remote.source == FoodSource.USDA) runCatching { api.usdaDetail(remote.sourceId) }.getOrNull() ?: remote else remote
        // Search results carry the branded serving; details sometimes don't. Keep both.
        val merged = full.copy(
            per100g = remote.per100g + full.per100g,
            servings = (full.servings + remote.servings).distinctBy { it.first },
            barcode = full.barcode ?: remote.barcode,
        )
        return upsertRemote(merged)
    }

    suspend fun upsertRemote(r: RemoteFood): Long = db.withTransaction {
        val existing = dao.findFood(r.source, r.sourceId)
        val default = r.servings.firstOrNull()
        val food = Food(
            id = existing?.id ?: 0, source = r.source, sourceId = r.sourceId, barcode = r.barcode, name = r.name, brand = r.brand,
            defaultServingGrams = default?.second ?: 100.0, defaultServingLabel = default?.first,
            lastUsedAt = existing?.lastUsedAt, isFavorite = existing?.isFavorite ?: false,
        )
        val id = if (existing == null) dao.insertFood(food) else { dao.updateFood(food); existing.id }
        dao.clearNutrients(id)
        dao.insertNutrients(r.per100g.map { (k, v) -> FoodNutrient(id, k, v) })
        dao.clearServings(id)
        dao.insertServings(r.servings.map { (label, g) -> ServingSize(foodId = id, label = label, grams = g) })
        id
    }

    /** Local cache → Open Food Facts → USDA Branded. Null = unknown barcode. */
    suspend fun lookupBarcode(code: String): Long? {
        dao.findByBarcode(code)?.let { return it.id }
        val remote = api.offProduct(code)?.takeIf { it.per100g.isNotEmpty() }
            ?: runCatching { api.usdaByBarcode(code) }.getOrNull()
            ?: return null
        return upsertRemote(remote)
    }

    /** Creates or updates a custom food from per-serving values. */
    suspend fun saveCustomFood(
        id: Long, name: String, brand: String?, barcode: String?, servingLabel: String, servingGrams: Double, perServing: Map<String, Double>,
    ): Long = db.withTransaction {
        val existing = if (id > 0) dao.food(id) else null
        val food = Food(
            id = existing?.id ?: 0, source = FoodSource.CUSTOM, sourceId = existing?.sourceId ?: UUID.randomUUID().toString(),
            barcode = barcode?.ifBlank { null }, name = name, brand = brand?.ifBlank { null },
            defaultServingGrams = servingGrams, defaultServingLabel = servingLabel.ifBlank { null },
            lastUsedAt = existing?.lastUsedAt, isFavorite = existing?.isFavorite ?: false,
        )
        val fid = if (existing == null) dao.insertFood(food) else { dao.updateFood(food); existing.id }
        dao.clearNutrients(fid)
        dao.insertNutrients(NutritionMath.perServingToPer100g(perServing, servingGrams).filterValues { it > 0 }.map { (k, v) -> FoodNutrient(fid, k, v) })
        dao.clearServings(fid)
        if (servingLabel.isNotBlank()) dao.insertServings(listOf(ServingSize(foodId = fid, label = servingLabel, grams = servingGrams)))
        fid
    }

    // ---- Recipes (edited in place; nutrients recomputed after every change) ----
    suspend fun recipe(foodId: Long): Pair<Recipe?, List<RecipeIngredientWithFood>> = dao.recipe(foodId) to dao.ingredients(foodId)
    fun observeIngredients(foodId: Long) = dao.observeIngredients(foodId)
    fun observeRecipe(foodId: Long) = dao.observeRecipe(foodId)

    suspend fun createRecipe(name: String, servings: Double = 1.0): Long = db.withTransaction {
        val id = dao.insertFood(Food(source = FoodSource.RECIPE, sourceId = UUID.randomUUID().toString(), name = name, defaultServingLabel = "1 serving"))
        dao.upsertRecipe(Recipe(id, servings))
        recompute(id)
        id
    }

    suspend fun addIngredient(recipeId: Long, foodId: Long, grams: Double) = db.withTransaction {
        dao.insertIngredients(listOf(RecipeIngredient(recipeFoodId = recipeId, ingredientFoodId = foodId, grams = grams)))
        recompute(recipeId)
    }

    suspend fun removeIngredient(i: RecipeIngredient) = db.withTransaction { dao.deleteIngredient(i); recompute(i.recipeFoodId) }
    suspend fun updateIngredient(i: RecipeIngredient) = db.withTransaction { dao.updateIngredient(i); recompute(i.recipeFoodId) }

    suspend fun updateRecipe(foodId: Long, name: String, servings: Double) = db.withTransaction {
        dao.food(foodId)?.let { dao.updateFood(it.copy(name = name)) }
        dao.upsertRecipe(Recipe(foodId, servings.coerceAtLeast(0.1)))
        recompute(foodId)
    }

    private suspend fun recompute(recipeId: Long) {
        val parts = dao.ingredients(recipeId).map { it.food.per100g to it.item.grams }
        val servings = dao.recipe(recipeId)?.servings ?: 1.0
        val total = parts.sumOf { it.second }
        val per100 = NutritionMath.recipePer100g(parts, total)
        val servingGrams = if (total > 0) total / servings else 100.0
        dao.food(recipeId)?.let { dao.updateFood(it.copy(defaultServingGrams = servingGrams, defaultServingLabel = "1 serving")) }
        dao.clearNutrients(recipeId)
        dao.insertNutrients(per100.filterValues { it > 0 }.map { (k, v) -> FoodNutrient(recipeId, k, v) })
        dao.clearServings(recipeId)
        dao.insertServings(listOf(ServingSize(foodId = recipeId, label = "1 serving", grams = servingGrams)))
    }

    // ---- Saved meals ----
    fun observeSavedMeals() = dao.observeSavedMeals()

    suspend fun saveMeal(name: String, date: LocalDate, meal: Meal): Long = db.withTransaction {
        val entries = dao.entries(date, meal)
        val id = dao.insertSavedMeal(SavedMeal(name = name))
        dao.insertSavedMealItems(entries.map { SavedMealItem(mealId = id, foodId = it.foodId, grams = it.grams, servingLabel = it.servingLabel, servingQty = it.servingQty) })
        id
    }

    suspend fun logSavedMeal(mealId: Long, date: LocalDate, meal: Meal, now: Long = System.currentTimeMillis()) {
        val m = dao.savedMeal(mealId) ?: return
        db.withTransaction {
            m.items.forEach { dao.touch(it.foodId, now) }
            dao.insertEntries(m.items.mapIndexed { i, it ->
                DiaryEntry(date = date, meal = meal, foodId = it.foodId, grams = it.grams, servingLabel = it.servingLabel, servingQty = it.servingQty, loggedAt = now + i)
            })
        }
        syncDay(date)
    }

    suspend fun deleteSavedMeal(id: Long) = dao.deleteSavedMeal(id)

    // ---- Targets ----
    /** Effective targets: user overrides on top of FDA Daily Values. */
    fun observeTargets(): Flow<Map<String, Double?>> = dao.observeTargets().map { rows ->
        val overrides = rows.associate { it.nutrientKey to it.amount }
        Nutrients.ALL.associate { it.key to if (it.key in overrides) overrides[it.key] else it.dv }
    }

    suspend fun setTarget(key: String, amount: Double?) = dao.upsertTarget(NutrientTarget(key, amount))
    suspend fun resetTarget(key: String) = dao.resetTarget(key)

    // ---- Health Connect ----
    private suspend fun syncDay(date: LocalDate) {
        val entries = dao.day(date)
        health.writeNutritionDay(date, Meal.entries.associateWith { meal ->
            val list = entries.filter { it.entry.meal == meal }
            MealTotals(
                firstLoggedAt = list.minOfOrNull { it.entry.loggedAt },
                totals = NutritionMath.sum(list.map { NutritionMath.scale(it.food.per100g, it.entry.grams) }),
            )
        })
    }
}

data class MealTotals(val firstLoggedAt: Long?, val totals: Map<String, Double>)
