package dev.gritmark.activity

import dev.gritmark.activity.workout.CueTracker
import dev.gritmark.activity.workout.OffPaceMonitor
import dev.gritmark.activity.workout.PacePlans
import dev.gritmark.activity.workout.PaceTarget
import dev.gritmark.activity.workout.RunWorkoutTransfer
import dev.gritmark.activity.workout.StepEngine
import dev.gritmark.core.units.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Issue #26: pace plans, ahead/behind maths, cues and JSON. */
class PacePlanTest {
    private val mile = 1609.344

    @Test fun evenAndNegativeSplits() {
        val even = PacePlans.generate(5000.0, 1485.0, 1000.0)
        assertEquals(List(5) { 297.0 }, even.splitSeconds.map { Math.round(it * 1000) / 1000.0 })
        val neg = PacePlans.generate(5000.0, 1485.0, mile, PacePlans.NEGATIVE)
        assertEquals(4, neg.splitSeconds.size)                         // 3 miles + 0.107 mi
        assertEquals(1485.0, neg.splitSeconds.sum(), 1e-6)            // still the goal
        assertEquals(5.0, neg.splitSeconds[0] - neg.splitSeconds[1], 1e-6)
        assertEquals(5.0, neg.splitSeconds[1] - neg.splitSeconds[2], 1e-6)
        assertEquals(5000 - 3 * mile, neg.lengthOf(3), 1e-6)          // partial last split
        // The partial split is at its own pace: (fullPace − 3×5) × fraction.
        assertEquals((neg.splitSeconds[2] - 5) * (5000 - 3 * mile) / mile, neg.splitSeconds[3], 1e-6)
    }

    @Test fun customSplitsAndSteps() {
        val p = PacePlans.custom(listOf(485.0, 480.0, 475.0, 45.0), mile, 5000.0)
        assertEquals(1485.0, p.plannedSeconds, 1e-9)
        val def = PacePlans.toDef("5K", p)
        val steps = StepEngine.flatten(def)
        assertEquals(4, steps.size)
        assertEquals(mile, steps[0].length.meters!!, 0.1)
        assertEquals(485.0 / (mile / 1000), (steps[0].pace!!.fast!! + steps[0].pace!!.slow!!) / 2, 1e-6)
        // Indoors the splits become timed at their target pace.
        assertEquals(485.0, StepEngine.flatten(StepEngine.forIndoor(def))[0].length.seconds!!, 1.0)
    }

    @Test fun aheadBehindAndProjection() {
        val p = PacePlans.generate(5000.0, 1500.0, 1000.0) // 5:00 /km
        assertEquals(450.0, PacePlans.plannedAt(p, 1500.0), 1e-9)
        val st = PacePlans.status(p, 1500.0, 456.0) // 6 s slow at 1.5 km
        assertEquals(-6.0, st.aheadSeconds, 1e-9)
        assertEquals(-20.0, st.aheadMeters, 1e-9)            // 6 s at 0.3 s/m
        assertEquals(1506.0, st.projectedSeconds, 1e-9)
        assertEquals(1, st.split); assertEquals(300.0, st.targetSplitSeconds, 1e-9)
        assertEquals(10.0, PacePlans.status(p, 1000.0, 290.0).aheadSeconds, 1e-9)
    }

    @Test fun planCuesAndOffPace() {
        val p = PacePlans.generate(3000.0, 900.0, 1000.0) // 3 × 5:00
        val steps = StepEngine.flatten(PacePlans.toDef("3K", p))
        val t = CueTracker(1000.0)
        assertTrue(t.feed(steps, 0, false, 0.0, 0, false, UnitSystem.METRIC, plan = p, planName = "3K").single().speech.startsWith("3K. 3 kilometers in 15 minutes"))
        // Into split 2: no "Work, 1 km" step cue, but the split with target and standing.
        val cues = t.feed(steps, 1, false, 1001.0, 304, false, UnitSystem.METRIC, plan = p)
        val c = cues.single().speech
        assertTrue(c, c.startsWith("Kilometer 1, 5 minutes 4, target 5 minutes 0, 4 seconds behind. Projected finish 15 minutes 4"))
        assertTrue(t.feed(steps, 3, true, 3000.0, 895, false, UnitSystem.METRIC, plan = p).single().speech.startsWith("Finished in 14 minutes 55, 5 seconds under your goal"))

        val m = OffPaceMonitor()
        val target = PaceTarget(295.0, 305.0)
        assertEquals(0, m.feed(target, 330.0, 100))
        assertEquals(0, m.feed(target, 330.0, 110))
        assertEquals(1, m.feed(target, 330.0, 120))   // 20 s too slow → speed up
        assertEquals(0, m.feed(target, 330.0, 150))   // cooldown
        assertEquals(0, m.feed(target, 300.0, 155))   // back on pace resets
        assertEquals(0, m.feed(target, 270.0, 190))
        assertEquals(-1, m.feed(target, 270.0, 210))  // too fast → ease off (cooldown over)
        assertEquals(0, m.feed(null, 270.0, 300))     // no target, no alerts
    }

    @Test fun json() {
        val r = RunWorkoutTransfer.parse("""{"workouts": [
            {"name": "5K race", "goal": {"distance": "5K", "time": "24:45", "strategy": "negative"}, "splitUnit": "mi"},
            {"name": "Splits", "goal": {"distance": "5 km"}, "splitUnit": "mi", "splits": ["8:05", "8:00", "7:55", "0:45"]},
            {"name": "Half", "goal": {"distance": "half", "time": "1:50:00"}},
            {"name": "Bad", "goal": {"distance": "5 km"}}
        ]}""")
        assertEquals(listOf("5K race", "Splits", "Half"), r.workouts.map { it.name })
        assertTrue(r.problems.single().contains("needs a time"))
        assertEquals(PacePlans.NEGATIVE, r.workouts[0].plan!!.strategy)
        assertEquals(1485.0, r.workouts[0].plan!!.goalSeconds, 0.0)
        assertEquals(listOf(485.0, 480.0, 475.0, 45.0), r.workouts[1].plan!!.splitSeconds)
        assertEquals(22, r.workouts[2].plan!!.splitSeconds.size)
        // Export → import keeps the plan.
        val back = RunWorkoutTransfer.parse(RunWorkoutTransfer.export(r.workouts, metric = true)).workouts
        assertEquals(r.workouts[1].plan!!.splitSeconds, back[1].plan!!.splitSeconds)
        assertEquals(5000.0, back[0].plan!!.distanceM, 0.1)
    }
}
