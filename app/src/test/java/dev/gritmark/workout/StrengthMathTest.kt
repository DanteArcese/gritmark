package dev.gritmark.workout

import dev.gritmark.workout.data.ExerciseSetRow
import dev.gritmark.workout.data.PersonalRecordCalculator
import dev.gritmark.workout.data.Prefill
import dev.gritmark.workout.data.StrengthMath
import dev.gritmark.workout.data.WorkoutSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthMathTest {
    private fun row(w: Long, at: Long, kg: Double, reps: Int, warm: Boolean = false, idx: Int = 0) =
        ExerciseSetRow(workoutId = w, workoutStartedAt = at, weightKg = kg, reps = reps, isWarmup = warm, setIndex = idx)

    @Test fun epley() {
        assertEquals(100.0, StrengthMath.epley1Rm(100.0, 1), 1e-9)
        assertEquals(133.333, StrengthMath.epley1Rm(100.0, 10), 1e-3)
        assertEquals(0.0, StrengthMath.epley1Rm(100.0, 0), 1e-9)
        assertEquals(0.0, StrengthMath.epley1Rm(0.0, 5), 1e-9)
    }

    @Test fun recordsIgnoreWarmupsAndPickEarliestTie() {
        val rows = listOf(
            row(1, 1000, 140.0, 3, warm = true),
            row(1, 1000, 100.0, 5),
            row(2, 2000, 100.0, 5),
            row(2, 2000, 110.0, 2),
            row(3, 3000, 90.0, 12),
        )
        val pr = PersonalRecordCalculator.compute(rows)
        assertEquals(110.0, pr.heaviest!!.weightKg, 1e-9)
        // 90×12 → 126, beats 100×5 → 116.7 and 110×2 → 117.3
        assertEquals(126.0, pr.best1Rm!!.first, 1e-9)
        assertEquals(1080.0, pr.bestSetVolume!!.let { it.weightKg * it.reps }, 1e-9)
        // workout volumes: w1=500, w2=720, w3=1080
        assertEquals(1080.0, pr.bestWorkoutVolume!!.first, 1e-9)
        val at100 = pr.mostRepsByWeight.first { it.weightKg == 100.0 }
        assertEquals(5, at100.reps)
        assertEquals(1000L, at100.atMillis) // first time, not the repeat
    }

    @Test fun emptyHistory() {
        val pr = PersonalRecordCalculator.compute(emptyList())
        assertNull(pr.heaviest); assertNull(pr.best1Rm); assertTrue(pr.mostRepsByWeight.isEmpty())
    }

    @Test fun sessionsOnePointPerWorkout() {
        val pts = PersonalRecordCalculator.sessions(listOf(row(2, 2000, 50.0, 10), row(1, 1000, 40.0, 10), row(2, 2000, 60.0, 5)))
        assertEquals(listOf(1000L, 2000L), pts.map { it.atMillis })
        assertEquals(800.0, pts[1].volumeKg, 1e-9)
        assertEquals(60.0, pts[1].topWeightKg, 1e-9)
    }

    @Test fun newRecordsOnlyWhenBeatingHistory() {
        val history = listOf(row(1, 1000, 100.0, 5), row(2, 2000, 105.0, 5))
        assertEquals(listOf("Heaviest weight", "Best est. 1RM", "Most volume"), PersonalRecordCalculator.newRecords(history, 2))
        assertTrue(PersonalRecordCalculator.newRecords(listOf(row(1, 1000, 100.0, 5)), 1).isEmpty()) // first ever: no badges
        assertTrue(PersonalRecordCalculator.newRecords(history + row(3, 3000, 90.0, 3), 3).isEmpty())
    }

    @Test fun prefill() {
        val last = listOf(
            WorkoutSet(workoutExerciseId = 1, setIndex = 0, weightKg = 20.0, reps = 10, isWarmup = true),
            WorkoutSet(workoutExerciseId = 1, setIndex = 1, weightKg = 60.0, reps = 8),
            WorkoutSet(workoutExerciseId = 1, setIndex = 2, weightKg = 62.5, reps = 6),
        )
        assertEquals(listOf(60.0 to 8, 62.5 to 6), Prefill.fromLast(last, null, null))
        assertEquals(listOf(60.0 to 8, 62.5 to 6, 62.5 to 6), Prefill.fromLast(last, 3, 10))
        assertEquals(listOf(0.0 to 10, 0.0 to 10), Prefill.fromLast(emptyList(), 2, 10))
    }
}
