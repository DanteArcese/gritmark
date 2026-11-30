package dev.gritmark.nutrition

import dev.gritmark.nutrition.data.NutritionMath
import org.junit.Assert.assertEquals
import org.junit.Test

class NutritionMathTest {
    @Test fun scaleAndSum() {
        val oats = mapOf("energy" to 380.0, "protein" to 13.0)
        assertEquals(152.0, NutritionMath.scale(oats, 40.0)["energy"]!!, 1e-9)
        val total = NutritionMath.sum(listOf(NutritionMath.scale(oats, 40.0), mapOf("energy" to 100.0, "fat" to 3.0)))
        assertEquals(252.0, total["energy"]!!, 1e-9)
        assertEquals(3.0, total["fat"]!!, 1e-9)
        assertEquals(5.2, total["protein"]!!, 1e-9)
    }

    @Test fun recipe() {
        // 200 g rice (130 kcal/100g) + 100 g chicken (165 kcal/100g) = 425 kcal over 300 g
        val per100 = NutritionMath.recipePer100g(listOf(mapOf("energy" to 130.0) to 200.0, mapOf("energy" to 165.0) to 100.0))
        assertEquals(425.0 / 3.0, per100["energy"]!!, 1e-9)
        // Cooked weight override: water lost, same total energy over 250 g
        assertEquals(170.0, NutritionMath.recipePer100g(listOf(mapOf("energy" to 130.0) to 200.0, mapOf("energy" to 165.0) to 100.0), 250.0)["energy"]!!, 1e-9)
        assertEquals(emptyMap<String, Double>(), NutritionMath.recipePer100g(emptyList()))
    }

    @Test fun servingConversionAndSplit() {
        assertEquals(400.0, NutritionMath.perServingToPer100g(mapOf("energy" to 120.0), 30.0)["energy"]!!, 1e-9)
        val (p, c, f) = NutritionMath.macroSplit(mapOf("protein" to 25.0, "carbs" to 25.0, "fat" to 0.0))
        assertEquals(0.5, p, 1e-9); assertEquals(0.5, c, 1e-9); assertEquals(0.0, f, 1e-9)
        assertEquals(165.0, NutritionMath.kcalFromMacros(10.0, 20.0, 5.0), 1e-9)
    }
}
