package dev.gritmark.nutrition

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import dev.gritmark.nutrition.api.FoodApi
import dev.gritmark.nutrition.api.FoodParsers
import dev.gritmark.nutrition.data.Meal
import dev.gritmark.nutrition.data.NutritionMath
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import dev.gritmark.nutrition.data.Portion
import dev.gritmark.nutrition.ui.nutrients
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class NutritionRepositoryTest {
    private lateinit var db: GritmarkDatabase
    private lateinit var repo: NutritionRepository
    private val today = LocalDate.of(2026, 11, 30)
    private fun fixture(name: String) = javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).allowMainThreadQueries().build()
        repo = NutritionRepository(db, FoodApi(), HealthConnectManager(ctx))
    }

    @After fun tearDown() = db.close()

    private suspend fun dayKcal(d: LocalDate) = NutritionMath.sum(repo.observeDay(d).first().map { it.nutrients() })[Nutrients.ENERGY] ?: 0.0

    @Test fun diaryFlow() = runTest {
        val cheddar = repo.upsertRemote(FoodParsers.usdaSearch(fixture("usda_search.json"))[0])
        assertEquals(cheddar, repo.upsertRemote(FoodParsers.usdaSearch(fixture("usda_search.json"))[0])) // same id on re-import
        val food = repo.food(cheddar)!!
        assertEquals(28.0, food.food.defaultServingGrams, 1e-9)

        repo.addEntry(today.minusDays(1), Meal.LUNCH, cheddar, Portion(56.0, "1 oz", 2.0), now = 1)
        assertEquals(393 * 0.56, dayKcal(today.minusDays(1)), 1e-9)
        assertEquals(1, repo.copyMeal(today.minusDays(1), today, Meal.LUNCH))
        repo.quickAdd(today, Meal.SNACK, "Bar", 200.0, 10.0, 20.0, 8.0)
        assertEquals(393 * 0.56 + 200, dayKcal(today), 1e-9)
        assertEquals(listOf(cheddar), repo.observeRecent().first().map { it.food.id }) // quick add is hidden

        val mealId = repo.saveMeal("Cheese plate", today, Meal.LUNCH)
        repo.logSavedMeal(mealId, today, Meal.DINNER)
        assertEquals(2, repo.observeDay(today).first().count { it.food.food.id == cheddar })

        repo.deleteEntry(repo.observeDay(today).first().first { it.entry.meal == Meal.SNACK }.entry)
        assertEquals(2 * 393 * 0.56, dayKcal(today), 1e-9)
    }

    @Test fun customFoodAndRecipe() = runTest {
        val bread = repo.saveCustomFood(0, "Bread", null, "123", "1 slice", 40.0, mapOf(Nutrients.ENERGY to 100.0, Nutrients.PROTEIN to 4.0))
        assertEquals(250.0, repo.food(bread)!!.per100g[Nutrients.ENERGY]!!, 1e-9)
        assertEquals(bread, repo.lookupBarcode("123")) // local hit, no network

        val pb = repo.saveCustomFood(0, "Peanut butter", null, null, "1 tbsp", 16.0, mapOf(Nutrients.ENERGY to 96.0))
        val sandwich = repo.createRecipe("PB toast", servings = 2.0)
        repo.addIngredient(sandwich, bread, 80.0) // 200 kcal
        repo.addIngredient(sandwich, pb, 32.0)    // 192 kcal
        val r = repo.food(sandwich)!!
        assertEquals(56.0, r.food.defaultServingGrams, 1e-9)                       // 112 g / 2
        assertEquals(196.0, NutritionMath.scale(r.per100g, 56.0)[Nutrients.ENERGY]!!, 1e-9) // 392 / 2
        repo.updateRecipe(sandwich, "PB toast", 4.0)
        assertEquals(98.0, NutritionMath.scale(repo.food(sandwich)!!.per100g, repo.food(sandwich)!!.food.defaultServingGrams)[Nutrients.ENERGY]!!, 1e-9)
    }

    @Test fun targets() = runTest {
        assertEquals(2000.0, repo.observeTargets().first()[Nutrients.ENERGY]!!, 1e-9)
        repo.setTarget(Nutrients.ENERGY, 2600.0)
        repo.setTarget(Nutrients.SUGARS, null)
        assertEquals(2600.0, repo.observeTargets().first()[Nutrients.ENERGY]!!, 1e-9)
        repo.resetTarget(Nutrients.ENERGY)
        assertEquals(2000.0, repo.observeTargets().first()[Nutrients.ENERGY]!!, 1e-9)
    }
}
