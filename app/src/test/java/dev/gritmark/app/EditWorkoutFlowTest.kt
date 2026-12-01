package dev.gritmark.app

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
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

/** History → workout → Edit → Done, and Log past workout opens the editor. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class EditWorkoutFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var workouts: WorkoutRepository

    @Before fun seed() {
        hilt.inject()
        runBlocking {
            settings.setUnitSystem(UnitSystem.METRIC)
            workouts.ensureSeeded()
            val bench = workouts.observeExercises().first().first { it.name == "Bench Press" }
            val id = workouts.createPastWorkout(null, System.currentTimeMillis() - 86_400_000)
            workouts.setWorkoutName(id, "Monday push")
            workouts.addExercise(id, bench.id)
            val we = workouts.observeWorkout(id).first()!!.exercises.single()
            if (we.sets.isEmpty()) workouts.addSet(we.item)
            workouts.observeWorkout(id).first()!!.exercises.single().sets.forEach { workouts.setWeightReps(it.id, 80.0, 5) }
            workouts.saveEdits(id)
        }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    @Test fun editAndLogPast() {
        compose.onAllNodesWithText("Train").onFirst().performClick()
        compose.onAllNodesWithContentDescription("History").onFirst().performClick()
        waitFor("Monday push")
        compose.onAllNodesWithText("Monday push").onFirst().performClick()
        compose.onAllNodesWithContentDescription("Edit workout").onFirst().performClick()
        waitFor("Edit: Monday push")
        waitFor("Changes save as you go")
        waitFor("Minutes")
        compose.onAllNodesWithText("Done").onFirst().performClick()
        waitFor("80 kg × 5")
        compose.activity.onBackPressedDispatcher.onBackPressed()

        compose.waitForIdle()
        compose.onNodeWithTag("log-past").performClick()
        compose.onAllNodesWithText("Empty workout").onFirst().performClick()
        waitFor("Edit: Workout")
        // Done with nothing logged removes it again.
        compose.onAllNodesWithText("Done").onFirst().performClick()
        waitFor("Monday push")
        assertEquals(1, runBlocking { workouts.observeHistory().first().size })
    }
}
