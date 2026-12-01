package dev.gritmark.app

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.printToString
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.data.TrackPoint
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.activity.workout.RunWorkoutRepository
import dev.gritmark.activity.workout.RunWorkoutTransfer
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.inject.Inject

/** A saved run workout shows in the list and editor; a run recorded with it shows per-step results. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class RunWorkoutFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var activities: ActivityRepository
    @Inject lateinit var runs: RunWorkoutRepository

    private val json = """{"name": "Track 3x400", "steps": [
        {"type": "warmup", "time": "1:00"},
        {"repeat": 3, "steps": [{"type": "work", "distance": "400 m", "pace": "1:40-1:50 /400m"}, {"type": "recovery", "time": "60 s"}]}
    ]}"""

    @Before fun seed() {
        hilt.inject()
        runBlocking {
            settings.setUnitSystem(UnitSystem.METRIC)
            val def = RunWorkoutTransfer.parse(json).workouts.single()
            runs.save(0, def)
            // Recorded with the workout: 12 min at 4 m/s.
            val t0 = System.currentTimeMillis() - 2_000_000
            val id = activities.create(ActivityType.RUN, t0, workout = runs.prepare(def))
            for (i in 0..720) activities.addPoint(TrackPoint(activityId = id, timestamp = t0 + i * 1000L, lat = 47.0 + i * 4.0 / 111_195.08, lon = 8.0, altitudeMeters = null, accuracyMeters = 4.0, speedMps = 4.0, segment = 0))
            activities.finish(id, t0 + 721_000)
        }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    @Test fun listEditorAndResults() {
        compose.onAllNodesWithText("Move").onFirst().performClick()
        waitFor("Workout: free run")
        compose.onAllNodesWithContentDescription("More").onFirst().performClick()
        compose.onAllNodesWithText("Run workouts").onFirst().performClick()
        waitFor("Track 3x400")
        waitFor("3× (Work 400 m")
        compose.onAllNodesWithText("Track 3x400").onFirst().performClick()
        waitFor("Edit workout")
        waitFor("Repeat")
        compose.onAllNodesWithText("Save").onFirst().performClick()
        waitFor("Run workouts")
        compose.activity.onBackPressedDispatcher.onBackPressed()

        // The recorded run's detail lists each step with its pace.
        waitFor("Workout: free run")
        compose.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst()
            .performScrollToNode(androidx.compose.ui.test.hasText("Track 3x400"))
        compose.onAllNodesWithText("Track 3x400").onFirst().performClick()
        waitFor("Workout · 7 of 7 steps")
        compose.onAllNodesWithText("Workout · 7 of 7 steps").onFirst().performScrollTo()
        waitFor("#3 Work")
        waitFor("target 4:10–4:35 /km")
    }
}
