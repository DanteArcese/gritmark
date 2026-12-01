package dev.gritmark.app

import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.gritmark.MainActivity
import dev.gritmark.core.settings.SettingsRepository
import dev.gritmark.core.units.UnitSystem
import dev.gritmark.workout.data.WorkoutRepository
import dev.gritmark.workout.rest.RestTimer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.inject.Inject

/** Issue #17: with the keyboard open, the rest timer bar sits right above it, not under it. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class KeyboardInsetsTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var workouts: WorkoutRepository
    @Inject lateinit var restTimer: RestTimer

    @Before fun seed() {
        hilt.inject()
        runBlocking {
            settings.setUnitSystem(UnitSystem.METRIC)
            workouts.ensureSeeded()
            val id = workouts.startWorkout(null)
            workouts.addExercise(id, workouts.observeExercises().first().first().id)
        }
    }

    private fun waitFor(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) { throw AssertionError("'$text' not found:\n" + compose.onAllNodes(isRoot())[0].printToString(), e) }

    private fun keyboard(heightPx: Int) = compose.runOnUiThread {
        val decor = compose.activity.window.decorView
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, heightPx))
            .setVisible(WindowInsetsCompat.Type.ime(), heightPx > 0)
            .build()
        ViewCompat.dispatchApplyWindowInsets(decor, insets)
    }

    @Test fun restBarStaysAboveKeyboard() {
        compose.runOnUiThread { restTimer.start(90) }
        // Open the live workout through Train's "in progress" card.
        compose.onAllNodesWithText("Train").onFirst().performClick()
        waitFor("in progress")
        compose.onAllNodesWithText("in progress", substring = true).onFirst().performClick()
        waitFor("Rest ")
        val root = compose.onAllNodes(isRoot())[0].getBoundsInRoot()
        val closed = compose.onAllNodesWithText("Rest ", substring = true).onFirst().getBoundsInRoot()
        val px = with(compose.density) { 300.dp.roundToPx() }
        keyboard(px)
        compose.waitForIdle()
        val open = compose.onAllNodesWithText("Rest ", substring = true).onFirst().getBoundsInRoot()
        val keyboardTop = root.bottom - 300.dp
        assertTrue("rest bar ${open.bottom} should end above the keyboard at $keyboardTop", open.bottom <= keyboardTop + 1.dp)
        assertTrue("rest bar moved up by about the keyboard height", closed.top - open.top > 200.dp)
        keyboard(0)
        compose.waitForIdle()
        val again = compose.onAllNodesWithText("Rest ", substring = true).onFirst().getBoundsInRoot()
        assertTrue("back where it was when the keyboard closes", kotlin.math.abs((again.top - closed.top).value) < 1f)
    }
}
