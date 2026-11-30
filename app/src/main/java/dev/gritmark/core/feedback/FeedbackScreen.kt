package dev.gritmark.core.feedback

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.navigation.NavController
import dev.gritmark.BuildConfig
import dev.gritmark.core.ui.nav.BackTopBar
import kotlinx.serialization.Serializable

@Serializable data class FeedbackRoute(val fromCrash: Boolean = false)

@Composable
fun FeedbackScreen(nav: NavController, fromCrash: Boolean) {
    val context = LocalContext.current
    val crash = remember { CrashLog.read(context) }
    var kind by remember { mutableStateOf(if (fromCrash) FeedbackLink.Kind.BUG else FeedbackLink.Kind.BUG) }
    var summary by remember { mutableStateOf(if (fromCrash) "App closed unexpectedly" else "") }
    var details by remember { mutableStateOf("") }
    var includeDevice by remember { mutableStateOf(true) }
    var includeCrash by remember { mutableStateOf(crash != null) }
    var showCrash by remember { mutableStateOf(false) }

    Scaffold(topBar = { BackTopBar("Send feedback", { nav.popBackStack() }) }) { p ->
        Column(
            Modifier.fillMaxSize().padding(p).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FeedbackLink.Kind.entries.forEach { k -> FilterChip(kind == k, { kind = k }, { Text(k.title) }) }
            }
            OutlinedTextField(summary, { summary = it }, label = { Text("Summary") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                details, { details = it },
                label = { Text(if (kind == FeedbackLink.Kind.BUG) "What happened? What did you expect?" else "What would you like?") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
            )
            CheckRow("Include app version and phone model", includeDevice) { includeDevice = it }
            if (crash != null) {
                CheckRow("Include the last crash report", includeCrash) { includeCrash = it }
                TextButton(onClick = { showCrash = !showCrash }) { Text(if (showCrash) "Hide crash report" else "Show what will be sent") }
                if (showCrash) Text(crash.take(1500), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            }
            Text(
                "This opens GitHub in your browser with the issue filled in, so you can review it and submit. " +
                    "Issues are public: don't include food logs, routes or body data.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                enabled = summary.isNotBlank() || details.isNotBlank(),
                onClick = {
                    val url = FeedbackLink.build(
                        BuildConfig.UPDATE_REPO, kind, summary.trim(), details.trim(),
                        if (includeDevice) CrashLog.deviceInfo() else null,
                        if (includeCrash) crash else null,
                    )
                    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                    if (includeCrash) CrashLog.clear(context)
                    nav.popBackStack()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Continue on GitHub") }
        }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
