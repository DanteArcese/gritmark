package dev.gritmark.workout.ui

import kotlinx.serialization.Serializable

/** pickForRoutine / pickForWorkout > 0 turns the library into a picker that adds to that item. */
@Serializable data class ExerciseLibraryRoute(val pickForRoutine: Long = 0, val pickForWorkout: Long = 0)
@Serializable data class ExerciseEditRoute(val id: Long = 0)
@Serializable data class ExerciseDetailRoute(val id: Long)
@Serializable data class RoutineEditRoute(val id: Long)
@Serializable object LiveWorkoutRoute
/** The live-workout editor on a finished workout (fix mistakes, or fill in a past one). */
@Serializable data class WorkoutEditRoute(val id: Long)
@Serializable object WorkoutHistoryRoute
@Serializable data class WorkoutDetailRoute(val id: Long)
