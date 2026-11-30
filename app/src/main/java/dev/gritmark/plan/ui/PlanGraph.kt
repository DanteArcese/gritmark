package dev.gritmark.plan.ui

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

fun NavGraphBuilder.planGraph(nav: NavController) {
    composable<PlansRoute> { PlansScreen(nav) }
    composable<PlanEditRoute> { PlanEditScreen(nav) }
    composable<PlanSessionEditRoute> { PlanSessionEditScreen(nav) }
    composable<PlanWeekRoute> { PlanWeekScreen(nav) }
    composable<PlanImportRoute> { PlanImportScreen(nav) }
}
