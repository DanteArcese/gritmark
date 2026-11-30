package dev.gritmark.app

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.core.body.BodyMeasurement
import dev.gritmark.core.body.MeasurementRepository
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.inject.Inject

/** Log a waist measurement from Progress; it's stored in meters and shown in the card. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class MeasurementFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var measurements: MeasurementRepository

    @Before fun seed() {
        hilt.inject()
        runBlocking {
            settings.setUnitSystem(UnitSystem.IMPERIAL)
            settings.setBody(1.78, "M")
            measurements.save(BodyMeasurement(timestamp = System.currentTimeMillis() - 14 * 86_400_000L, waistM = 35 * 0.0254, neckM = 15 * 0.0254))
        }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    @Test fun logWaist() {
        compose.onAllNodesWithText("Progress").onFirst().performClick()
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("All measurements"))
        waitFor("35 in")
        compose.onAllNodesWithText("All measurements").onFirst().performClick()
        waitFor("For the body-fat estimate")
        waitFor("Body fat ")                       // Navy estimate on the earlier entry
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("More").onFirst()   // screen settled
        compose.onNodeWithTag("add-measurement").performClick()
        waitFor("Change date")
        compose.onAllNodesWithText("Waist (in)").onFirst().performClick()
        compose.onAllNodesWithText("Waist (in)").onFirst().performTextInput("34")
        compose.onAllNodesWithText("Neck (in)").onFirst().performClick()
        compose.onAllNodesWithText("Neck (in)").onFirst().performTextInput("15")
        waitFor("Navy estimate:")
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Save"))
        compose.onAllNodesWithText("Save").onFirst().performClick()
        waitFor("34 in")
        val saved = runBlocking { measurements.observe().first().first() }
        assertEquals(34 * 0.0254, saved.waistM!!, 1e-9)
        waitFor("waist −1 in")                     // last-4-weeks summary
    }
}
