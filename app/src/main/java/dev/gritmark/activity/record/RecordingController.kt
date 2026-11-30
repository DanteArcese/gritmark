package dev.gritmark.activity.record

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.gritmark.activity.data.Activity
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.data.TrackPoint
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.GpsSample
import dev.gritmark.activity.track.TrackAccumulator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

enum class RecordingStatus { RECORDING, PAUSED }

data class LiveStats(
    val activityId: Long,
    val type: ActivityType,
    val status: RecordingStatus,
    val startedAt: Long,
    val movingSeconds: Long,
    val distanceMeters: Double,
    val currentSpeedMps: Double,
    val averageSpeedMps: Double,
    val elevationGainMeters: Double,
    val autoPaused: Boolean,
    val gpsAccuracy: Double?,
    /** (lat, lon) per accepted point, segments separated by null. */
    val route: List<Pair<Double, Double>?>,
    /** The planned route being followed, if any. */
    val planned: List<Pair<Double, Double>> = emptyList(),
    val plannedName: String? = null,
) {
    /** Distance left on the planned route from the current position, or null without a plan. */
    val remainingMeters: Double? get() {
        if (planned.size < 2) return null
        val here = route.lastOrNull { it != null } ?: return dev.gritmark.activity.track.RoutePlan.distance(planned)
        return dev.gritmark.activity.track.RoutePlan.remaining(planned, here.first, here.second)
    }
}

/**
 * Owns the recording in progress. The foreground service feeds it GPS fixes; screens observe
 * [stats]. Every accepted fix is written to the database immediately, so a killed process can
 * be restored with [restore] by replaying the stored points.
 */
@Singleton
class RecordingController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: ActivityRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private var acc: TrackAccumulator? = null
    private var activity: Activity? = null
    private var status = RecordingStatus.RECORDING
    private var lastAccuracy: Double? = null
    private var planned: List<Pair<Double, Double>> = emptyList()
    private var plannedName: String? = null
    private val route = mutableListOf<Pair<Double, Double>?>()

    private val _stats = MutableStateFlow<LiveStats?>(null)
    val stats: StateFlow<LiveStats?> = _stats

    suspend fun start(type: ActivityType, plannedRouteId: Long? = null, now: Long = System.currentTimeMillis()): Long = lock.withLock {
        activity?.let { return@withLock it.id }
        val id = repo.create(type, now, plannedRouteId)
        loadPlan(plannedRouteId)
        activity = repo.get(id)
        acc = TrackAccumulator(type)
        status = RecordingStatus.RECORDING
        route.clear(); lastAccuracy = null
        publish()
        startService()
        id
    }

    /** After process death: rebuild from the database, paused, so the user can resume or finish. */
    suspend fun restore(): Boolean = lock.withLock {
        if (activity != null) return@withLock true
        val a = repo.recording() ?: return@withLock false
        val pts = repo.points(a.id)
        activity = a
        loadPlan(a.plannedRouteId)
        acc = TrackAccumulator.replay(a.type, pts.map { it.sample() to it.segment }).also { it.pause() }
        route.clear()
        var seg = pts.firstOrNull()?.segment
        pts.forEach { p -> if (p.segment != seg) { route += null; seg = p.segment }; route += p.lat to p.lon }
        status = RecordingStatus.PAUSED
        publish()
        true
    }

    /** Fixes are queued and handled by one consumer so they're processed strictly in order. */
    private val fixes = Channel<GpsSample>(Channel.UNLIMITED)

    init {
        scope.launch { for (s in fixes) handle(s) }
    }

    fun onLocation(s: GpsSample) { fixes.trySend(s) }

    private suspend fun handle(s: GpsSample) = lock.withLock {
        val a = activity ?: return@withLock
        val tracker = acc ?: return@withLock
        lastAccuracy = s.accuracy
        if (status != RecordingStatus.RECORDING) { publish(); return@withLock }
        val wasEmpty = tracker.points.isEmpty()
        val segBefore = tracker.points.lastOrNull()?.segment
        if (tracker.add(s)) {
            val seg = tracker.points.last().segment
            if (!wasEmpty && seg != segBefore) route += null
            route += s.lat to s.lon
            repo.addPoint(TrackPoint(activityId = a.id, timestamp = s.time, lat = s.lat, lon = s.lon, altitudeMeters = s.altitude, accuracyMeters = s.accuracy, speedMps = s.speed, segment = seg))
        }
        publish()
    }

    fun pause() = scope.launch {
        lock.withLock { acc?.pause(); status = RecordingStatus.PAUSED; publish() }
    }

    fun resume() = scope.launch {
        lock.withLock {
            if (activity == null) return@withLock
            status = RecordingStatus.RECORDING
            publish()
        }
        startService() // no-op if running; restarts it after a restore
    }

    /** Saves the activity. Returns its id, or null if too little was recorded (then it's deleted). */
    suspend fun finish(): Long? {
        val id = lock.withLock {
            val a = activity ?: return null
            reset(); a.id
        }
        stopService()
        return repo.finish(id)?.id
    }

    suspend fun discard() {
        val id = lock.withLock { val a = activity ?: return; reset(); a.id }
        stopService()
        repo.discard(id)
    }

    private suspend fun loadPlan(id: Long?) {
        val r = id?.let { repo.route(it) }
        planned = r?.let { dev.gritmark.activity.track.RoutePlan.decode(it.points) }.orEmpty()
        plannedName = r?.name
    }

    private fun reset() { activity = null; acc = null; route.clear(); planned = emptyList(); plannedName = null; _stats.value = null }

    private fun publish() {
        val a = activity ?: return
        val t = acc ?: return
        _stats.value = LiveStats(
            activityId = a.id, type = a.type, status = status, startedAt = a.startedAt,
            movingSeconds = t.movingMs / 1000, distanceMeters = t.distance,
            currentSpeedMps = if (status == RecordingStatus.RECORDING) t.currentSpeed() else 0.0,
            averageSpeedMps = t.averageSpeed(), elevationGainMeters = t.elevationGain,
            autoPaused = t.autoPaused && status == RecordingStatus.RECORDING,
            gpsAccuracy = lastAccuracy, route = route.toList(),
            planned = planned, plannedName = plannedName,
        )
    }

    private fun startService() =
        ContextCompat.startForegroundService(context, Intent(context, RecordingService::class.java))

    private fun stopService() {
        context.startService(Intent(context, RecordingService::class.java).setAction(RecordingService.ACTION_STOP))
    }
}
