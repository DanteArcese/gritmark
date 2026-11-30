package dev.gritmark.core

import android.content.ClipboardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.gritmark.activity.workout.RunStep
import dev.gritmark.activity.workout.RunWorkoutTransfer
import dev.gritmark.core.ui.components.ImportTemplate
import dev.gritmark.core.ui.components.copyToClipboard
import dev.gritmark.plan.data.PlanTransfer
import dev.gritmark.workout.data.RoutineTransfer
import dev.gritmark.workout.history.HistoryFormat
import dev.gritmark.workout.history.HistoryFormats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Every in-app template must import cleanly, and every prompt must carry its template. */
@RunWith(RobolectricTestRunner::class)
class ImportTemplatesTest {
    @Test fun templatesImportWithoutProblems() {
        val r = RoutineTransfer.parse(ImportTemplate.ROUTINES.example)
        assertTrue(r.problems.toString(), r.problems.isEmpty())
        assertEquals(listOf("Upper A", "Lower A"), r.routines.map { it.name })

        val p = PlanTransfer.parse(ImportTemplate.PLAN.example)
        assertTrue(p.problems.toString(), p.problems.isEmpty())
        assertEquals(2, p.plan!!.routines.size)
        assertEquals("6 x 400", p.plan!!.runWorkouts.single().name)
        assertEquals("6 x 400", p.plan!!.sessions.first { it.workout != null }.workout)

        val w = RunWorkoutTransfer.parse(ImportTemplate.RUN_WORKOUTS.example)
        assertTrue(w.problems.toString(), w.problems.isEmpty())
        assertEquals(6, (w.workouts[0].steps[1] as RunStep.Repeat).times)

        val h = HistoryFormats.parse(ImportTemplate.HISTORY.example, weightsInLb = false)
        assertEquals(HistoryFormat.GENERIC, h.format)
        assertTrue(h.problems.toString(), h.problems.isEmpty())
        assertEquals(2, h.workouts.size)
    }

    @Test fun promptsContainTheirTemplate() {
        ImportTemplate.entries.forEach { t ->
            assertTrue(t.name, t.prompt.contains(t.example))
            // A reply in a code block around the template must still import.
        }
        assertEquals(2, RoutineTransfer.parse("Sure!\n```json\n${ImportTemplate.ROUTINES.example}\n```\nEnjoy").routines.size)
    }

    @Test fun copies() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        copyToClipboard(ctx, "x", ImportTemplate.RUN_WORKOUTS.prompt)
        assertEquals(ImportTemplate.RUN_WORKOUTS.prompt, ctx.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text)
    }
}
