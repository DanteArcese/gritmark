package dev.gritmark.nutrition.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface NutritionDao {
    // Foods
    @Insert suspend fun insertFood(f: Food): Long
    @Update suspend fun updateFood(f: Food)
    @Query("SELECT * FROM foods WHERE source = :source AND sourceId = :sourceId") suspend fun findFood(source: String, sourceId: String): Food?
    @Query("SELECT * FROM foods WHERE barcode = :code AND archived = 0 LIMIT 1") suspend fun findByBarcode(code: String): Food?
    @Query("SELECT * FROM foods WHERE id = :id") suspend fun food(id: Long): Food?
    @Transaction @Query("SELECT * FROM foods WHERE id = :id") suspend fun foodFull(id: Long): FoodWithNutrients?
    @Transaction @Query("SELECT * FROM foods WHERE id = :id") fun observeFoodFull(id: Long): Flow<FoodWithNutrients?>

    @Transaction
    @Query("SELECT * FROM foods WHERE source != 'QUICK' AND archived = 0 AND name LIKE '%' || :q || '%' ORDER BY (lastUsedAt IS NULL), lastUsedAt DESC, name LIMIT 30")
    suspend fun searchLocal(q: String): List<FoodWithNutrients>

    @Transaction
    @Query("SELECT * FROM foods WHERE source != 'QUICK' AND archived = 0 AND lastUsedAt IS NOT NULL ORDER BY lastUsedAt DESC LIMIT 50")
    fun observeRecent(): Flow<List<FoodWithNutrients>>

    @Transaction
    @Query("SELECT * FROM foods WHERE isFavorite = 1 AND archived = 0 ORDER BY name COLLATE NOCASE")
    fun observeFavorites(): Flow<List<FoodWithNutrients>>

    @Transaction
    @Query("SELECT * FROM foods WHERE source IN ('CUSTOM','RECIPE') AND archived = 0 ORDER BY name COLLATE NOCASE")
    fun observeMine(): Flow<List<FoodWithNutrients>>

    @Query("UPDATE foods SET lastUsedAt = :at WHERE id = :id") suspend fun touch(id: Long, at: Long)
    @Query("UPDATE foods SET isFavorite = :fav WHERE id = :id") suspend fun setFavorite(id: Long, fav: Boolean)

    @Query("DELETE FROM food_nutrients WHERE foodId = :foodId") suspend fun clearNutrients(foodId: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertNutrients(n: List<FoodNutrient>)
    @Query("DELETE FROM serving_sizes WHERE foodId = :foodId") suspend fun clearServings(foodId: Long)
    @Insert suspend fun insertServings(s: List<ServingSize>)

    // Recipes
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertRecipe(r: Recipe)
    @Query("SELECT * FROM recipes WHERE foodId = :foodId") suspend fun recipe(foodId: Long): Recipe?
    @Transaction @Query("SELECT * FROM recipe_ingredients WHERE recipeFoodId = :foodId") suspend fun ingredients(foodId: Long): List<RecipeIngredientWithFood>
    @Transaction @Query("SELECT * FROM recipe_ingredients WHERE recipeFoodId = :foodId ORDER BY id") fun observeIngredients(foodId: Long): Flow<List<RecipeIngredientWithFood>>
    @Query("SELECT * FROM recipes WHERE foodId = :foodId") fun observeRecipe(foodId: Long): Flow<Recipe?>
    @Delete suspend fun deleteIngredient(i: RecipeIngredient)
    @Update suspend fun updateIngredient(i: RecipeIngredient)
    @Insert suspend fun insertIngredients(i: List<RecipeIngredient>)

    // Diary
    @Transaction @Query("SELECT * FROM diary_entries WHERE date = :date ORDER BY loggedAt")
    fun observeDay(date: LocalDate): Flow<List<DiaryEntryWithFood>>
    @Transaction @Query("SELECT * FROM diary_entries WHERE date = :date ORDER BY loggedAt")
    suspend fun day(date: LocalDate): List<DiaryEntryWithFood>
    @Transaction @Query("SELECT * FROM diary_entries WHERE date BETWEEN :from AND :to ORDER BY date, loggedAt")
    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<DiaryEntryWithFood>>
    @Query("SELECT * FROM diary_entries WHERE date = :date AND meal = :meal ORDER BY loggedAt")
    suspend fun entries(date: LocalDate, meal: Meal): List<DiaryEntry>
    @Query("SELECT DISTINCT date FROM diary_entries ORDER BY date DESC") fun observeLoggedDates(): Flow<List<LocalDate>>
    @Insert suspend fun insertEntry(e: DiaryEntry): Long
    @Insert suspend fun insertEntries(e: List<DiaryEntry>)
    @Update suspend fun updateEntry(e: DiaryEntry)
    @Delete suspend fun deleteEntry(e: DiaryEntry)
    @Query("SELECT * FROM diary_entries WHERE id = :id") suspend fun entry(id: Long): DiaryEntry?

    // Saved meals
    @Transaction @Query("SELECT * FROM saved_meals ORDER BY name COLLATE NOCASE") fun observeSavedMeals(): Flow<List<SavedMealWithItems>>
    @Transaction @Query("SELECT * FROM saved_meals WHERE id = :id") suspend fun savedMeal(id: Long): SavedMealWithItems?
    @Insert suspend fun insertSavedMeal(m: SavedMeal): Long
    @Insert suspend fun insertSavedMealItems(i: List<SavedMealItem>)
    @Query("DELETE FROM saved_meals WHERE id = :id") suspend fun deleteSavedMeal(id: Long)

    // Targets
    @Query("SELECT * FROM nutrient_targets") fun observeTargets(): Flow<List<NutrientTarget>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertTarget(t: NutrientTarget)
    @Query("DELETE FROM nutrient_targets WHERE nutrientKey = :key") suspend fun resetTarget(key: String)
}
