package dev.gritmark.app

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.activity.data.ActivityRepository
import dev.gritmark.activity.record.RecordingController
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.inject.Inject

/** Move: add a run by hand, and start an indoor run without GPS. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class IndoorManualFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var activities: ActivityRepository
    @Inject lateinit var recorder: RecordingController

    @Before fun setUp() { hilt.inject(); runBlocking { settings.setUnitSystem(UnitSystem.METRIC) } }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    @Test fun addByHand() {
        compose.onAllNodesWithText("Move").onFirst().performClick()
        compose.onAllNodesWithContentDescription("More").onFirst().performClick()
        compose.onAllNodesWithText("Add activity manually").onFirst().performClick()
        waitFor("Add activity")
        compose.onAllNodesWithText("Moving time (h:mm:ss or minutes)").onFirst().performClick()
        compose.onAllNodesWithText("Moving time (h:mm:ss or minutes)").onFirst().performTextInput("30:00")
        compose.onAllNodesWithText("Distance (km)").onFirst().performClick()
        compose.onAllNodesWithText("Distance (km)").onFirst().performTextInput("5")
        waitFor("Pace 6:00 /km")
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Save"))
        compose.onAllNodesWithText("Save").onFirst().performClick()
        waitFor("added by hand")
        val a = runBlocking { activities.observeFinished().first().single() }
        assertEquals(5000.0, a.distanceMeters, 1e-6); assertEquals(1800L, a.movingSeconds)
    }

    @Test fun startIndoorRun() {
        compose.onAllNodesWithText("Move").onFirst().performClick()
        waitFor("Indoor (treadmill)")
        compose.onAllNodes(isToggleable()).onFirst().performClick()
        waitFor("Start indoor run")
        compose.onAllNodesWithText("Start indoor run").onFirst().performClick()
        waitFor("Recording indoors")
        assertTrue(recorder.isIndoor)
        runBlocking { recorder.discard() }
    }
}
