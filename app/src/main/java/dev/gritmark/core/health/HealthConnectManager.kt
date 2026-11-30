package dev.gritmark.core.health

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import dev.gritmark.nutrition.data.Meal
import dev.gritmark.nutrition.data.MealTotals
import dev.gritmark.nutrition.data.Nutrients
import java.time.LocalDate
import androidx.health.connect.client.records.metadata.Metadata
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.gritmark.BuildConfig
import dev.gritmark.workout.data.Workout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class HealthConnectStatus { AVAILABLE, NEEDS_UPDATE, UNAVAILABLE }

/**
 * Writes Gritmark data to Health Connect. Every write is best-effort: if Health Connect is
 * missing or permissions aren't granted, the call is a no-op and local data is unaffected.
 * Records use a stable clientRecordId so re-writing the same item updates it.
 */
@Singleton
class HealthConnectManager @Inject constructor(@ApplicationContext private val context: Context) {

    val permissions: Set<String> = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(NutritionRecord::class),
    )

    private val _granted = MutableStateFlow<Set<String>>(emptySet())
    val granted: StateFlow<Set<String>> = _granted

    fun status(): HealthConnectStatus = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> HealthConnectStatus.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectStatus.NEEDS_UPDATE
        else -> HealthConnectStatus.UNAVAILABLE
    }

    private fun client(): HealthConnectClient? =
        if (status() == HealthConnectStatus.AVAILABLE) HealthConnectClient.getOrCreate(context) else null

    suspend fun refreshGranted(): Set<String> {
        val g = runCatching { client()?.permissionController?.getGrantedPermissions() }.getOrNull() ?: emptySet()
        _granted.value = g
        return g
    }

    private suspend fun can(permission: String): Boolean {
        val g = _granted.value.ifEmpty { refreshGranted() }
        return permission in g
    }

    private suspend fun guarded(what: String, block: suspend (HealthConnectClient) -> Unit) {
        val c = client() ?: return
        try {
            block(c)
        } catch (e: Exception) {
            // Never log the record contents; only the failure type in debug builds.
            if (BuildConfig.DEBUG) Log.w("HealthConnect", "$what failed: ${e.javaClass.simpleName}")
        }
    }

    suspend fun writeStrengthWorkout(w: Workout) {
        val end = w.endedAt ?: return
        if (!can(HealthPermission.getWritePermission(ExerciseSessionRecord::class))) return
        guarded("write workout") { c ->
            val zone = ZoneId.systemDefault().rules
            val start = Instant.ofEpochMilli(w.startedAt)
            val stop = Instant.ofEpochMilli(maxOf(end, w.startedAt + 1000))
            c.insertRecords(
                listOf(
                    ExerciseSessionRecord(
                        startTime = start,
                        startZoneOffset = zone.getOffset(start),
                        endTime = stop,
                        endZoneOffset = zone.getOffset(stop),
                        metadata = Metadata.manualEntry(clientRecordId = "workout-${w.id}", clientRecordVersion = end),
                        exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
                        title = w.name,
                        notes = w.notes.ifBlank { null },
                    )
                )
            )
        }
    }

    /** One NutritionRecord per meal per day; empty meals are deleted. */
    suspend fun writeNutritionDay(date: LocalDate, meals: Map<Meal, MealTotals>) {
        if (!can(HealthPermission.getWritePermission(NutritionRecord::class))) return
        guarded("write nutrition") { c ->
            val zone = ZoneId.systemDefault()
            val version = System.currentTimeMillis()
            val toWrite = mutableListOf<NutritionRecord>()
            val toDelete = mutableListOf<String>()
            meals.forEach { (meal, m) ->
                val clientId = "nutrition-$date-${meal.name}"
                if (m.totals.isEmpty() || m.firstLoggedAt == null) { toDelete += clientId; return@forEach }
                val logged = Instant.ofEpochMilli(m.firstLoggedAt)
                val start = if (logged.atZone(zone).toLocalDate() == date) logged
                    else date.atTime(DEFAULT_MEAL_HOUR.getValue(meal), 0).atZone(zone).toInstant()
                val end = start.plusSeconds(60)
                toWrite += nutritionRecord(m.totals, meal, start, end, zone, Metadata.manualEntry(clientId, version))
            }
            if (toWrite.isNotEmpty()) c.insertRecords(toWrite)
            if (toDelete.isNotEmpty()) c.deleteRecords(NutritionRecord::class, emptyList(), toDelete)
        }
    }

    private fun nutritionRecord(t: Map<String, Double>, meal: Meal, start: Instant, end: Instant, zone: ZoneId, metadata: Metadata): NutritionRecord {
        fun g(k: String) = t[k]?.takeIf { it > 0 }?.let { Mass.grams(it) }
        fun mg(k: String) = t[k]?.takeIf { it > 0 }?.let { Mass.milligrams(it) }
        fun ug(k: String) = t[k]?.takeIf { it > 0 }?.let { Mass.micrograms(it) }
        return NutritionRecord(
            startTime = start, startZoneOffset = zone.rules.getOffset(start),
            endTime = end, endZoneOffset = zone.rules.getOffset(end),
            metadata = metadata,
            energy = t[Nutrients.ENERGY]?.takeIf { it > 0 }?.let { Energy.kilocalories(it) },
            protein = g(Nutrients.PROTEIN), totalCarbohydrate = g(Nutrients.CARBS), totalFat = g(Nutrients.FAT),
            dietaryFiber = g(Nutrients.FIBER), sugar = g(Nutrients.SUGARS),
            saturatedFat = g("sat_fat"), transFat = g("trans_fat"), monounsaturatedFat = g("mono_fat"), polyunsaturatedFat = g("poly_fat"),
            cholesterol = mg("cholesterol"), sodium = mg(Nutrients.SODIUM), potassium = mg("potassium"), calcium = mg("calcium"),
            iron = mg("iron"), magnesium = mg("magnesium"), phosphorus = mg("phosphorus"), zinc = mg("zinc"), copper = mg("copper"),
            manganese = mg("manganese"), selenium = ug("selenium"),
            vitaminA = ug("vit_a"), vitaminC = mg("vit_c"), vitaminD = ug("vit_d"), vitaminE = mg("vit_e"), vitaminK = ug("vit_k"),
            thiamin = mg("thiamin"), riboflavin = mg("riboflavin"), niacin = mg("niacin"), pantothenicAcid = mg("pantothenic"),
            vitaminB6 = mg("vit_b6"), folate = ug("folate"), vitaminB12 = ug("vit_b12"), caffeine = mg("caffeine"),
            name = meal.title,
            mealType = when (meal) {
                Meal.BREAKFAST -> MealType.MEAL_TYPE_BREAKFAST
                Meal.LUNCH -> MealType.MEAL_TYPE_LUNCH
                Meal.DINNER -> MealType.MEAL_TYPE_DINNER
                Meal.SNACK -> MealType.MEAL_TYPE_SNACK
            },
        )
    }

    suspend fun deleteStrengthWorkout(workoutId: Long) = deleteByClientId(ExerciseSessionRecord::class, "workout-$workoutId")

    private suspend fun deleteByClientId(type: kotlin.reflect.KClass<out androidx.health.connect.client.records.Record>, clientId: String) {
        if (!can(HealthPermission.getWritePermission(type))) return
        guarded("delete") { c -> c.deleteRecords(type, emptyList(), listOf(clientId)) }
    }

    private companion object {
        val DEFAULT_MEAL_HOUR = mapOf(Meal.BREAKFAST to 8, Meal.LUNCH to 12, Meal.DINNER to 18, Meal.SNACK to 15)
    }
}
