package dev.gritmark.app

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.core.body.BodyRepository
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.nutrition.data.Meal
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import javax.inject.Inject

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class TodayProgressFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var workouts: WorkoutRepository
    @Inject lateinit var nutrition: NutritionRepository
    @Inject lateinit var body: BodyRepository

    @Before fun init() {
        hilt.inject()
        runBlocking {
            settings.setUnitSystem(UnitSystem.METRIC)
            body.add(80.0, at = System.currentTimeMillis() - 86_400_000L * 10)
            body.add(78.0)
            // One finished strength workout today and one quick-added meal.
            workouts.ensureSeeded()
            val id = workouts.startWorkout(null)
            workouts.addExercise(id, workouts.observeExercises().first().first().id)
            val set = workouts.observeWorkout(id).first()!!.exercises.single().sets.first()
            workouts.updateSet(set.copy(weightKg = 50.0, reps = 10, completedAt = System.currentTimeMillis()))
            workouts.finishWorkout(id)
            nutrition.quickAdd(LocalDate.now(), Meal.LUNCH, "Lunch", 650.0, 40.0, 70.0, 20.0)
        }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) {
        throw AssertionError("'$text' not found. Screen:\n" + compose.onAllNodes(isRoot())[0].printToString(), e)
    }

    @Test fun todayAndProgress() {
        waitFor("650 kcal")                    // eaten
        waitFor("Est. burn")
        waitFor("1 day")                       // training streak
        waitFor("500 kg volume")               // today's workout row

        compose.onAllNodesWithText("Progress").onFirst().performClick()
        waitFor("Trend")
        waitFor("78 kg")                       // latest weigh-in in the list
        waitFor("Maintenance & targets")       // #14 card
        // The Progress list (the Today list may still be in the tree).
        compose.onAllNodes(androidx.compose.ui.test.hasScrollAction() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("Maintenance & targets"))).onFirst()
            .performScrollToNode(androidx.compose.ui.test.hasText("Weekly training volume", substring = true))
        waitFor("Weekly training volume")
    }
}
