package dev.gritmark.activity.ui

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import dev.gritmark.activity.workout.runWorkoutGraph

fun NavGraphBuilder.activityGraph(nav: NavController) {
    composable<RecordingRoute> { RecordingScreen(nav) }
    composable<ActivityDetailRoute> { ActivityDetailScreen(nav) }
    composable<PersonalBestsRoute> { PersonalBestsScreen(nav) }
    composable<RoutesRoute> { RoutesScreen(nav) }
    composable<dev.gritmark.activity.goal.RunningGoalRoute> { dev.gritmark.activity.goal.RunningGoalScreen(nav) }
    composable<RoutePlannerRoute> { RoutePlannerScreen(nav) }
    runWorkoutGraph(nav)
    composable<ManualActivityRoute> { ManualActivityScreen(nav) }
}
