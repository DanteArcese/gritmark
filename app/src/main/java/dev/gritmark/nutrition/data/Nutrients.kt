package dev.gritmark.nutrition.data

enum class NutrientUnit(val label: String, /** grams per one unit */ val grams: Double) {
    KCAL("kcal", 0.0), G("g", 1.0), MG("mg", 1e-3), UG("µg", 1e-6);
}

enum class NutrientGroup(val title: String) { GENERAL("General"), CARBS("Carbohydrates"), LIPIDS("Lipids"), MINERALS("Minerals"), VITAMINS("Vitamins"), OTHER("Other") }

/**
 * A tracked nutrient. [usda] lists FoodData Central nutrient numbers in priority order;
 * [off] is the Open Food Facts nutriment key. [dv] is the FDA Daily Value (adults), used as the
 * default target; [isLimit] means the target is a maximum rather than a minimum.
 */
data class NutrientDef(
    val key: String,
    val name: String,
    val unit: NutrientUnit,
    val group: NutrientGroup,
    val usda: List<String>,
    val off: String?,
    val dv: Double?,
    val isLimit: Boolean = false,
)

object Nutrients {
    const val ENERGY = "energy"
    const val PROTEIN = "protein"
    const val CARBS = "carbs"
    const val FAT = "fat"
    const val FIBER = "fiber"
    const val SUGARS = "sugars"
    const val SODIUM = "sodium"

    private fun n(key: String, name: String, unit: NutrientUnit, group: NutrientGroup, usda: List<String>, off: String?, dv: Double?, limit: Boolean = false) =
        NutrientDef(key, name, unit, group, usda, off, dv, limit)

    val ALL: List<NutrientDef> = listOf(
        n(ENERGY, "Energy", NutrientUnit.KCAL, NutrientGroup.GENERAL, listOf("208", "958", "957"), "energy-kcal", 2000.0),
        n(PROTEIN, "Protein", NutrientUnit.G, NutrientGroup.GENERAL, listOf("203"), "proteins", 50.0),
        n(CARBS, "Carbs", NutrientUnit.G, NutrientGroup.CARBS, listOf("205"), "carbohydrates", 275.0),
        n(FIBER, "Fiber", NutrientUnit.G, NutrientGroup.CARBS, listOf("291"), "fiber", 28.0),
        n(SUGARS, "Sugars", NutrientUnit.G, NutrientGroup.CARBS, listOf("269"), "sugars", null),
        n("added_sugars", "Added sugars", NutrientUnit.G, NutrientGroup.CARBS, listOf("539"), "added-sugars", 50.0, true),
        n(FAT, "Fat", NutrientUnit.G, NutrientGroup.LIPIDS, listOf("204"), "fat", 78.0),
        n("sat_fat", "Saturated fat", NutrientUnit.G, NutrientGroup.LIPIDS, listOf("606"), "saturated-fat", 20.0, true),
        n("mono_fat", "Monounsaturated fat", NutrientUnit.G, NutrientGroup.LIPIDS, listOf("645"), "monounsaturated-fat", null),
        n("poly_fat", "Polyunsaturated fat", NutrientUnit.G, NutrientGroup.LIPIDS, listOf("646"), "polyunsaturated-fat", null),
        n("trans_fat", "Trans fat", NutrientUnit.G, NutrientGroup.LIPIDS, listOf("605"), "trans-fat", null),
        n("cholesterol", "Cholesterol", NutrientUnit.MG, NutrientGroup.LIPIDS, listOf("601"), "cholesterol", 300.0, true),
        n(SODIUM, "Sodium", NutrientUnit.MG, NutrientGroup.MINERALS, listOf("307"), "sodium", 2300.0, true),
        n("potassium", "Potassium", NutrientUnit.MG, NutrientGroup.MINERALS, listOf("306"), "potassium", 4700.0),
        n("calcium", "Calcium", NutrientUnit.MG, NutrientGroup.MINERALS, listOf("301"), "calcium", 1300.0),
        n("iron", "Iron", NutrientUnit.MG, NutrientGroup.MINERALS, listOf("303"), "iron", 18.0),
        n("magnesium", "Magnesium", NutrientUnit.MG, NutrientGroup.MINERALS, listOf("304"), "magnesium", 420.0),
        n("phosphorus", "Phosphorus", NutrientUnit.MG, NutrientGroup.MINERALS, listOf("305"), "phosphorus", 1250.0),
        n("zinc", "Zinc", NutrientUnit.MG, NutrientGroup.MINERALS, listOf("309"), "zinc", 11.0),
        n("copper", "Copper", NutrientUnit.MG, NutrientGroup.MINERALS, listOf("312"), "copper", 0.9),
        n("manganese", "Manganese", NutrientUnit.MG, NutrientGroup.MINERALS, listOf("315"), "manganese", 2.3),
        n("selenium", "Selenium", NutrientUnit.UG, NutrientGroup.MINERALS, listOf("317"), "selenium", 55.0),
        n("vit_a", "Vitamin A (RAE)", NutrientUnit.UG, NutrientGroup.VITAMINS, listOf("320"), "vitamin-a", 900.0),
        n("vit_c", "Vitamin C", NutrientUnit.MG, NutrientGroup.VITAMINS, listOf("401"), "vitamin-c", 90.0),
        n("vit_d", "Vitamin D", NutrientUnit.UG, NutrientGroup.VITAMINS, listOf("328"), "vitamin-d", 20.0),
        n("vit_e", "Vitamin E", NutrientUnit.MG, NutrientGroup.VITAMINS, listOf("323"), "vitamin-e", 15.0),
        n("vit_k", "Vitamin K", NutrientUnit.UG, NutrientGroup.VITAMINS, listOf("430"), "vitamin-k", 120.0),
        n("thiamin", "Thiamin (B1)", NutrientUnit.MG, NutrientGroup.VITAMINS, listOf("404"), "vitamin-b1", 1.2),
        n("riboflavin", "Riboflavin (B2)", NutrientUnit.MG, NutrientGroup.VITAMINS, listOf("405"), "vitamin-b2", 1.3),
        n("niacin", "Niacin (B3)", NutrientUnit.MG, NutrientGroup.VITAMINS, listOf("406"), "vitamin-pp", 16.0),
        n("pantothenic", "Pantothenic acid (B5)", NutrientUnit.MG, NutrientGroup.VITAMINS, listOf("410"), "pantothenic-acid", 5.0),
        n("vit_b6", "Vitamin B6", NutrientUnit.MG, NutrientGroup.VITAMINS, listOf("415"), "vitamin-b6", 1.7),
        n("folate", "Folate (DFE)", NutrientUnit.UG, NutrientGroup.VITAMINS, listOf("435", "417"), "folates", 400.0),
        n("vit_b12", "Vitamin B12", NutrientUnit.UG, NutrientGroup.VITAMINS, listOf("418"), "vitamin-b12", 2.4),
        n("choline", "Choline", NutrientUnit.MG, NutrientGroup.VITAMINS, listOf("421"), "choline", 550.0),
        n("water", "Water", NutrientUnit.G, NutrientGroup.OTHER, listOf("255"), "water", null),
        n("caffeine", "Caffeine", NutrientUnit.MG, NutrientGroup.OTHER, listOf("262"), "caffeine", 400.0, true),
        n("alcohol", "Alcohol", NutrientUnit.G, NutrientGroup.OTHER, listOf("221"), "alcohol", null),
    )

    val byKey: Map<String, NutrientDef> = ALL.associateBy { it.key }
    val MACROS = listOf(PROTEIN, CARBS, FAT)

    /** Converts an amount in [fromUnit] (as USDA spells it: G, MG, UG, µg, KCAL, kJ...) to [def]'s unit, or null. */
    fun convert(amount: Double, fromUnit: String, def: NutrientDef): Double? {
        val u = fromUnit.trim().lowercase()
        if (def.unit == NutrientUnit.KCAL) return when (u) { "kcal" -> amount; "kj" -> amount / 4.184; else -> null }
        val grams = when (u) {
            "g" -> amount
            "mg" -> amount * 1e-3
            "ug", "µg", "μg", "mcg" -> amount * 1e-6
            else -> return null
        }
        return grams / def.unit.grams
    }
}
