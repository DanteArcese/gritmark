package dev.gritmark.app

import android.Manifest
import android.app.Application
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.activity.record.RecordingController
import dev.gritmark.activity.track.GpsSample
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import javax.inject.Inject

/** Start a run from the Move tab, feed it simulated GPS, finish, and check the summary. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class ActivityFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var recorder: RecordingController

    @Before fun init() {
        hilt.inject()
        runBlocking { settings.setUnitSystem(UnitSystem.METRIC) }
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS,
        )
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) {
        throw AssertionError("'$text' not found. Screen:\n" + compose.onAllNodes(isRoot())[0].printToString(), e)
    }

    @Test fun recordRun() {
        compose.onAllNodesWithText("Move").onFirst().performClick()
        waitFor("Start run")
        compose.onNodeWithText("Start run").performClick()
        waitFor("Waiting for GPS")

        // 1.05 km heading north at 5:00/km
        val t0 = System.currentTimeMillis()
        repeat(316) { i -> recorder.onLocation(GpsSample(t0 + i * 1000L, 45.0 + i * (10.0 / 3) / 111_195.08, 7.0, 120.0, 4.0, 10.0 / 3)) }
        waitFor("1.0")              // distance ticking past 1 km
        compose.onNodeWithText("Pause").performClick()
        waitFor("Finish")
        compose.onNodeWithText("Finish").performClick()
        compose.onAllNodesWithText("Save").onLast().performClick()
        waitFor("Splits")
        waitFor("1.05 km")
        waitFor("5:00 /km")          // the first full split
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Best efforts"))
        waitFor("Best efforts")
    }
}
