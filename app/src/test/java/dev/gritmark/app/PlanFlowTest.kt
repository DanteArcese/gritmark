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
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.plan.data.PlanRepository
import dev.gritmark.plan.data.PlanSession
import dev.gritmark.plan.data.SessionKind
import dev.gritmark.workout.data.WorkoutRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

/** Today shows the planned lift; Start opens it as a live workout; the week view lists the plan. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class PlanFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var plans: PlanRepository
    @Inject lateinit var workouts: WorkoutRepository

    @Before fun seed() {
        hilt.inject()
        runBlocking {
            settings.setUnitSystem(UnitSystem.METRIC)
            workouts.ensureSeeded()
            val rid = workouts.createRoutine("Lift A")
            workouts.addToRoutine(rid, workouts.observeExercises().first().first { it.name == "Back Squat" }.id)
            val today = LocalDate.now()
            val pid = plans.createPlan("Test plan", today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), 12)
            plans.saveSession(PlanSession(planId = pid, weekday = today.dayOfWeek.value, kind = SessionKind.LIFT, routineId = rid))
            plans.saveSession(PlanSession(planId = pid, weekday = today.plusDays(1).dayOfWeek.value, kind = SessionKind.RUN, title = "Easy run", description = "30 min"))
        }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) {
        throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e)
    }

    @Test fun todayStartsPlannedLift() {
        waitFor("Today's plan · week 1 of 12")
        waitFor("Lift A")
        compose.onAllNodesWithText("Start").onFirst().performClick()
        waitFor("Back Squat")   // live workout from the routine
        waitFor("Finish")
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onAllNodesWithText("Train").onFirst().performClick()
        waitFor("Test plan · week 1 of 12")
        compose.onAllNodesWithText("Week view").onFirst().performClick()
        waitFor("Week 1 of 12")
        waitFor("Easy run")
        waitFor("30 min")
    }
}
