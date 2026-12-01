package dev.gritmark.workout.ui

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

fun NavGraphBuilder.workoutGraph(nav: NavController) {
    composable<ExerciseLibraryRoute> { ExerciseLibraryScreen(nav) }
    composable<dev.gritmark.workout.history.HistoryImportRoute> { dev.gritmark.workout.history.HistoryImportScreen(nav) }
    composable<ExerciseEditRoute> { ExerciseEditScreen(nav) }
    composable<ExerciseDetailRoute> { ExerciseDetailScreen(nav) }
    composable<RoutineEditRoute> { RoutineEditScreen(nav) }
    composable<LiveWorkoutRoute> { LiveWorkoutScreen(nav) }
    composable<WorkoutEditRoute> { LiveWorkoutScreen(nav) }
    composable<SwapExerciseRoute> { SwapExerciseScreen(nav) }
    composable<WorkoutHistoryRoute> { WorkoutHistoryScreen(nav) }
    composable<WorkoutDetailRoute> { WorkoutDetailScreen(nav) }
    composable<RoutineImportRoute> { RoutineImportScreen(nav) }
    composable<RoutineExerciseEditRoute> { RoutineExerciseEditScreen(nav) }
}
