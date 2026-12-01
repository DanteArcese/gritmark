package dev.gritmark.app

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.printToString
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.core.body.BodyRepository
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.time.Dates
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.nutrition.data.Meal
import dev.gritmark.nutrition.data.NutritionRepository
import dev.gritmark.nutrition.data.Nutrients
import dev.gritmark.progress.BodyGoal
import dev.gritmark.progress.GoalDirection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import javax.inject.Inject

/** Two weeks of 2,400 kcal at a steady 80 kg: maintenance 2,400; a slow cut suggests 2,130. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class CheckInFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var nutrition: NutritionRepository
    @Inject lateinit var body: BodyRepository

    @Before fun seed() {
        hilt.inject()
        runBlocking {
            settings.setUnitSystem(UnitSystem.METRIC)
            settings.setBodyGoal(BodyGoal(GoalDirection.LOSE, 0.25, 1.8))
            settings.setTargetsAppliedOn("")
            val today = LocalDate.now()
            for (d in 1..16) nutrition.quickAdd(today.minusDays(d.toLong()), Meal.LUNCH, "Day", 2400.0, 150.0, 250.0, 80.0)
            for (d in 0..14 step 2) body.add(80.0, Dates.startOfDay(today.minusDays(d.toLong())) + 7 * 3_600_000)
        }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    @Test fun suggestAndApply() {
        compose.onAllNodesWithText("Progress").onFirst().performClick()
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Apply to my targets"))
        waitFor("Maintenance ≈ 2,400 kcal")
        waitFor("From 16 logged days")
        waitFor("Suggested: 2,130 kcal · 145 g protein")
        compose.onAllNodesWithText("Apply to my targets").onFirst().performClick()
        waitFor("Targets match")
        val t = runBlocking { nutrition.observeTargets().first() }
        assertEquals(2130.0, t[Nutrients.ENERGY]!!, 0.0)
        assertEquals(145.0, t[Nutrients.PROTEIN]!!, 0.0)
    }
}
