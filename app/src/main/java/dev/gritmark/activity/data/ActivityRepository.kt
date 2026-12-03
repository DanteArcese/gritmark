package dev.gritmark.activity.data

import androidx.room.withTransaction
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.BestEffortDistance
import dev.gritmark.activity.track.Gpx
import dev.gritmark.activity.track.GpxReader
import dev.gritmark.activity.track.RoutePlan
import kotlinx.coroutines.flow.first
import dev.gritmark.activity.track.SplitMath
import dev.gritmark.activity.track.TrackAccumulator
import dev.gritmark.activity.track.TrackSeries
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActivityRepository @Inject constructor(
    private val db: GritmarkDatabase,
    private val health: HealthConnectManager,
) {
    private val dao = db.activityDao()
    private val routes = db.plannedRouteDao()

    // Planned routes
    fun observeRoutes() = routes.observeAll()
    suspend fun route(id: Long) = routes.get(id)
    suspend fun saveRoute(id: Long, name: String, points: List<Pair<Double, Double>>, source: String = "DRAWN"): Long {
        val r = PlannedRoute(
            id = id, name = name.ifBlank { "Route" }, createdAt = System.currentTimeMillis(),
            distanceMeters = RoutePlan.distance(points), points = RoutePlan.encode(points), source = source,
        )
        return if (id > 0) { routes.update(r); id } else routes.insert(r)
    }
    suspend fun importGpxRoute(xml: String, fallbackName: String): Long? {
        val g = GpxReader.read(xml)
        if (g.points.size < 2) return null
        return saveRoute(0, g.name ?: fallbackName, RoutePlan.simplify(g.points), "GPX")
    }
    suspend fun deleteRoute(id: Long) { routes.get(id)?.let { routes.delete(it) } }

    /** Typical moving speed for this activity type from your history, else a sensible default. */
    suspend fun typicalSpeed(type: ActivityType): Double {
        val past = dao.observeFinished().first().filter { it.type == type && it.distanceMeters > 500 && it.movingSeconds > 0 }.take(10)
        return if (past.isNotEmpty()) past.sumOf { it.distanceMeters } / past.sumOf { it.movingSeconds } else when (type) {
            ActivityType.RUN -> 2.8; ActivityType.RIDE -> 5.5; ActivityType.WALK -> 1.35; ActivityType.HIKE -> 1.1
        }
    }

    fun observeFinished() = dao.observeFinished()
    suspend fun observeFinishedOnce() = dao.observeFinished().first()
    fun observeBetween(from: Long, to: Long) = dao.observeBetween(from, to)
    fun observe(id: Long): Flow<Activity?> = dao.observe(id)
    fun observeBestEfforts() = dao.observeBestEfforts()
    fun observeBestEffortsSince(since: Long) = dao.observeBestEffortsSince(since)
    fun observeEffortHistory(key: String) = dao.observeEffortHistory(key)
    suspend fun setRace(id: Long, race: Boolean) = dao.setRace(id, race)
    suspend fun get(id: Long) = dao.get(id)
    suspend fun points(id: Long) = dao.points(id)
    suspend fun recording() = dao.recording()
    suspend fun efforts(id: Long) = dao.efforts(id)

    suspend fun create(type: ActivityType, now: Long, plannedRouteId: Long? = null, workout: dev.gritmark.activity.workout.RunWorkoutDef? = null, indoor: Boolean = false) =
        dao.insert(Activity(
            type = type, startedAt = now, plannedRouteId = plannedRouteId, indoor = indoor,
            title = workout?.name ?: defaultTitle(type, now),
            workoutJson = workout?.let(dev.gritmark.activity.workout.RunWorkoutCodec::encode),
        ))
    suspend fun setSkips(id: Long, skips: List<Double>) = dao.setSkips(id, skips.joinToString(","))
    suspend fun setMovingSeconds(id: Long, s: Long) = dao.setMovingSeconds(id, s)

    /** Ends an indoor recording with the distance read off the treadmill (#11). */
    suspend fun finishIndoor(id: Long, distanceMeters: Double, elevationMeters: Double = 0.0, now: Long = System.currentTimeMillis()): Activity? {
        val a = dao.get(id) ?: return null
        if (a.movingSeconds <= 0) { dao.delete(a); return null }
        val done = a.copy(
            endedAt = now, distanceMeters = distanceMeters.coerceAtLeast(0.0), elevationGainMeters = elevationMeters.coerceAtLeast(0.0),
            avgSpeedMps = if (a.movingSeconds > 0) distanceMeters / a.movingSeconds else 0.0,
        )
        dao.update(done)
        health.writeActivity(done, emptyList(), version = now)
        return done
    }

    /**
     * Saves a typed-in (or edited untracked) activity (#11). Best efforts only come from GPS
     * tracks, except a race / time trial whose distance is within 1% of a standard one.
     */
    suspend fun saveManual(a: Activity, now: Long = System.currentTimeMillis()): Long {
        val fixed = a.copy(
            source = if (a.source == ActivitySource.GRITMARK && !a.indoor) ActivitySource.MANUAL else a.source,
            endedAt = a.startedAt + a.movingSeconds * 1000,
            avgSpeedMps = if (a.movingSeconds > 0) a.distanceMeters / a.movingSeconds else 0.0,
            title = a.title.ifBlank { defaultTitle(a.type, a.startedAt) },
        )
        val id = db.withTransaction {
            val id = if (fixed.id > 0) { dao.update(fixed); fixed.id } else dao.insert(fixed)
            dao.clearEfforts(id)
            manualEffort(fixed)?.let { (d, s) -> dao.insertEfforts(listOf(BestEffort(id, d.name, s))) }
            id
        }
        if (fixed.source != ActivitySource.HEALTH_CONNECT) health.writeActivity(fixed.copy(id = id), emptyList(), version = now)
        return id
    }

    /** Effort for a time trial over a standard distance (±1%), scaled to the exact distance. */
    fun manualEffort(a: Activity): Pair<BestEffortDistance, Double>? {
        if (!a.isRace || a.distanceMeters <= 0 || a.movingSeconds <= 0) return null
        val d = BestEffortDistance.entries.filter { a.type in it.forTypes }.firstOrNull { kotlin.math.abs(a.distanceMeters - it.meters) <= it.meters * 0.01 } ?: return null
        return d to a.movingSeconds * d.meters / a.distanceMeters
    }
    suspend fun addPoint(p: TrackPoint) = dao.insertPoint(p)
    suspend fun update(a: Activity) = dao.update(a)

    /** Replays the stored track, saves final stats and best efforts, then syncs Health Connect. */
    /**
     * Saves a GPS recording. With [endMovingSeconds] (auto-finish, #35) the track is cut at that
     * moving time, so time and distance end where the workout did, not when the phone was touched.
     */
    suspend fun finish(id: Long, now: Long = System.currentTimeMillis(), endMovingSeconds: Double? = null): Activity? {
        val a = dao.get(id) ?: return null
        var pts = dao.points(id)
        if (endMovingSeconds != null && pts.size >= 2) {
            val all = TrackAccumulator.replay(a.type, pts.map { it.sample() to it.segment }, a.autoPause)
            val keep = dev.gritmark.activity.workout.AutoFinish.lastPointIndex(all.points.map { it.movingMs }, endMovingSeconds)
            all.points.getOrNull(keep)?.let { last ->
                dao.deletePointsAfter(id, last.sample.time)
                pts = dao.points(id)
            }
        }
        if (pts.size < 2) { dao.delete(a); return null }
        val acc = TrackAccumulator.replay(a.type, pts.map { it.sample() to it.segment }, a.autoPause)
        val cut = endMovingSeconds != null
        val done = a.copy(
            endedAt = if (cut) pts.last().timestamp else maxOf(now, pts.last().timestamp),
            movingSeconds = acc.movingMs / 1000,
            distanceMeters = acc.distance,
            elevationGainMeters = acc.elevationGain,
            avgSpeedMps = acc.averageSpeed(),
            maxSpeedMps = acc.maxSpeed,
        )
        db.withTransaction {
            dao.update(done)
            dao.clearEfforts(id)
            dao.insertEfforts(bestEfforts(a.type, TrackSeries.of(acc.points)).map { (d, s) -> BestEffort(id, d.name, s) })
        }
        health.writeActivity(done, pts)
        return done
    }

    suspend fun discard(id: Long) { dao.get(id)?.let { dao.delete(it) } }

    suspend fun delete(id: Long) {
        val a = dao.get(id) ?: return
        dao.delete(a)
        if (a.source == ActivitySource.GRITMARK) health.deleteActivity(a.id)
    }

    suspend fun gpx(id: Long): String? {
        val a = dao.get(id) ?: return null
        return Gpx.write(a.title, a.type, dao.points(id).map { it.sample() to it.segment })
    }

    /** Imports runs/rides/walks/hikes other apps wrote to Health Connect. Returns how many are new. */
    suspend fun importFromHealthConnect(days: Long = 30): Int {
        val known = dao.healthConnectIds().toSet()
        val fresh = health.readActivities(days).filter { it.healthConnectId !in known }
        fresh.forEach { dao.insert(it) }
        return fresh.size
    }

    companion object {
        fun bestEfforts(type: ActivityType, s: TrackSeries): List<Pair<BestEffortDistance, Double>> =
            BestEffortDistance.entries.filter { type in it.forTypes }.mapNotNull { d -> SplitMath.bestEffort(s, d.meters)?.let { d to it } }

        fun defaultTitle(type: ActivityType, at: Long): String {
            val h = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).hour
            val part = when (h) { in 5..11 -> "Morning"; in 12..16 -> "Afternoon"; in 17..20 -> "Evening"; else -> "Night" }
            return "$part ${type.title.lowercase()}"
        }
    }
}
