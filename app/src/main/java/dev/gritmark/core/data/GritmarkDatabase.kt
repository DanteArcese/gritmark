package dev.gritmark.core.data

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import dev.gritmark.core.body.BodyWeightDao
import dev.gritmark.core.body.BodyWeightEntry
import dev.gritmark.workout.data.Exercise
import dev.gritmark.workout.data.ExerciseDao
import dev.gritmark.workout.data.Routine
import dev.gritmark.workout.data.RoutineDao
import dev.gritmark.workout.data.RoutineExercise
import dev.gritmark.workout.data.Workout
import dev.gritmark.workout.data.WorkoutDao
import dev.gritmark.workout.data.WorkoutExercise
import dev.gritmark.workout.data.WorkoutSet

/**
 * Single app database. Bump [version] and add a Migration (or an AutoMigration) for every
 * schema change; schemas are exported to app/schemas and checked in.
 */
@Database(
    entities = [
        BodyWeightEntry::class,
        // Strength (v2)
        Exercise::class, Routine::class, RoutineExercise::class,
        Workout::class, WorkoutExercise::class, WorkoutSet::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
    ],
)
@TypeConverters(Converters::class)
abstract class GritmarkDatabase : RoomDatabase() {
    abstract fun bodyWeightDao(): BodyWeightDao
    abstract fun exerciseDao(): ExerciseDao
    abstract fun routineDao(): RoutineDao
    abstract fun workoutDao(): WorkoutDao
}
