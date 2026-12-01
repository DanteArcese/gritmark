package dev.gritmark.core.health

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Length
import dev.gritmark.activity.data.Activity
import dev.gritmark.activity.data.ActivitySource
import dev.gritmark.activity.data.TrackPoint
import dev.gritmark.activity.track.ActivityType
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.units.Percentage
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
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.getWritePermission(WeightRecord::class),
        HealthPermission.PERMISSION_WRITE_EXERCISE_ROUTE,
        // Read: import runs/rides recorded by watches and other apps.
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class),
        // Body fat (opt-in: grant or deny it on the Health Connect screen).
        HealthPermission.getWritePermission(BodyFatRecord::class),
        HealthPermission.getReadPermission(BodyFatRecord::class),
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

    /** [version] must grow for Health Connect to replace an earlier copy (edits pass the edit time). */
    suspend fun writeStrengthWorkout(w: Workout, version: Long = w.endedAt ?: 0) {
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
                        metadata = Metadata.manualEntry(clientRecordId = "workout-${w.id}", clientRecordVersion = maxOf(version, end)),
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

    /** Writes a finished run/ride as an exercise session with its route, plus a distance record. */
    /** [version] must grow for Health Connect to replace an earlier copy (edits pass the edit time). */
    suspend fun writeActivity(a: Activity, points: List<TrackPoint>, version: Long = a.endedAt ?: 0) {
        val end = a.endedAt ?: return
        if (!can(HealthPermission.getWritePermission(ExerciseSessionRecord::class))) return
        guarded("write activity") { c ->
            val zone = ZoneId.systemDefault().rules
            val start = Instant.ofEpochMilli(a.startedAt)
            val stop = Instant.ofEpochMilli(maxOf(end, a.startedAt + 1000))
            val withRoute = can(HealthPermission.PERMISSION_WRITE_EXERCISE_ROUTE) && points.size >= 2
            val route = if (withRoute) ExerciseRoute(
                points.filter { it.timestamp in a.startedAt..end }.map {
                    ExerciseRoute.Location(
                        time = Instant.ofEpochMilli(it.timestamp), latitude = it.lat, longitude = it.lon,
                        horizontalAccuracy = Length.meters(it.accuracyMeters), verticalAccuracy = null,
                        altitude = it.altitudeMeters?.let(Length::meters),
                    )
                }
            ) else null
            val records = mutableListOf<androidx.health.connect.client.records.Record>(
                ExerciseSessionRecord(
                    startTime = start, startZoneOffset = zone.getOffset(start),
                    endTime = stop, endZoneOffset = zone.getOffset(stop),
                    metadata = if (a.source == dev.gritmark.activity.data.ActivitySource.MANUAL) Metadata.manualEntry("activity-${a.id}", maxOf(version, end))
                        else Metadata.activelyRecorded(PHONE, "activity-${a.id}", maxOf(version, end)),
                    exerciseType = exerciseType(a.type, a.indoor),
                    title = a.title, notes = a.notes.ifBlank { null },
                    exerciseRoute = route,
                )
            )
            if (a.distanceMeters > 0 && can(HealthPermission.getWritePermission(DistanceRecord::class))) {
                records += DistanceRecord(
                    startTime = start, startZoneOffset = zone.getOffset(start),
                    endTime = stop, endZoneOffset = zone.getOffset(stop),
                    distance = Length.meters(a.distanceMeters),
                    metadata = if (a.source == dev.gritmark.activity.data.ActivitySource.MANUAL) Metadata.manualEntry("activity-distance-${a.id}", maxOf(version, end))
                        else Metadata.activelyRecorded(PHONE, "activity-distance-${a.id}", maxOf(version, end)),
                )
            }
            c.insertRecords(records)
        }
    }

    suspend fun deleteActivity(id: Long) {
        deleteByClientId(ExerciseSessionRecord::class, "activity-$id")
        deleteByClientId(DistanceRecord::class, "activity-distance-$id")
    }

    /** Sessions of supported types written by other apps in the last [days] days. */
    suspend fun readActivities(days: Long): List<Activity> {
        if (!can(HealthPermission.getReadPermission(ExerciseSessionRecord::class))) return emptyList()
        val c = client() ?: return emptyList()
        return try {
            val now = Instant.now()
            val range = TimeRangeFilter.between(now.minus(java.time.Duration.ofDays(days)), now)
            val sessions = c.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, range)).records
                .filter { it.metadata.dataOrigin.packageName != context.packageName }
            val canDistance = can(HealthPermission.getReadPermission(DistanceRecord::class))
            sessions.mapNotNull { s ->
                val type = activityType(s.exerciseType) ?: return@mapNotNull null
                val dist = if (canDistance) c.readRecords(
                    ReadRecordsRequest(DistanceRecord::class, TimeRangeFilter.between(s.startTime, s.endTime), dataOriginFilter = setOf(s.metadata.dataOrigin))
                ).records.sumOf { it.distance.inMeters } else 0.0
                val secs = java.time.Duration.between(s.startTime, s.endTime).seconds
                Activity(
                    type = type, startedAt = s.startTime.toEpochMilli(), endedAt = s.endTime.toEpochMilli(),
                    movingSeconds = secs, distanceMeters = dist, avgSpeedMps = if (secs > 0) dist / secs else 0.0,
                    title = s.title ?: "${type.title} (imported)", notes = s.notes.orEmpty(),
                    source = ActivitySource.HEALTH_CONNECT, healthConnectId = s.metadata.id,
                )
            }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) Log.w("HealthConnect", "read failed: ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    private fun exerciseType(t: ActivityType, indoor: Boolean = false) = when (t) {
        ActivityType.RUN -> if (indoor) ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL else ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
        ActivityType.RIDE -> if (indoor) ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY else ExerciseSessionRecord.EXERCISE_TYPE_BIKING
        ActivityType.WALK -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
        ActivityType.HIKE -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
    }

    private fun activityType(t: Int) = when (t) {
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> ActivityType.RUN
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> ActivityType.RIDE
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> ActivityType.WALK
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> ActivityType.HIKE
        else -> null
    }

    suspend fun writeWeight(id: Long, at: Long, kg: Double) {
        if (!can(HealthPermission.getWritePermission(WeightRecord::class))) return
        guarded("write weight") { c ->
            val t = Instant.ofEpochMilli(at)
            c.insertRecords(listOf(WeightRecord(time = t, zoneOffset = ZoneId.systemDefault().rules.getOffset(t), weight = Mass.kilograms(kg), metadata = Metadata.manualEntry("weight-$id", at))))
        }
    }

    suspend fun deleteWeight(id: Long) = deleteByClientId(WeightRecord::class, "weight-$id")

    /** Same clientRecordId per measurement, so editing it updates the record instead of adding one. */
    suspend fun writeBodyFat(id: Long, at: Long, pct: Double) {
        if (!can(HealthPermission.getWritePermission(BodyFatRecord::class))) return
        guarded("body fat") { c ->
            val t = Instant.ofEpochMilli(at)
            c.insertRecords(listOf(BodyFatRecord(time = t, zoneOffset = ZoneId.systemDefault().rules.getOffset(t), percentage = Percentage(pct), metadata = Metadata.manualEntry("bodyfat-$id", System.currentTimeMillis()))))
        }
    }

    suspend fun deleteBodyFat(id: Long) = deleteByClientId(BodyFatRecord::class, "bodyfat-$id")

    /** Body-fat readings from other apps (scales, watches), as measurements. */
    suspend fun readBodyFat(days: Long): List<dev.gritmark.core.body.BodyMeasurement> {
        if (!can(HealthPermission.getReadPermission(BodyFatRecord::class))) return emptyList()
        val c = client() ?: return emptyList()
        return try {
            val now = Instant.now()
            c.readRecords(ReadRecordsRequest(BodyFatRecord::class, TimeRangeFilter.between(now.minus(java.time.Duration.ofDays(days)), now))).records
                .filter { it.metadata.dataOrigin.packageName != context.packageName }
                .map { dev.gritmark.core.body.BodyMeasurement(timestamp = it.time.toEpochMilli(), bodyFatPct = it.percentage.value, healthConnectId = it.metadata.id) }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) Log.w("HealthConnect", "read failed: ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    suspend fun deleteStrengthWorkout(workoutId: Long) = deleteByClientId(ExerciseSessionRecord::class, "workout-$workoutId")

    private suspend fun deleteByClientId(type: kotlin.reflect.KClass<out androidx.health.connect.client.records.Record>, clientId: String) {
        if (!can(HealthPermission.getWritePermission(type))) return
        guarded("delete") { c -> c.deleteRecords(type, emptyList(), listOf(clientId)) }
    }

    private companion object {
        val PHONE = Device(type = Device.TYPE_PHONE)
        val DEFAULT_MEAL_HOUR = mapOf(Meal.BREAKFAST to 8, Meal.LUNCH to 12, Meal.DINNER to 18, Meal.SNACK to 15)
    }
}
