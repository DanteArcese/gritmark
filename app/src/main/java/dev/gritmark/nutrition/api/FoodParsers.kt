package dev.gritmark.nutrition.api

import dev.gritmark.nutrition.data.FoodSource
import dev.gritmark.nutrition.data.NutrientDef
import dev.gritmark.nutrition.data.NutrientUnit
import dev.gritmark.nutrition.data.NutritionMath
import dev.gritmark.nutrition.data.Nutrients
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

/** A food from an online database, normalised to per-100 g nutrients in Gritmark units. */
data class RemoteFood(
    val source: String,
    val sourceId: String,
    val name: String,
    val brand: String?,
    val barcode: String?,
    val per100g: Map<String, Double>,
    /** label → grams; the first one is the default serving. */
    val servings: List<Pair<String, Double>>,
)

/** Parses USDA FoodData Central and Open Food Facts JSON. Tolerant of missing fields. */
object FoodParsers {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // ---- USDA FoodData Central ----

    fun usdaSearch(body: String): List<RemoteFood> {
        val foods = json.parseToJsonElement(body).obj()?.get("foods")?.arr() ?: return emptyList()
        return foods.mapNotNull { f ->
            val o = f.obj() ?: return@mapNotNull null
            val raw = o["foodNutrients"]?.arr().orEmpty().mapNotNull { n ->
                val no = n.obj() ?: return@mapNotNull null
                UsdaNutrient(no.str("nutrientNumber") ?: return@mapNotNull null, no.str("unitName") ?: "", no.num("value") ?: return@mapNotNull null)
            }
            usdaFood(o, raw, emptyList())
        }
    }

    fun usdaDetail(body: String): RemoteFood? {
        val o = json.parseToJsonElement(body).obj() ?: return null
        val raw = o["foodNutrients"]?.arr().orEmpty().mapNotNull { n ->
            val no = n.obj() ?: return@mapNotNull null
            val nut = no["nutrient"]?.obj() ?: return@mapNotNull null
            UsdaNutrient(nut.str("number") ?: return@mapNotNull null, nut.str("unitName") ?: "", no.num("amount") ?: return@mapNotNull null)
        }
        val portions = o["foodPortions"]?.arr().orEmpty().mapNotNull { p ->
            val po = p.obj() ?: return@mapNotNull null
            val grams = po.num("gramWeight")?.takeIf { it > 0 } ?: return@mapNotNull null
            val unit = po["measureUnit"]?.obj()?.str("name")?.takeIf { it != "undetermined" && it != "RACC" }
            if (po["measureUnit"]?.obj()?.str("name") == "RACC") return@mapNotNull null
            val amount = po.num("amount") ?: 1.0
            val desc = po.str("portionDescription")?.takeIf { it.isNotBlank() && it != "Quantity not specified" }
            val label = desc ?: listOfNotNull(fmtQty(amount), unit, po.str("modifier")?.takeIf { it.isNotBlank() }).joinToString(" ")
            label to grams
        }
        return usdaFood(o, raw, portions)
    }

    private data class UsdaNutrient(val number: String, val unit: String, val amount: Double)

    private fun usdaFood(o: JsonObject, raw: List<UsdaNutrient>, portions: List<Pair<String, Double>>): RemoteFood? {
        val id = o.str("fdcId") ?: return null
        val byNumber = raw.groupBy { it.number }
        val per100 = HashMap<String, Double>()
        Nutrients.ALL.forEach { def ->
            for (num in def.usda) {
                val hit = byNumber[num]?.firstNotNullOfOrNull { Nutrients.convert(it.amount, it.unit, def) }
                if (hit != null) { per100[def.key] = hit; break }
            }
        }
        // Vitamin D sometimes only comes in IU (40 IU = 1 µg).
        if ("vit_d" !in per100) byNumber["324"]?.firstOrNull { it.unit.equals("IU", true) }?.let { per100["vit_d"] = it.amount / 40.0 }
        fillEnergy(per100)

        val servings = mutableListOf<Pair<String, Double>>()
        val ss = o.num("servingSize"); val ssu = o.str("servingSizeUnit")?.lowercase()
        if (ss != null && ss > 0 && (ssu == "g" || ssu == "ml" || ssu == "grm" || ssu == "mlt")) {
            val household = o.str("householdServingFullText")?.takeIf { it.isNotBlank() }?.let(::cleanHousehold)
            servings += (household ?: "1 serving") to ss
        }
        servings += portions
        val dataType = o.str("dataType")
        val name = o.str("description")?.let { if (dataType == "Branded") titleCase(it) else it } ?: return null
        val brand = (o.str("brandName") ?: o.str("brandOwner"))?.let(::titleCase)
        return RemoteFood(FoodSource.USDA, id, name, brand, o.str("gtinUpc"), per100, servings.distinctBy { it.first })
    }

    private fun cleanHousehold(s: String): String =
        s.lowercase(Locale.US).replace(Regex("\\bonz\\b"), "oz").replace(Regex("\\bgrm\\b"), "g").trim()

    // ---- Open Food Facts ----

    /** Returns null when the product isn't found. */
    fun offProduct(body: String): RemoteFood? {
        val root = json.parseToJsonElement(body).obj() ?: return null
        if (root.num("status")?.toInt() != 1) return null
        val p = root["product"]?.obj() ?: return null
        val code = p.str("code") ?: root.str("code") ?: return null
        val n = p["nutriments"]?.obj() ?: JsonObject(emptyMap())
        val per100 = HashMap<String, Double>()
        Nutrients.ALL.forEach { def ->
            val key = def.off ?: return@forEach
            val v = n.num("${key}_100g") ?: return@forEach
            // OFF normalises *_100g values to grams (energy-kcal in kcal).
            per100[def.key] = if (def.unit == NutrientUnit.KCAL) v else v / def.unit.grams
        }
        if (Nutrients.ENERGY !in per100) n.num("energy_100g")?.let { per100[Nutrients.ENERGY] = it / 4.184 }
        fillEnergy(per100)

        val name = (p.str("product_name")?.takeIf { it.isNotBlank() } ?: p.str("product_name_en")?.takeIf { it.isNotBlank() }) ?: return null
        val servings = mutableListOf<Pair<String, Double>>()
        val sq = p.num("serving_quantity"); val squ = p.str("serving_quantity_unit")?.lowercase() ?: "g"
        if (sq != null && sq > 0 && (squ == "g" || squ == "ml")) {
            servings += (p.str("serving_size")?.takeIf { it.isNotBlank() }?.let { "1 serving ($it)" } ?: "1 serving") to sq
        }
        val brand = p.str("brands")?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
        return RemoteFood(FoodSource.OFF, code, name, brand, code, per100, servings)
    }

    // ---- helpers ----

    private fun fillEnergy(per100: MutableMap<String, Double>) {
        if (Nutrients.ENERGY in per100) return
        val p = per100[Nutrients.PROTEIN]; val c = per100[Nutrients.CARBS]; val f = per100[Nutrients.FAT]
        if (p != null || c != null || f != null) per100[Nutrients.ENERGY] = NutritionMath.kcalFromMacros(p ?: 0.0, c ?: 0.0, f ?: 0.0)
    }

    fun titleCase(s: String): String =
        if (s.any { it.isLowerCase() }) s
        else s.lowercase(Locale.US).split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.US) } }

    private fun fmtQty(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()

    private fun JsonElement.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement.arr(): JsonArray? = this as? JsonArray
    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonObject.num(k: String): Double? = str(k)?.replace(',', '.')?.toDoubleOrNull()
}

fun NutrientDef.format(v: Double): String = when {
    unit == NutrientUnit.KCAL || v >= 100 -> v.toInt().toString()
    v >= 10 -> String.format(Locale.US, "%.1f", v).removeSuffix(".0")
    else -> String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
}
