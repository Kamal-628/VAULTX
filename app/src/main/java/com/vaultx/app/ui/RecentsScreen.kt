package com.vaultx.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vaultx.app.data.DocumentWithFiles
import com.vaultx.app.data.SearchEngine
import com.vaultx.app.data.VaultRepository

@Composable
fun RecentsScreen(
    items: List<DocumentWithFiles>,
    repository: VaultRepository,
    isGrid: Boolean,
    onToggleViewMode: () -> Unit,
    onBack: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onClearRecents: () -> Unit,
    onPickGallery: () -> Unit,
    onPickFiles: () -> Unit,
    flagSecureEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    var confirmClear by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Recently Opened", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Text(
                    text = if (items.size == 1) "1 recent document" else "${items.size} recent documents",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = TextMuted
                )
            }
            ViewModeToggleButton(isGrid = isGrid, onToggle = onToggleViewMode)
            if (items.isNotEmpty()) {
                IconButton(onClick = { confirmClear = true }) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear history", tint = TextMuted)
                }
            }
        }

        DocumentCollectionList(
            items = items,
            repository = repository,
            isGrid = isGrid,
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 104.dp),
            subtitleFor = { doc ->
                val rel = SearchEngine.relativeTimeLabel(doc.document.lastAccessedAt)
                if (rel.isNotEmpty()) "Opened $rel" else null
            },
            emptyContent = {
                EmptyOrganizerCard(
                    title = "No recent history",
                    subtitle = "Documents you open will show up here for fast one-tap access.",
                    onPickGallery = onPickGallery,
                    onPickFiles = onPickFiles
                )
            },
            onOpenDocument = onOpenDocument,
            onToggleFavorite = onToggleFavorite
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = SurfaceDark,
            title = {
                ProtectDialogWindow(flagSecureEnabled)
                Text("Clear recently opened?", color = TextPrimary)
            },
            text = {
                Text(
                    "This clears only your recent-access history. All saved documents stay in VAULTX.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmClear = false
                    onClearRecents()
                }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            }
        )
    }
}
