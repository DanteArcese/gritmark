package dev.gritmark.core.data

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import dev.gritmark.activity.data.Activity
import dev.gritmark.activity.data.ActivityDao
import dev.gritmark.activity.data.BestEffort
import dev.gritmark.activity.data.PlannedRoute
import dev.gritmark.activity.data.PlannedRouteDao
import dev.gritmark.activity.data.TrackPoint
import dev.gritmark.core.body.BodyWeightDao
import dev.gritmark.plan.data.PlanDao
import dev.gritmark.plan.data.PlanMark
import dev.gritmark.plan.data.PlanSession
import dev.gritmark.plan.data.TrainingPlan
import dev.gritmark.core.body.BodyWeightEntry
import dev.gritmark.nutrition.data.DiaryEntry
import dev.gritmark.nutrition.data.Food
import dev.gritmark.nutrition.data.FoodNutrient
import dev.gritmark.nutrition.data.NutrientTarget
import dev.gritmark.nutrition.data.NutritionDao
import dev.gritmark.nutrition.data.Recipe
import dev.gritmark.nutrition.data.RecipeIngredient
import dev.gritmark.nutrition.data.SavedMeal
import dev.gritmark.nutrition.data.SavedMealItem
import dev.gritmark.nutrition.data.ServingSize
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
        // Nutrition (v3)
        Food::class, FoodNutrient::class, ServingSize::class, Recipe::class, RecipeIngredient::class,
        DiaryEntry::class, SavedMeal::class, SavedMealItem::class, NutrientTarget::class,
        // Activities (v4)
        Activity::class, TrackPoint::class, BestEffort::class,
        // Route planning (v5)
        PlannedRoute::class,
        // Training plans (v6)
        TrainingPlan::class, PlanSession::class, PlanMark::class,
        // Lifting progression (v7)
        dev.gritmark.workout.data.RoutineSetTarget::class,
        // Structured runs (v9)
        dev.gritmark.activity.workout.RunWorkout::class,
        // Body measurements (v10)
        dev.gritmark.core.body.BodyMeasurement::class,
        // Calendar sync (v14)
        dev.gritmark.plan.calendar.CalendarEventLink::class,
    ],
    version = 15,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        // Target weights on routine exercises and set targets
        AutoMigration(from = 10, to = 11),
        // Indoor / treadmill activities
        AutoMigration(from = 11, to = 12),
        // Automatic warm-ups; bar weight per exercise
        AutoMigration(from = 12, to = 13),
        // Calendar event ids written by plan sync
        AutoMigration(from = 13, to = 14),
        // Plan run sessions: planned time / distance
        AutoMigration(from = 14, to = 15),
    ],
)
@TypeConverters(Converters::class)
abstract class GritmarkDatabase : RoomDatabase() {
    abstract fun bodyWeightDao(): BodyWeightDao
    abstract fun bodyMeasurementDao(): dev.gritmark.core.body.BodyMeasurementDao
    abstract fun exerciseDao(): ExerciseDao
    abstract fun routineDao(): RoutineDao
    abstract fun workoutDao(): WorkoutDao
    abstract fun nutritionDao(): NutritionDao
    abstract fun activityDao(): ActivityDao
    abstract fun plannedRouteDao(): PlannedRouteDao
    abstract fun planDao(): PlanDao
    abstract fun runWorkoutDao(): dev.gritmark.activity.workout.RunWorkoutDao
    abstract fun calendarEventDao(): dev.gritmark.plan.calendar.CalendarEventDao
}
