package dev.gritmark.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Boots the real app (Hilt, Room, DataStore, Compose) on Robolectric and walks every tab. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class AppSmokeTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Before fun init() = hilt.inject()

    @Test fun walksTabsAndSettings() {
        listOf("Train", "Move", "Eat", "Progress", "Today").forEach { tab ->
            compose.onAllNodesWithText(tab).onFirst().performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Imperial (lb, mi)").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("165.3 lb").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("165.3 lb").assertIsDisplayed()
    }
}
