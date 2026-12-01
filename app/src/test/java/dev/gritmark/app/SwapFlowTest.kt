package dev.gritmark.app

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.workout.data.RoutineTransfer
import dev.gritmark.workout.data.WorkoutRepository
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

/** Live workout → exercise menu → Swap exercise → pick a similar one. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class SwapFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var workouts: WorkoutRepository

    @Before fun seed() {
        hilt.inject()
        runBlocking {
            settings.setUnitSystem(UnitSystem.METRIC)
            workouts.importRoutines(RoutineTransfer.parse("""{"name": "Legs", "exercises": [{"name": "Leg Press", "sets": 3, "reps": "10"}]}""").routines)
            workouts.startWorkout(workouts.observeRoutines().first().single().id)
        }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    @Test fun swapFromMenu() {
        compose.onAllNodesWithText("Train").onFirst().performClick()
        waitFor("Legs")
        compose.onAllNodesWithText("Legs", substring = true).onFirst().performClick()
        waitFor("Leg Press")
        compose.onAllNodesWithContentDescription("Exercise options").onFirst().performClick()
        compose.onAllNodesWithText("Swap exercise").onFirst().performClick()
        waitFor("Swap Leg Press")
        waitFor("Similar")
        waitFor("Also change it in \"Legs\"")
        compose.onAllNodesWithText("Hack Squat").onFirst().performClick()
        waitFor("Swapped from Leg Press")
        val names = runBlocking { workouts.observeWorkout(workouts.observeActiveWorkout().first()!!.id).first()!!.ordered.map { it.exercise.name } }
        assertEquals(listOf("Hack Squat"), names)
    }
}
