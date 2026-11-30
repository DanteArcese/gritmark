package dev.gritmark.app

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.data.TrackPoint
import dev.gritmark.activity.track.ActivityType
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import javax.inject.Inject

/** A sub-25 5K goal against a recorded 31:00 5K: pace, gap, countdown and training paces. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class GoalFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var activities: ActivityRepository

    @Before fun seed() {
        hilt.inject()
        runBlocking {
            settings.setUnitSystem(UnitSystem.METRIC)
            settings.setRunningGoal("K5", 1500, LocalDate.now().plusDays(89).toString())
            // 5.1 km at 31:00/5K pace (6:12/km), 1 Hz
            val t0 = System.currentTimeMillis() - 4_000_000
            val id = activities.create(ActivityType.RUN, t0)
            val v = 5000.0 / 1860
            for (i in 0..1900) activities.addPoint(TrackPoint(activityId = id, timestamp = t0 + i * 1000L, lat = 47.0 + i * v / 111_195.08, lon = 8.0, altitudeMeters = null, accuracyMeters = 4.0, speedMps = v, segment = 0))
            activities.finish(id, t0 + 1_901_000)
            activities.setRace(id, true)
        }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    @Test fun goalCard() {
        waitFor("5 km in 25:00 · 89 days to go")   // Today
        compose.onAllNodesWithText("Progress").onFirst().performClick()
        waitFor("Target pace 5:00 /km")
        waitFor("Best: 30:5")                       // fastest 5 km window inside the 5.1 km run (~30:57)
        waitFor("to go")
        waitFor("Training paces")
        waitFor("Easy")
        waitFor("🏁")                               // the race is listed
    }
}
