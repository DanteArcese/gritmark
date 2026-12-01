package dev.gritmark.app

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.printToString
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.activity.workout.RunWorkoutRepository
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

/** Run workouts → New pace plan: 5K in 25:00 with km splits, saved as a plan. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class PacePlanFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var runs: RunWorkoutRepository

    @Before fun setUp() { hilt.inject(); runBlocking { settings.setUnitSystem(UnitSystem.METRIC) } }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    @Test fun createPlan() {
        compose.onAllNodesWithText("Move").onFirst().performClick()
        compose.onAllNodesWithContentDescription("More").onFirst().performClick()
        compose.onAllNodesWithText("Run workouts").onFirst().performClick()
        waitFor("Run workouts")
        compose.onAllNodesWithContentDescription("More").onFirst().performClick()
        compose.onAllNodesWithText("New pace plan").onFirst().performClick()
        waitFor("New pace plan")
        waitFor("Average 5:00 /km")      // defaults: 5K in 25:00
        waitFor("Km 5")
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Save pace plan"))
        waitFor("Total 25:00")
        compose.onAllNodesWithText("Save pace plan").onFirst().performClick()
        waitFor("Pace plan: 5 km in 25:00")
        val plan = runBlocking { runs.observeAll().first().single().def()!!.plan!! }
        assertEquals(List(5) { 300.0 }, plan.splitSeconds)
    }
}
