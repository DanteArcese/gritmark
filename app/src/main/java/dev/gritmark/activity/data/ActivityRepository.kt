package dev.gritmark.activity.data

import androidx.room.withTransaction
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.BestEffortDistance
import dev.gritmark.activity.track.Gpx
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

    fun observeFinished() = dao.observeFinished()
    fun observeBetween(from: Long, to: Long) = dao.observeBetween(from, to)
    fun observe(id: Long): Flow<Activity?> = dao.observe(id)
    fun observeBestEfforts() = dao.observeBestEfforts()
    suspend fun get(id: Long) = dao.get(id)
    suspend fun points(id: Long) = dao.points(id)
    suspend fun recording() = dao.recording()
    suspend fun efforts(id: Long) = dao.efforts(id)

    suspend fun create(type: ActivityType, now: Long) = dao.insert(Activity(type = type, startedAt = now, title = defaultTitle(type, now)))
    suspend fun addPoint(p: TrackPoint) = dao.insertPoint(p)
    suspend fun update(a: Activity) = dao.update(a)

    /** Replays the stored track, saves final stats and best efforts, then syncs Health Connect. */
    suspend fun finish(id: Long, now: Long = System.currentTimeMillis()): Activity? {
        val a = dao.get(id) ?: return null
        val pts = dao.points(id)
        if (pts.size < 2) { dao.delete(a); return null }
        val acc = TrackAccumulator.replay(a.type, pts.map { it.sample() to it.segment })
        val done = a.copy(
            endedAt = maxOf(now, pts.last().timestamp),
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
