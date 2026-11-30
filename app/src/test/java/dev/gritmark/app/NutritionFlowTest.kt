package dev.gritmark.app

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.isRoot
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

/** Creates a custom food and logs it to Lunch through the real UI (no network needed). */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class NutritionFlowTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var settings: SettingsRepository

    @Before fun init() {
        hilt.inject()
        // DataStore files outlive a single test; start every UI test from metric defaults.
        runBlocking { settings.setUnitSystem(UnitSystem.METRIC) }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) {
        throw AssertionError("'$text' not found. Screen:\n" + compose.onAllNodes(isRoot())[0].printToString(), e)
    }

    private fun type(label: String, text: String, scroll: Boolean = false) {
        val n = compose.onAllNodes(hasSetTextAction() and hasText(label, substring = true)).onFirst()
        if (scroll) n.performScrollTo()
        n.performClick(); n.performTextInput(text)
    }

    // Note: dialogs containing text fields (Quick add, names) never go idle under Robolectric,
    // so this flow sticks to full screens. Quick add is covered by NutritionRepositoryTest.
    @Test fun createAndLogCustomFood() {
        compose.onAllNodesWithText("Eat").onFirst().performClick()
        waitFor("Breakfast")
        compose.onAllNodesWithText("Add food")[1].performClick() // Lunch
        waitFor("Create food")
        compose.onNodeWithText("Create food").performClick()
        waitFor("Per serving")
        type("Name", "Test granola", scroll = true)
        type("Energy", "450", scroll = true) // per serving (default 100 g)
        compose.onNodeWithText("Save").performScrollTo().performClick()
        waitFor("Nutrition for this amount")
        compose.onAllNodesWithText("Add", substring = true).onFirst().performClick()
        waitFor("Test granola")
        waitFor("450 kcal")
    }
}
