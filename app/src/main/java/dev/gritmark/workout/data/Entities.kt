package dev.gritmark.workout.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "exercises", indices = [Index("name")])
data class Exercise(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val primaryMuscle: String,
    val secondaryMuscles: List<String> = emptyList(),
    val equipment: String,
    val isCustom: Boolean = false,
    val archived: Boolean = false,
    /** Loaded on a bar that isn't "Barbell" equipment, e.g. a Smith machine (v13). */
    @ColumnInfo(defaultValue = "0") val usesBar: Boolean = false,
    /** This exercise's empty-bar weight in kg; null = the bar weight from Settings (v13). */
    val barKg: Double? = null,
)

@Entity(tableName = "routines")
data class Routine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val notes: String = "",
    val sortOrder: Int = 0,
)

@Entity(
    tableName = "routine_exercises",
    foreignKeys = [
        ForeignKey(Routine::class, ["id"], ["routineId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Exercise::class, ["id"], ["exerciseId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("routineId"), Index("exerciseId")],
)
data class RoutineExercise(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routineId: Long,
    val exerciseId: Long,
    val sortOrder: Int,
    val targetSets: Int = 3,
    val targetRepsMin: Int = 8,
    val targetRepsMax: Int = 12,
    val restSeconds: Int = 90,
    /** Done back-to-back with the next exercise; rest comes after the last one in the run (v7). */
    @ColumnInfo(defaultValue = "0") val supersetWithNext: Boolean = false,
    @ColumnInfo(defaultValue = "NONE") val progression: ProgressionRule = ProgressionRule.NONE,
    /** Weight jump in kg; null = default for the lift (lower/upper body) in the user's units. */
    val incrementKg: Double? = null,
    /** Starting weight for every set without its own (v11), in kg, or as a fraction of estimated 1RM. */
    val targetWeightKg: Double? = null,
    val targetPct1Rm: Double? = null,
    /** Automatic warm-ups (v13): null = off, "default" = the ramp from Settings, else a scheme like "bar×10, 60%×5". */
    val warmups: String? = null,
)

/** Optional per-set targets for a routine exercise; when absent, sets × rep range applies (v7). */
@Entity(
    tableName = "routine_set_targets",
    foreignKeys = [ForeignKey(RoutineExercise::class, ["id"], ["routineExerciseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("routineExerciseId")],
)
data class RoutineSetTarget(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routineExerciseId: Long,
    val setIndex: Int,
    val repsMin: Int,
    val repsMax: Int,
    val rpeMin: Double? = null,
    val rpeMax: Double? = null,
    val amrap: Boolean = false,
    val percentOfFirst: Double? = null,
    /** This set's starting weight (v11): kg, or a fraction of estimated 1RM. */
    val weightKg: Double? = null,
    val pct1Rm: Double? = null,
) {
    fun toTarget() = SetTarget(repsMin, repsMax, rpeMin, rpeMax, amrap, percentOfFirst, weightKg, pct1Rm)
}

/** A workout with [endedAt] == null is the one in progress (at most one). */
@Entity(tableName = "workouts", indices = [Index("startedAt")])
data class Workout(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val endedAt: Long? = null,
    val routineId: Long? = null,
    val name: String,
    val notes: String = "",
)

@Entity(
    tableName = "workout_exercises",
    foreignKeys = [
        ForeignKey(Workout::class, ["id"], ["workoutId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Exercise::class, ["id"], ["exerciseId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("workoutId"), Index("exerciseId")],
)
data class WorkoutExercise(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workoutId: Long,
    val exerciseId: Long,
    val sortOrder: Int,
    val notes: String = "",
    val restSeconds: Int = 90,
    /** Copied from the routine when started (v7). */
    @ColumnInfo(defaultValue = "0") val supersetWithNext: Boolean = false,
    /** Progression advice shown under the exercise, e.g. "+2.5 kg: you hit 12, 12, 12". */
    @ColumnInfo(defaultValue = "") val suggestion: String = "",
    /** Two sessions without progress: offer a deload. */
    @ColumnInfo(defaultValue = "0") val deloadSuggested: Boolean = false,
    /** Last time's weights, so a suggestion can be undone ("kg,kg,kg"). */
    @ColumnInfo(defaultValue = "") val previousWeights: String = "",
    /** Copied from the routine (v13): warm-ups are added automatically and redone when set 1's weight changes. */
    val warmups: String? = null,
)

@Entity(
    tableName = "workout_sets",
    foreignKeys = [ForeignKey(WorkoutExercise::class, ["id"], ["workoutExerciseId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("workoutExerciseId")],
)
data class WorkoutSet(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workoutExerciseId: Long,
    val setIndex: Int,
    val weightKg: Double = 0.0,
    val reps: Int = 0,
    val rpe: Double? = null,
    val isWarmup: Boolean = false,
    /** Null until the set is ticked off. */
    val completedAt: Long? = null,
    /** Target from the routine, e.g. "5 @8–9" or "8+ · 88%" (v7). */
    val targetLabel: String? = null,
    @ColumnInfo(defaultValue = "0") val amrap: Boolean = false,
)

data class RoutineExerciseWithExercise(
    @Embedded val item: RoutineExercise,
    @Relation(parentColumn = "exerciseId", entityColumn = "id") val exercise: Exercise,
    @Relation(parentColumn = "id", entityColumn = "routineExerciseId") val setTargets: List<RoutineSetTarget> = emptyList(),
) {
    val targets: List<SetTarget> get() = Progression.targets(item.targetSets, item.targetRepsMin, item.targetRepsMax, setTargets.sortedBy { it.setIndex }.map { it.toTarget() })
}

data class WorkoutExerciseWithSets(
    @Embedded val item: WorkoutExercise,
    @Relation(parentColumn = "exerciseId", entityColumn = "id") val exercise: Exercise,
    @Relation(parentColumn = "id", entityColumn = "workoutExerciseId") val sets: List<WorkoutSet>,
)

data class WorkoutFull(
    @Embedded val workout: Workout,
    @Relation(entity = WorkoutExercise::class, parentColumn = "id", entityColumn = "workoutId")
    val exercises: List<WorkoutExerciseWithSets>,
) {
    val ordered: List<WorkoutExerciseWithSets>
        get() = exercises.sortedBy { it.item.sortOrder }.map { e -> e.copy(sets = e.sets.sortedBy { it.setIndex }) }
}

/** One completed set joined with its workout's start time; used for history, PRs and charts. */
data class ExerciseSetRow(
    val workoutId: Long,
    val workoutStartedAt: Long,
    val weightKg: Double,
    val reps: Int,
    val isWarmup: Boolean,
    val setIndex: Int,
)

/** Summary row for the history list. */
data class WorkoutSummary(
    val id: Long,
    val routineId: Long?,
    val name: String,
    val startedAt: Long,
    val endedAt: Long?,
    val exerciseCount: Int,
    val setCount: Int,
    val volumeKg: Double,
)
