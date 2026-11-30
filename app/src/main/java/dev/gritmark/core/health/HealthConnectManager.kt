package dev.gritmark.core.health

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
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

    suspend fun deleteStrengthWorkout(workoutId: Long) = deleteByClientId(ExerciseSessionRecord::class, "workout-$workoutId")

    private suspend fun deleteByClientId(type: kotlin.reflect.KClass<out androidx.health.connect.client.records.Record>, clientId: String) {
        if (!can(HealthPermission.getWritePermission(type))) return
        guarded("delete") { c -> c.deleteRecords(type, emptyList(), listOf(clientId)) }
    }
}
