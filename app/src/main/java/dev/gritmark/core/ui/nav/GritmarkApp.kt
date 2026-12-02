package dev.gritmark.core.ui.nav

import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.gritmark.activity.ui.MoveScreen
import dev.gritmark.activity.ui.activityGraph
import dev.gritmark.nutrition.ui.EatScreen
import dev.gritmark.nutrition.ui.nutritionGraph
import dev.gritmark.plan.ui.planGraph
import dev.gritmark.progress.ProgressScreen
import dev.gritmark.settings.SettingsScreen
import dev.gritmark.today.TodayScreen
import dev.gritmark.workout.ui.TrainScreen
import dev.gritmark.workout.ui.workoutGraph
import kotlin.reflect.KClass

private data class Tab(val route: Any, val cls: KClass<*>, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(TodayRoute, TodayRoute::class, "Today", Icons.Filled.Today),
    Tab(TrainRoute, TrainRoute::class, "Train", Icons.Filled.FitnessCenter),
    Tab(MoveRoute, MoveRoute::class, "Move", Icons.AutoMirrored.Filled.DirectionsRun),
    Tab(EatRoute, EatRoute::class, "Eat", Icons.Filled.Restaurant),
    Tab(ProgressRoute, ProgressRoute::class, "Progress", Icons.Filled.ShowChart),
)

enum class ImportTarget { ROUTINES, PLAN, RUN_WORKOUTS, GPX }

@Composable
fun GritmarkNav(openSettingsAtStart: Boolean = false, openImportAtStart: ImportTarget? = null) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val onTab = tabs.any { t -> dest?.hasRoute(t.cls) == true }
    androidx.compose.runtime.LaunchedEffect(openSettingsAtStart) { if (openSettingsAtStart) nav.navigate(SettingsRoute) }
    // Reminder taps: open the right screen (or start today's planned session).
    val linkVm: dev.gritmark.core.remind.ReminderLinkViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        linkVm.links.pending.collect { p ->
            if (p == null) return@collect
            linkVm.links.pending.value = null
            val route = linkVm.resolve(p.first, p.second)
            // resolve() reads the database; navigation must happen on the main thread.
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { linkNavigate(nav, route) }
        }
    }
    androidx.compose.runtime.LaunchedEffect(openImportAtStart) {
        when (openImportAtStart) {
            ImportTarget.ROUTINES -> nav.navigate(dev.gritmark.workout.ui.RoutineImportRoute)
            ImportTarget.PLAN -> nav.navigate(dev.gritmark.plan.ui.PlanImportRoute)
            ImportTarget.RUN_WORKOUTS -> nav.navigate(dev.gritmark.activity.workout.RunWorkoutImportRoute)
            ImportTarget.GPX -> nav.navigate(dev.gritmark.activity.ui.RoutesRoute)
            null -> Unit
        }
    }

    Scaffold(
        bottomBar = {
            if (onTab) NavigationBar {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = dest?.hasRoute(t.cls) == true,
                        onClick = {
                            nav.navigate(t.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        // Edge-to-edge windows don't resize for the keyboard, so make room for it here: every
        // screen ends just above the keyboard (its bottom bars too, e.g. the rest timer), the way
        // adjustResize used to. The nav-bar part of the keyboard inset is already in [padding].
        NavHost(
            nav, startDestination = TodayRoute,
            modifier = Modifier.padding(padding)
                .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.ime.exclude(androidx.compose.foundation.layout.WindowInsets.navigationBars)),
        ) {
            val openSettings = { nav.navigate(SettingsRoute) }
            composable<TodayRoute> { TodayScreen(nav, openSettings) }
            composable<TrainRoute> { TrainScreen(nav, openSettings) }
            composable<MoveRoute> { MoveScreen(nav, openSettings) }
            composable<EatRoute> { EatScreen(nav, openSettings) }
            composable<ProgressRoute> { ProgressScreen(nav, openSettings) }
            composable<dev.gritmark.progress.MeasurementsRoute> { dev.gritmark.progress.MeasurementsScreen(nav) }
            composable<dev.gritmark.progress.MeasurementEditRoute> { dev.gritmark.progress.MeasurementEditScreen(nav) }
            composable<SettingsRoute> {
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    onFeedback = { nav.navigate(dev.gritmark.core.feedback.FeedbackRoute()) },
                    onReminders = { nav.navigate(dev.gritmark.settings.RemindersRoute) },
                    onCalendar = { nav.navigate(dev.gritmark.settings.CalendarSyncRoute) },
                )
            }
            composable<dev.gritmark.settings.RemindersRoute> { dev.gritmark.settings.RemindersScreen(onBack = { nav.popBackStack() }) }
            composable<dev.gritmark.settings.CalendarSyncRoute> { dev.gritmark.settings.CalendarSyncScreen(onBack = { nav.popBackStack() }) }
            composable<dev.gritmark.core.feedback.FeedbackRoute> { e ->
                dev.gritmark.core.feedback.FeedbackScreen(nav, e.toRoute<dev.gritmark.core.feedback.FeedbackRoute>().fromCrash)
            }
            workoutGraph(nav)
            nutritionGraph(nav)
            activityGraph(nav)
            planGraph(nav)
        }
    }
}

/** Opens a link target: tabs switch the way the bottom bar does, other screens are pushed. */
private fun linkNavigate(nav: androidx.navigation.NavController, route: Any) {
    if (tabs.any { it.route == route }) {
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    } else nav.navigate(route) { launchSingleTop = true }
}
