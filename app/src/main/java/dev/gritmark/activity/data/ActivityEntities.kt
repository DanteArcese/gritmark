package dev.gritmark.activity.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.GpsSample
import kotlinx.coroutines.flow.Flow

object ActivitySource {
    const val GRITMARK = "GRITMARK"
    /** Imported from Health Connect (e.g. recorded by a watch); no track points. */
    const val HEALTH_CONNECT = "HEALTH_CONNECT"
    /** Typed in by hand (v12); no track points. */
    const val MANUAL = "MANUAL"
}

/** A run/ride/walk/hike. [endedAt] == null means it's being recorded right now. */
@Entity(tableName = "activities", indices = [Index("startedAt"), Index(value = ["healthConnectId"], unique = true)])
data class Activity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: ActivityType,
    val startedAt: Long,
    val endedAt: Long? = null,
    val movingSeconds: Long = 0,
    val distanceMeters: Double = 0.0,
    val elevationGainMeters: Double = 0.0,
    val avgSpeedMps: Double = 0.0,
    val maxSpeedMps: Double = 0.0,
    val title: String,
    val notes: String = "",
    val source: String = ActivitySource.GRITMARK,
    val healthConnectId: String? = null,
    /** The planned route followed, if one was chosen before starting (v5). */
    val plannedRouteId: Long? = null,
    /** Marked as a race or time trial (v8); highlighted on the goal chart. */
    @androidx.room.ColumnInfo(defaultValue = "0") val isRace: Boolean = false,
    /** Structured workout followed (v9): its steps as run, with zone paces resolved. */
    val workoutJson: String? = null,
    /** Moving-seconds marks where a step was skipped, comma-separated (v9). */
    val workoutSkips: String? = null,
    /** Treadmill / indoor (v12): timed without GPS, distance entered at the end. */
    @androidx.room.ColumnInfo(defaultValue = "0") val indoor: Boolean = false,
) {
    /** No GPS track: typed in, imported, or timed indoors. */
    val untracked: Boolean get() = indoor || source != ActivitySource.GRITMARK
    /** Auto-pause is off during structured workouts so timed recoveries keep counting. */
    val autoPause: Boolean get() = workoutJson == null
}

@Entity(
    tableName = "track_points",
    foreignKeys = [ForeignKey(Activity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("activityId")],
)
data class TrackPoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val activityId: Long,
    val timestamp: Long,
    val lat: Double,
    val lon: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Double,
    val speedMps: Double?,
    /** Increments on every resume; no distance is counted between segments. */
    val segment: Int,
) {
    fun sample() = GpsSample(timestamp, lat, lon, altitudeMeters, accuracyMeters, speedMps)
}

/** Fastest time over a standard distance within one activity, computed when it's saved. */
@Entity(
    tableName = "best_efforts",
    primaryKeys = ["activityId", "distanceKey"],
    foreignKeys = [ForeignKey(Activity::class, ["id"], ["activityId"], onDelete = ForeignKey.CASCADE)],
)
data class BestEffort(val activityId: Long, val distanceKey: String, val seconds: Double)

data class BestEffortRow(val distanceKey: String, val seconds: Double, val activityId: Long, val startedAt: Long, val title: String)

/** One activity's effort at a distance, for the goal chart. */
data class EffortPoint(val activityId: Long, val startedAt: Long, val seconds: Double, val isRace: Boolean, val title: String)

@Dao
interface ActivityDao {
    @Insert suspend fun insert(a: Activity): Long
    @Update suspend fun update(a: Activity)
    @Delete suspend fun delete(a: Activity)
    @Query("SELECT * FROM activities WHERE id = :id") suspend fun get(id: Long): Activity?
    @Query("SELECT * FROM activities WHERE id = :id") fun observe(id: Long): Flow<Activity?>
    @Query("SELECT * FROM activities WHERE endedAt IS NULL ORDER BY startedAt DESC LIMIT 1") suspend fun recording(): Activity?
    @Query("SELECT * FROM activities WHERE endedAt IS NOT NULL ORDER BY startedAt DESC") fun observeFinished(): Flow<List<Activity>>
    @Query("SELECT * FROM activities WHERE endedAt IS NOT NULL AND startedAt BETWEEN :from AND :to ORDER BY startedAt") fun observeBetween(from: Long, to: Long): Flow<List<Activity>>
    @Query("SELECT healthConnectId FROM activities WHERE healthConnectId IS NOT NULL") suspend fun healthConnectIds(): List<String>

    @Insert suspend fun insertPoint(p: TrackPoint)
    @Query("SELECT * FROM track_points WHERE activityId = :id ORDER BY timestamp") suspend fun points(id: Long): List<TrackPoint>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertEfforts(e: List<BestEffort>)
    @Query("DELETE FROM best_efforts WHERE activityId = :id") suspend fun clearEfforts(id: Long)
    @Query("DELETE FROM track_points WHERE activityId = :id AND timestamp > :after") suspend fun deletePointsAfter(id: Long, after: Long)
    @Query(
        """
        SELECT b.distanceKey, MIN(b.seconds) AS seconds, b.activityId, a.startedAt, a.title
        FROM best_efforts b JOIN activities a ON a.id = b.activityId
        GROUP BY b.distanceKey
        """
    )
    fun observeBestEfforts(): Flow<List<BestEffortRow>>
    @Query("SELECT * FROM best_efforts WHERE activityId = :id") suspend fun efforts(id: Long): List<BestEffort>
    @Query(
        """
        SELECT b.activityId, a.startedAt, b.seconds, a.isRace, a.title FROM best_efforts b
        JOIN activities a ON a.id = b.activityId WHERE b.distanceKey = :key ORDER BY a.startedAt
        """
    )
    fun observeEffortHistory(key: String): Flow<List<EffortPoint>>
    @Query("SELECT b.distanceKey, MIN(b.seconds) AS seconds, b.activityId, a.startedAt, a.title FROM best_efforts b JOIN activities a ON a.id = b.activityId WHERE a.startedAt >= :since GROUP BY b.distanceKey")
    fun observeBestEffortsSince(since: Long): Flow<List<BestEffortRow>>
    @Query("UPDATE activities SET isRace = :race WHERE id = :id") suspend fun setRace(id: Long, race: Boolean)
    @Query("UPDATE activities SET workoutSkips = :skips WHERE id = :id") suspend fun setSkips(id: Long, skips: String)
    @Query("UPDATE activities SET movingSeconds = :s WHERE id = :id") suspend fun setMovingSeconds(id: Long, s: Long)
}

/** A route planned before heading out (drawn on the map or imported from GPX). */
@Entity(tableName = "planned_routes")
data class PlannedRoute(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val distanceMeters: Double,
    /** "lat,lon;lat,lon;…" — see RoutePlan.encode. */
    val points: String,
    val source: String = "DRAWN", // DRAWN or GPX
)

@Dao
interface PlannedRouteDao {
    @Query("SELECT * FROM planned_routes ORDER BY createdAt DESC") fun observeAll(): Flow<List<PlannedRoute>>
    @Query("SELECT * FROM planned_routes WHERE id = :id") suspend fun get(id: Long): PlannedRoute?
    @Insert suspend fun insert(r: PlannedRoute): Long
    @Update suspend fun update(r: PlannedRoute)
    @Delete suspend fun delete(r: PlannedRoute)
}
