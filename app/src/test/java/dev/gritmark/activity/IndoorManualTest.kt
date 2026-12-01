package dev.gritmark.activity

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.activity.data.Activity
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.data.ActivitySource
import dev.gritmark.activity.record.RecordingController
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.track.BestEffortDistance
import dev.gritmark.activity.ui.parseDuration
import dev.gritmark.activity.workout.PaceTarget
import dev.gritmark.activity.workout.RunStep
import dev.gritmark.activity.workout.RunWorkoutCodec
import dev.gritmark.activity.workout.RunWorkoutDef
import dev.gritmark.activity.workout.StepEngine
import dev.gritmark.activity.workout.StepLength
import dev.gritmark.activity.workout.StepType
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.health.HealthConnectManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Issue #11: treadmill / indoor recordings and activities typed in by hand. */
@RunWith(RobolectricTestRunner::class)
class IndoorManualTest {
    private lateinit var ctx: Context
    private lateinit var db: GritmarkDatabase
    private lateinit var repo: ActivityRepository

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(ctx, GritmarkDatabase::class.java).build()
        repo = ActivityRepository(db, HealthConnectManager(ctx))
    }
    @After fun tearDown() = db.close()

    @Test fun distanceStepsBecomeTimedIndoors() {
        val def = RunWorkoutDef("Treadmill reps", listOf(
            RunStep.Single(StepType.WARMUP, StepLength(seconds = 300.0)),
            RunStep.Repeat(2, listOf(
                RunStep.Single(StepType.WORK, StepLength(meters = 400.0), PaceTarget(250.0, 270.0)),
                RunStep.Single(StepType.RECOVERY, StepLength(meters = 200.0)),
            )),
        ))
        val f = StepEngine.flatten(StepEngine.forIndoor(def))
        assertEquals(104.0, f[1].length.seconds!!, 0.0) // 400 m at 4:20 /km
        assertTrue(f[1].note.contains("≈ 400 m at target pace"))
        assertEquals(200.0, f[2].length.meters!!, 0.0)   // no pace: stays distance, ended with Skip
        assertTrue(f[2].note.contains("Skip"))
    }

    @Test fun manualEntryAndRaceEffort() = runBlocking {
        val start = 1_700_000_000_000L
        val id = repo.saveManual(Activity(type = ActivityType.RUN, startedAt = start, title = "", movingSeconds = 1500, distanceMeters = 5030.0, isRace = true))
        val a = repo.get(id)!!
        assertEquals(ActivitySource.MANUAL, a.source)
        assertEquals(start + 1_500_000, a.endedAt)
        assertEquals(5030.0 / 1500, a.avgSpeedMps, 1e-9)
        assertTrue(a.title.isNotBlank())
        val effort = repo.efforts(id).single()
        assertEquals(BestEffortDistance.K5.name, effort.distanceKey)
        assertEquals(1500 * 5000.0 / 5030, effort.seconds, 1e-6)
        assertEquals(1, repo.observeFinished().first().size)
        // Edit: not a race any more → no effort, still one activity.
        repo.saveManual(a.copy(isRace = false, distanceMeters = 6000.0))
        assertTrue(repo.efforts(id).isEmpty())
        assertEquals(6000.0, repo.get(id)!!.distanceMeters, 0.0)
        assertEquals(1, repo.observeFinished().first().size)
        // A non-standard distance never makes an effort.
        assertNull(repo.manualEffort(a.copy(distanceMeters = 5200.0)))
        assertEquals(30 * 60L, parseDuration("30")); assertEquals(3930L, parseDuration("1:05:30")); assertEquals(2700L, parseDuration("45:00"))
    }

    @Test fun indoorRecordingWithoutGps() = runBlocking {
        val rec = RecordingController(ctx, repo)
        val def = RunWorkoutDef("Short", listOf(RunStep.Single(StepType.WORK, StepLength(seconds = 1.0)), RunStep.Single(StepType.RECOVERY, StepLength(seconds = 600.0))))
        val id = rec.start(ActivityType.RUN, indoor = true, workout = def)
        assertTrue(rec.isIndoor)
        assertTrue(rec.stats.value!!.indoor)
        delay(2500) // the indoor clock ticks without any GPS fixes
        val live = rec.stats.value!!
        assertTrue("moving ${live.movingSeconds}", live.movingSeconds >= 2)
        assertEquals(1, live.workout!!.progress.index) // the 1 s step is over
        assertTrue(repo.get(id)!!.movingSeconds >= 1)   // saved as it goes
        val saved = rec.finish(distanceMeters = 400.0)!!
        val a = repo.get(saved)!!
        assertTrue(a.indoor); assertEquals(400.0, a.distanceMeters, 0.0)
        assertTrue(repo.points(saved).isEmpty())
        assertTrue(RunWorkoutCodec.decode(a.workoutJson!!) != null)
    }
}
