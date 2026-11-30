package dev.gritmark.app

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import org.junit.Before
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Logs a one-exercise workout through the real UI and checks it lands in history. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class WorkoutFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var settings: SettingsRepository

    @Before fun init() {
        hilt.inject()
        // DataStore files outlive a single test; start every UI test from metric defaults.
        runBlocking { settings.setUnitSystem(UnitSystem.METRIC) }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) {
        throw AssertionError("'$text' not found. Screen:\n" + compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size.toString() + " roots\n" + compose.onAllNodes(androidx.compose.ui.test.isRoot())[0].printToString(), e)
    }

    @Test fun logWorkout() {
        compose.onAllNodesWithText("Train").onFirst().performClick()
        waitFor("Start empty workout")
        compose.onNodeWithText("Start empty workout").performClick()
        waitFor("Add exercise")
        compose.onAllNodesWithText("Add exercise").onFirst().performClick()
        compose.onNodeWithText("Search exercises").performTextInput("bench press")
        waitFor("Close-Grip Bench Press")
        compose.onNodeWithText("Bench Press").performClick()
        waitFor("Bench Press")
        // 3 default sets; fill set 1: weight + reps (first two text fields of the set table)
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performClick() // focus first, like a finger tap; the test IME drops input otherwise
        compose.waitForIdle()
        fields[0].performTextInput("100")
        fields[1].performClick()
        fields[1].performTextInput("5")
        compose.onAllNodesWithContentDescription("Complete set").onFirst().performClick()
        waitFor("Finish")
        compose.onNodeWithText("Finish").performClick()
        compose.onAllNodesWithText("Finish").onLast().performClick() // the dialog's button
        waitFor("Duration")
        waitFor("1   100 kg × 5")
    }
}
