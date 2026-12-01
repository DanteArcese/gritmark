package dev.gritmark.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import dev.gritmark.workout.data.ImportMode
import dev.gritmark.workout.data.ImportStatus
import dev.gritmark.workout.data.ItemPreview

/** "New" / "Update" / "Unchanged" badge (#16). */
@Composable
fun StatusBadge(status: ImportStatus, mode: ImportMode = ImportMode.UPDATE) {
    val text = if (status != ImportStatus.NEW && mode == ImportMode.COPY) "New copy" else status.title
    val color = when {
        text == "Update" -> MaterialTheme.colorScheme.tertiaryContainer
        text == "Unchanged" -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    AssistChip(onClick = {}, label = { Text(text) }, colors = AssistChipDefaults.assistChipColors(containerColor = color))
}

/** Badge, what changes, and (for items that already exist) Update / Copy for this one item. */
@Composable
fun PreviewStatus(p: ItemPreview?, mode: ImportMode, onMode: (ImportMode) -> Unit) {
    p ?: return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusBadge(p.status, mode)
            if (p.status != ImportStatus.NEW) {
                FilterChip(mode == ImportMode.UPDATE, { onMode(ImportMode.UPDATE) }, { Text("Update") })
                FilterChip(mode == ImportMode.COPY, { onMode(ImportMode.COPY) }, { Text("Copy") })
            }
        }
        if (mode == ImportMode.UPDATE) p.changes.take(8).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
        if (mode == ImportMode.UPDATE && p.changes.size > 8) Text("…and ${p.changes.size - 8} more", style = MaterialTheme.typography.bodySmall)
    }
}

/** Default for everything in the file: update what exists, or import everything as new copies. */
@Composable
fun ImportModeRow(mode: ImportMode, onMode: (ImportMode) -> Unit) {
    Column {
        Text("Items with a name you already have:", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(mode == ImportMode.UPDATE, { onMode(ImportMode.UPDATE) }, { Text("Update existing") })
            FilterChip(mode == ImportMode.COPY, { onMode(ImportMode.COPY) }, { Text("Import as new copies") })
        }
    }
}
