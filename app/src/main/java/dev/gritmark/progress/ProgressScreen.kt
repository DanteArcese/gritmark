package dev.gritmark.progress

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.gritmark.core.ui.components.EmptyState
import dev.gritmark.core.ui.nav.TabTopBar

@Composable
fun ProgressScreen(onSettings: () -> Unit) {
    Scaffold(topBar = { TabTopBar("Progress", onSettings) }) { p ->
        EmptyState("No progress yet", "Charts and trends arrive in Milestone 5.", Modifier.padding(p))
    }
}
