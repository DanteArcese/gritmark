package dev.gritmark.activity

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.record.RecordingController
import dev.gritmark.activity.record.RecordingStatus
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.BestEffortDistance
import dev.gritmark.activity.track.GpsSample
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ActivityRecordingTest {
    private lateinit var ctx: Context
    private lateinit var db: GritmarkDatabase
    private lateinit var repo: ActivityRepository
    private val mPerDegLat = 111_195.08

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        repo = ActivityRepository(db, HealthConnectManager(ctx))
    }

    @After fun tearDown() = db.close()

    private fun fix(i: Int, t0: Long, mps: Double, lat0: Double = 45.0) =
        GpsSample(t0 + i * 1000L, lat0 + i * mps / mPerDegLat, 7.0, 100.0, 5.0, mps)

    /** Feeds fixes and waits until the controller has stored them all. */
    private fun RecordingController.feed(fixes: List<GpsSample>) = runBlocking {
        fixes.forEach { onLocation(it) }
        try {
            withTimeout(10_000) { while ((stats.value?.route?.count { it != null } ?: 0) < expectedPoints) kotlinx.coroutines.delay(10) }
        } catch (e: Exception) {
            throw AssertionError("route=${stats.value?.route?.count { it != null }} stats=${stats.value?.copy(route = emptyList())}", e)
        }
    }
    private var expectedPoints = 0

    @Test fun recordFinishAndBestEfforts() = runBlocking {
        val rec = RecordingController(ctx, repo)
        val id = rec.start(ActivityType.RUN, now = 0)
        // 1.2 km at 4:00/km
        expectedPoints = 289
        rec.feed(List(289) { fix(it, 1000, 1000.0 / 240) })
        val live = rec.stats.value!!
        assertEquals(1200.0, live.distanceMeters, 15.0)
        assertEquals(RecordingStatus.RECORDING, live.status)

        val saved = rec.finish()
        assertEquals(id, saved)
        assertNull(rec.stats.value)
        val a = repo.get(id)!!
        assertNotNull(a.endedAt)
        assertEquals(1200.0, a.distanceMeters, 5.0)
        assertEquals(288L, a.movingSeconds)
        val efforts = repo.efforts(id).associate { it.distanceKey to it.seconds }
        assertEquals(240.0, efforts.getValue(BestEffortDistance.K1.name), 3.0)
        assertTrue(BestEffortDistance.MILE.name !in efforts)
        assertEquals(1, repo.observeBestEfforts().first().count { it.distanceKey == BestEffortDistance.K1.name })

        val gpx = repo.gpx(id)!!
        assertEquals(289, Regex("<trkpt ").findAll(gpx).count())
    }

    @Test fun restoreAfterProcessDeath() = runBlocking {
        val first = RecordingController(ctx, repo)
        val id = first.start(ActivityType.RIDE, now = 0)
        expectedPoints = 120
        first.feed(List(120) { fix(it, 1000, 8.0) })
        val before = first.stats.value!!.distanceMeters

        // A new controller (as after the process was killed) picks the recording back up, paused.
        val second = RecordingController(ctx, repo)
        assertTrue(second.restore())
        val restored = second.stats.value!!
        assertEquals(id, restored.activityId)
        assertEquals(RecordingStatus.PAUSED, restored.status)
        assertEquals(before, restored.distanceMeters, 25.0) // restore flushes the ~2-fix smoothing lag the live value still holds

        second.resume().join()
        expectedPoints = 120 + 60
        second.feed(List(60) { fix(it, 200_000, 8.0, lat0 = 45.0 + 2000 / mPerDegLat) })
        assertEquals(1, db.activityDao().points(id).maxOf { it.segment })
        second.finish()
        val a = repo.get(id)!!
        assertEquals(119 * 8.0 + 59 * 8.0, a.distanceMeters, 10.0) // the gap between segments isn't counted
    }

    @Test fun tooShortIsDeleted() = runBlocking {
        val rec = RecordingController(ctx, repo)
        val id = rec.start(ActivityType.WALK, now = 0)
        assertNull(rec.finish())
        assertNull(repo.get(id))
        assertNull(repo.observeFinished().firstOrNull()?.firstOrNull())
    }

    @Test fun guidedWorkoutStepsSkipsAndRestore() = runBlocking {
        val def = dev.gritmark.activity.workout.RunWorkoutDef("2x200", listOf(
            dev.gritmark.activity.workout.RunStep.Single(dev.gritmark.activity.workout.StepType.WARMUP, dev.gritmark.activity.workout.StepLength(seconds = 30.0)),
            dev.gritmark.activity.workout.RunStep.Repeat(2, listOf(
                dev.gritmark.activity.workout.RunStep.Single(dev.gritmark.activity.workout.StepType.WORK, dev.gritmark.activity.workout.StepLength(meters = 200.0)),
                dev.gritmark.activity.workout.RunStep.Single(dev.gritmark.activity.workout.StepType.RECOVERY, dev.gritmark.activity.workout.StepLength(seconds = 20.0)),
            )),
        ))
        val first = RecordingController(ctx, repo)
        val id = first.start(ActivityType.RUN, now = 0, workout = def)
        assertEquals("2x200", repo.get(id)!!.title)
        assertEquals(0, first.stats.value!!.workout!!.progress.index)
        // 40 s at 4 m/s: 30 s warm-up done, 10 s (≈40 m) into the first 200 m.
        expectedPoints = 41
        first.feed(List(41) { fix(it, 1000, 4.0) })
        val w = first.stats.value!!.workout!!
        assertEquals(1, w.progress.index)
        assertEquals(160.0, w.progress.remaining, 25.0)
        first.skipStep().join()
        assertEquals(2, first.stats.value!!.workout!!.progress.index)

        // Killed and restored: the skip and the step position survive.
        val second = RecordingController(ctx, repo)
        assertTrue(second.restore())
        assertEquals(2, second.stats.value!!.workout!!.progress.index)
        second.resume().join()
        // Standing still through the 20 s recovery: auto-pause is off in workouts, so time still counts.
        expectedPoints = 41 + 25
        second.feed(List(25) { GpsSample(100_000L + it * 1000L, 45.0 + 160 / mPerDegLat, 7.0, 100.0, 5.0, 0.0) })
        assertEquals(3, second.stats.value!!.workout!!.progress.index)
        val saved = second.finish()!!
        val a = repo.get(saved)!!
        assertNotNull(a.workoutJson)
        assertEquals(listOf(40.0), dev.gritmark.activity.workout.RunWorkoutCodec.skips(a.workoutSkips))
    }

    @Test fun pacePlanLiveStatus() = runBlocking {
        val rec = RecordingController(ctx, repo)
        val plan = dev.gritmark.activity.workout.PacePlans.generate(2000.0, 500.0, 1000.0) // 4:10 /km
        rec.start(ActivityType.RUN, now = 0, workout = dev.gritmark.activity.workout.PacePlans.toDef("2K", plan))
        expectedPoints = 289
        rec.feed(List(289) { fix(it, 1000, 1000.0 / 240) }) // 1.2 km at 4:00 /km
        val w = rec.stats.value!!.workout!!
        assertEquals(1, w.progress.index)                     // into the second split
        val st = w.planStatus!!
        assertTrue("ahead ${st.aheadSeconds}", st.aheadSeconds in 8.0..16.0) // ~12 s up on 4:10 pace
        assertTrue(st.projectedSeconds < 500)
        rec.discard()
    }

    /** #35: a 60 s run at 3 m/s, recorded for 90 s, auto-finishes cut at 60 s / 180 m. */
    @Test fun autoFinishSavesAtTheEndOfTheLastStep() = runBlocking {
        val def = dev.gritmark.activity.workout.QuickRun.def(seconds = 60.0, autoFinish = true)!!
        val rec = RecordingController(ctx, repo)
        val id = rec.start(ActivityType.RUN, now = 0, workout = def)
        expectedPoints = 91
        rec.feed(List(91) { fix(it, 1000, 3.0) })
        assertNotNull(rec.stats.value!!.autoFinishIn)
        withTimeout(20_000) { while (rec.autoFinished.value == null) kotlinx.coroutines.delay(50) }
        assertEquals(id, rec.autoFinished.value)
        assertNull(rec.stats.value)
        val a = repo.get(id)!!
        assertEquals(60L, a.movingSeconds)
        assertEquals(180.0, a.distanceMeters, 6.0)
        assertEquals(61_000.0, a.endedAt!!.toDouble(), 1_500.0)
        assertEquals(61, Regex("<trkpt ").findAll(repo.gpx(id)!!).count())
    }

    @Test fun keepRecordingCancelsAutoFinish() = runBlocking {
        val def = dev.gritmark.activity.workout.QuickRun.def(seconds = 30.0, autoFinish = true)!!
        val rec = RecordingController(ctx, repo)
        rec.start(ActivityType.RUN, now = 0, workout = def)
        expectedPoints = 41
        rec.feed(List(41) { fix(it, 1000, 3.0) })
        assertNotNull(rec.stats.value!!.autoFinishIn)
        rec.keepRecording().join()
        assertNull(rec.stats.value!!.autoFinishIn)
        kotlinx.coroutines.delay(1500)
        assertNull(rec.autoFinished.value)
        val saved = rec.finish()!!
        assertEquals(40L, repo.get(saved)!!.movingSeconds) // a manual stop keeps the whole recording
    }
}
