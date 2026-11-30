package dev.gritmark.today

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import dev.gritmark.core.ui.components.EmptyState
import dev.gritmark.core.ui.nav.TabTopBar

@Composable
fun TodayScreen(nav: NavController, onSettings: () -> Unit) {
    Scaffold(topBar = { TabTopBar("Today", onSettings) }) { p ->
        EmptyState("Welcome to Gritmark", "Your day at a glance will show up here.", Modifier.padding(p))
    }
}
