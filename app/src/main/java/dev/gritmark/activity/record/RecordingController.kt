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
    val workout: WorkoutLive? = null,
    /** Indoor / treadmill: a timer without GPS; distance is entered at the end. */
    val indoor: Boolean = false,
    /** Auto-finish countdown (#35): seconds until the run is saved, or null. */
    val autoFinishIn: Int? = null,
) {
    /** Distance left on the planned route from the current position, or null without a plan. */
    val remainingMeters: Double? get() {
        if (planned.size < 2) return null
        val here = route.lastOrNull { it != null } ?: return dev.gritmark.activity.track.RoutePlan.distance(planned)
        return dev.gritmark.activity.track.RoutePlan.remaining(planned, here.first, here.second)
    }
}

/** Where a structured workout stands right now. */
data class WorkoutLive(
    val name: String,
    val steps: List<dev.gritmark.activity.workout.FlatStep>,
    val progress: dev.gritmark.activity.workout.StepProgress,
    /** Distance and moving time so far in the current step. */
    val stepMeters: Double,
    val stepSeconds: Double,
    /** Pace plan (#26) and where you stand against it (null indoors: no live distance). */
    val plan: dev.gritmark.activity.workout.PacePlan? = null,
    val planStatus: dev.gritmark.activity.workout.PlanStatus? = null,
    /** Finish and save when the last step ends (#35). */
    val autoFinish: Boolean = false,
    /** Distance (m) and moving time (s) where the last step ended, once it has. */
    val endMark: Pair<Double, Double>? = null,
) {
    val current get() = steps.getOrNull(progress.index)
    val next get() = steps.getOrNull(progress.index + 1)
    val stepSecPerKm: Double? get() = if (stepMeters > 20) stepSeconds / (stepMeters / 1000) else null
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
    private var workoutName: String? = null
    private var plan: dev.gritmark.activity.workout.PacePlan? = null
    private var steps: List<dev.gritmark.activity.workout.FlatStep> = emptyList()
    private val skips = mutableListOf<Double>()
    private var indoor = false
    private var indoorMs = 0L
    private var ticker: kotlinx.coroutines.Job? = null
    private var autoFinish = false
    /** Auto-finish (#35): when the countdown started, whether it was cancelled, and its job. */
    private var countdownStart: Long? = null
    private var countdownCancelled = false
    private var countdown: kotlinx.coroutines.Job? = null
    /** The activity saved by auto-finish, for the recording screen to open (consumed by it). */
    val autoFinished = MutableStateFlow<Long?>(null)
    /** True while the recording in progress is indoors (the service then skips GPS). */
    val isIndoor: Boolean get() = indoor

    private val _stats = MutableStateFlow<LiveStats?>(null)
    val stats: StateFlow<LiveStats?> = _stats

    /** [workout] should already have zone paces resolved (RunWorkoutRepository.prepare). */
    suspend fun start(
        type: ActivityType, plannedRouteId: Long? = null, now: Long = System.currentTimeMillis(),
        workout: dev.gritmark.activity.workout.RunWorkoutDef? = null,
        indoor: Boolean = false,
    ): Long = lock.withLock {
        activity?.let { return@withLock it.id }
        autoFinished.value = null
        val def = if (indoor) workout?.let(dev.gritmark.activity.workout.StepEngine::forIndoor) else workout
        val id = repo.create(type, now, if (indoor) null else plannedRouteId, def, indoor)
        this.indoor = indoor; indoorMs = 0
        loadPlan(plannedRouteId)
        activity = repo.get(id)
        loadWorkout(activity!!)
        acc = TrackAccumulator(type, autoPause = activity!!.autoPause)
        status = RecordingStatus.RECORDING
        route.clear(); lastAccuracy = null
        publish()
        if (indoor) startTicker()
        startService()
        id
    }

    /** Indoors, moving time is a plain clock that runs while recording; saved every second. */
    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            var last = System.currentTimeMillis()
            while (true) {
                kotlinx.coroutines.delay(1000)
                lock.withLock {
                    val a = activity ?: return@launch
                    val now = System.currentTimeMillis()
                    if (status == RecordingStatus.RECORDING) indoorMs += (now - last).coerceIn(0, 5000)
                    last = now
                    repo.setMovingSeconds(a.id, indoorMs / 1000) // survives the app being killed
                    publish()
                }
            }
        }
    }

    /** After process death: rebuild from the database, paused, so the user can resume or finish. */
    suspend fun restore(): Boolean = lock.withLock {
        if (activity != null) return@withLock true
        val a = repo.recording() ?: return@withLock false
        val pts = repo.points(a.id)
        activity = a
        indoor = a.indoor; indoorMs = a.movingSeconds * 1000
        if (indoor) startTicker()
        loadPlan(a.plannedRouteId)
        loadWorkout(a)
        acc = TrackAccumulator.replay(a.type, pts.map { it.sample() to it.segment }, a.autoPause).also { it.pause() }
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

    /**
     * Saves the activity. Returns its id, or null if too little was recorded (then it's deleted).
     * Indoors, [distanceMeters] (from the treadmill) and [elevationMeters] are recorded with it.
     */
    suspend fun finish(distanceMeters: Double = 0.0, elevationMeters: Double = 0.0): Long? = finish(distanceMeters, elevationMeters, null)

    /** [end] = (meters, moving seconds) to cut the activity at (auto-finish), or null for now. */
    private suspend fun finish(distanceMeters: Double, elevationMeters: Double, end: Pair<Double, Double>?): Long? {
        val (id, wasIndoor) = lock.withLock {
            val a = activity ?: return null
            if (indoor) repo.setMovingSeconds(a.id, end?.second?.toLong() ?: (indoorMs / 1000))
            val r = a.id to indoor
            reset(); r
        }
        stopService()
        return if (wasIndoor) repo.finishIndoor(id, distanceMeters, elevationMeters)?.id
        else repo.finish(id, endMovingSeconds = end?.second)?.id
    }

    /** Auto-finish (#35): tap to cancel the countdown and keep recording. */
    fun keepRecording() = scope.launch {
        lock.withLock { countdownCancelled = true; countdownStart = null; countdown?.cancel(); countdown = null; publish() }
    }

    /** Starts the countdown once the last step has ended (called from [publish]). */
    private fun maybeStartCountdown(w: WorkoutLive?) {
        if (w == null || !w.autoFinish || !w.progress.done || countdownCancelled || countdownStart != null) return
        if (status != RecordingStatus.RECORDING) return
        val end = w.endMark ?: return
        countdownStart = System.currentTimeMillis()
        val estimate = if (indoor) indoorEstimate() else 0.0
        countdown = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(1000)
                val left = lock.withLock {
                    if (countdownStart == null) return@launch
                    publish()
                    dev.gritmark.activity.workout.AutoFinish.secondsLeft(countdownStart!!, System.currentTimeMillis())
                }
                if (left <= 0) break
            }
            countdown = null
            val id = finish(estimate, 0.0, end)
            autoFinished.value = id
        }
    }

    private fun indoorEstimate(): Double {
        val results = dev.gritmark.activity.workout.StepEngine.results(steps, listOf(0.0, 0.0), listOf(0.0, indoorMs / 1000.0), skips)
        return dev.gritmark.activity.workout.AutoFinish.indoorDistance(steps, results) ?: 0.0
    }

    suspend fun discard() {
        val id = lock.withLock { val a = activity ?: return; reset(); a.id }
        stopService()
        repo.discard(id)
    }

    /** Ends the current workout step now and moves to the next one. */
    fun skipStep() = scope.launch {
        lock.withLock {
            val a = activity ?: return@withLock
            val t = acc ?: return@withLock
            if (steps.isEmpty()) return@withLock
            skips += (if (indoor) indoorMs else t.movingMs) / 1000.0
            repo.setSkips(a.id, skips)
            publish()
        }
    }

    private fun loadWorkout(a: Activity) {
        val def = a.workoutJson?.let(dev.gritmark.activity.workout.RunWorkoutCodec::decode)
        workoutName = def?.name
        plan = def?.plan
        autoFinish = def?.autoFinish == true
        countdownStart = null; countdownCancelled = false; countdown?.cancel(); countdown = null
        steps = def?.let(dev.gritmark.activity.workout.StepEngine::flatten).orEmpty()
        skips.clear(); skips += dev.gritmark.activity.workout.RunWorkoutCodec.skips(a.workoutSkips)
    }

    private suspend fun loadPlan(id: Long?) {
        val r = id?.let { repo.route(it) }
        planned = r?.let { dev.gritmark.activity.track.RoutePlan.decode(it.points) }.orEmpty()
        plannedName = r?.name
    }

    private fun reset() {
        activity = null; acc = null; route.clear(); planned = emptyList(); plannedName = null
        workoutName = null; plan = null; steps = emptyList(); skips.clear(); _stats.value = null
        ticker?.cancel(); ticker = null; indoor = false; indoorMs = 0
        autoFinish = false; countdownStart = null; countdownCancelled = false
        countdown?.cancel(); countdown = null
    }

    private fun workoutLive(t: TrackAccumulator): WorkoutLive? {
        if (steps.isEmpty()) return null
        val m = ArrayList<Double>(t.points.size + 1); val s = ArrayList<Double>(t.points.size + 1)
        m += 0.0; s += 0.0
        if (indoor) { m += 0.0; s += indoorMs / 1000.0 }
        else t.points.forEach { m += it.distance; s += it.movingMs / 1000.0 }
        val p = dev.gritmark.activity.workout.StepEngine.progress(steps, m, s, skips)
        val moving = if (indoor) indoorMs / 1000.0 else t.movingMs / 1000.0
        val pp = plan
        val status = if (pp != null && !indoor) dev.gritmark.activity.workout.PacePlans.status(pp, t.distance, moving) else null
        val end = if (p.done) dev.gritmark.activity.workout.AutoFinish.endMark(steps, m, s, skips) else null
        return WorkoutLive(workoutName.orEmpty(), steps, p, t.distance - p.startMeters, moving - p.startSeconds, pp, status, autoFinish, end)
    }

    private fun publish() {
        val a = activity ?: return
        val t = acc ?: return
        _stats.value = LiveStats(
            activityId = a.id, type = a.type, status = status, startedAt = a.startedAt,
            movingSeconds = if (indoor) indoorMs / 1000 else t.movingMs / 1000, distanceMeters = t.distance,
            currentSpeedMps = if (status == RecordingStatus.RECORDING) t.currentSpeed() else 0.0,
            averageSpeedMps = t.averageSpeed(), elevationGainMeters = t.elevationGain,
            autoPaused = t.autoPaused && status == RecordingStatus.RECORDING,
            gpsAccuracy = lastAccuracy, route = route.toList(),
            planned = planned, plannedName = plannedName,
            workout = workoutLive(t).also { maybeStartCountdown(it) },
            indoor = indoor,
            autoFinishIn = countdownStart?.let { dev.gritmark.activity.workout.AutoFinish.secondsLeft(it, System.currentTimeMillis()) },
        )
    }

    private fun startService() =
        ContextCompat.startForegroundService(context, Intent(context, RecordingService::class.java))

    private fun stopService() {
        context.startService(Intent(context, RecordingService::class.java).setAction(RecordingService.ACTION_STOP))
    }
}
