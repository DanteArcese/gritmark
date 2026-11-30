package dev.gritmark.nutrition.data

/** Pure nutrient arithmetic. Amounts are per-100 g maps keyed by [NutrientDef.key]. */
object NutritionMath {
    fun scale(per100g: Map<String, Double>, grams: Double): Map<String, Double> =
        per100g.mapValues { (_, v) -> v * grams / 100.0 }

    fun sum(parts: Iterable<Map<String, Double>>): Map<String, Double> {
        val out = HashMap<String, Double>()
        parts.forEach { m -> m.forEach { (k, v) -> out[k] = (out[k] ?: 0.0) + v } }
        return out
    }

    /** Recipe: total nutrients of all ingredients → per 100 g of the cooked/combined total weight. */
    fun recipePer100g(ingredients: List<Pair<Map<String, Double>, Double>>, totalGrams: Double? = null): Map<String, Double> {
        val weight = totalGrams ?: ingredients.sumOf { it.second }
        if (weight <= 0) return emptyMap()
        val total = sum(ingredients.map { (per100, g) -> scale(per100, g) })
        return total.mapValues { (_, v) -> v * 100.0 / weight }
    }

    /** Values typed "per serving of [servingGrams] g" → per 100 g. */
    fun perServingToPer100g(perServing: Map<String, Double>, servingGrams: Double): Map<String, Double> =
        if (servingGrams <= 0) emptyMap() else perServing.mapValues { (_, v) -> v * 100.0 / servingGrams }

    /** Calories from macros (4/4/9), used when a food has macros but no energy value. */
    fun kcalFromMacros(protein: Double, carbs: Double, fat: Double) = protein * 4 + carbs * 4 + fat * 9

    /** Share of energy from protein/carbs/fat, each 0..1 (zeros if nothing). */
    fun macroSplit(totals: Map<String, Double>): Triple<Double, Double, Double> {
        val p = (totals[Nutrients.PROTEIN] ?: 0.0) * 4
        val c = (totals[Nutrients.CARBS] ?: 0.0) * 4
        val f = (totals[Nutrients.FAT] ?: 0.0) * 9
        val t = p + c + f
        return if (t <= 0) Triple(0.0, 0.0, 0.0) else Triple(p / t, c / t, f / t)
    }
}
