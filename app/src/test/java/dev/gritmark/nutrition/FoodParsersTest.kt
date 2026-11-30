package dev.gritmark.nutrition

import dev.gritmark.nutrition.api.Barcodes
import dev.gritmark.nutrition.api.FoodParsers
import dev.gritmark.nutrition.data.FoodSource
import dev.gritmark.nutrition.data.Nutrients
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixtures are real API responses captured on 2026-11-30, trimmed. */
class FoodParsersTest {
    private fun fixture(name: String) = javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    @Test fun usdaSearchBranded() {
        val foods = FoodParsers.usdaSearch(fixture("usda_search.json"))
        assertEquals(3, foods.size)
        val cheddar = foods[0]
        assertEquals(FoodSource.USDA, cheddar.source)
        assertEquals("2057648", cheddar.sourceId)
        assertEquals("Cheddar Cheese", cheddar.name)          // title-cased from CHEDDAR CHEESE
        assertEquals("Grafton Village", cheddar.brand)
        assertEquals("094395000172", cheddar.barcode)
        assertEquals(393.0, cheddar.per100g[Nutrients.ENERGY]!!, 1e-9)
        assertEquals(21.4, cheddar.per100g[Nutrients.PROTEIN]!!, 1e-9)
        assertEquals("1 oz" to 28.0, cheddar.servings.first()) // "1 ONZ" cleaned up
    }

    @Test fun usdaSearchGeneric() {
        val banana = FoodParsers.usdaSearch(fixture("usda_search.json")).last()
        assertEquals("Bananas, raw", banana.name)             // generic names keep their case
        assertNull(banana.brand)
        assertEquals(89.0, banana.per100g[Nutrients.ENERGY]!!, 1e-9)
        assertTrue(banana.servings.isEmpty())
    }

    @Test fun usdaDetailPortionsAndMicros() {
        val f = FoodParsers.usdaDetail(fixture("usda_detail_sr.json"))!!
        assertEquals("173944", f.sourceId)
        assertTrue(f.servings.contains("1 cup, sliced" to 150.0))
        assertTrue(f.servings.contains("1 NLEA serving" to 126.0))
        assertEquals(8.7, f.per100g["vit_c"]!!, 1e-9)          // mg
        assertEquals(1.0, f.per100g["selenium"]!!, 1e-9)       // µg stays µg
        assertEquals(358.0, f.per100g["potassium"]!!, 1e-9)
        assertEquals(20.0, f.per100g["folate"]!!, 1e-9)        // DFE (435) preferred over total (417)
    }

    @Test fun usdaDetailBranded() {
        val f = FoodParsers.usdaDetail(fixture("usda_detail_branded.json"))!!
        assertEquals(679.0, f.per100g[Nutrients.SODIUM]!!, 1e-9)
        assertEquals(89.0, f.per100g["cholesterol"]!!, 1e-9)
        assertEquals(28.0, f.servings.first().second, 1e-9)
    }

    @Test fun openFoodFacts() {
        val f = FoodParsers.offProduct(fixture("off_cereal.json"))!!
        assertEquals(FoodSource.OFF, f.source)
        assertEquals("Cheerios", f.name)
        assertEquals(358.97, f.per100g[Nutrients.ENERGY]!!, 0.01)
        assertEquals(487.18, f.per100g[Nutrients.SODIUM]!!, 0.01) // OFF reports grams → mg
        assertEquals(10.26, f.per100g[Nutrients.FIBER]!!, 0.01)
        assertEquals(39.0, f.servings.first().second, 1e-9)
        assertNull(FoodParsers.offProduct(fixture("off_missing.json")))
    }

    @Test fun energyFallsBackToMacros() {
        val body = """{"status":1,"code":"1","product":{"code":"1","product_name":"X","nutriments":{"proteins_100g":10,"carbohydrates_100g":20,"fat_100g":5}}}"""
        assertEquals(165.0, FoodParsers.offProduct(body)!!.per100g[Nutrients.ENERGY]!!, 1e-9)
    }

    @Test fun unitConversion() {
        val sodium = Nutrients.byKey.getValue(Nutrients.SODIUM)
        assertEquals(500.0, Nutrients.convert(0.5, "G", sodium)!!, 1e-9)
        assertEquals(0.5, Nutrients.convert(500.0, "UG", sodium)!!, 1e-9)
        assertEquals(100.0, Nutrients.convert(418.4, "kJ", Nutrients.byKey.getValue(Nutrients.ENERGY))!!, 1e-9)
        assertNull(Nutrients.convert(1.0, "IU", sodium))
    }

    @Test fun barcodes() {
        assertTrue(Barcodes.same("0016000275287", "016000275287"))
        assertNotNull(Barcodes.normalize("000"))
    }
}
