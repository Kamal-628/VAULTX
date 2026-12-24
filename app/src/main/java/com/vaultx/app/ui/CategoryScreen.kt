package com.vaultx.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.DocumentWithFiles
import com.vaultx.app.data.VaultRepository

@Composable
fun CategoryScreen(
    category: String,
    items: List<DocumentWithFiles>,
    isGrid: Boolean,
    repository: VaultRepository,
    onToggleViewMode: () -> Unit,
    onBack: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onPickGallery: () -> Unit,
    onPickFiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        VaultLargeHeader(
            title = DocumentCategories.displayLabel(category),
            backLabel = "Back",
            onBack = onBack,
            trailing = {
                if (items.isNotEmpty()) {
                    ViewModeToggleButton(isGrid = isGrid, onToggle = onToggleViewMode)
                }
                IconButton(onClick = onPickGallery) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add to $category", tint = VXColors.accentBlue, modifier = Modifier.size(28.dp))
                }
            }
        )

        DocumentCollectionList(
            items = items,
            repository = repository,
            isGrid = isGrid,
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 104.dp),
            emptyContent = {
                EmptyOrganizerCard(
                    title = "No ${DocumentCategories.displayLabel(category)} yet",
                    subtitle = "Import photos from your Gallery or pick a PDF to save under ${DocumentCategories.displayLabel(category)}.",
                    onPickGallery = onPickGallery,
                    onPickFiles = onPickFiles
                )
            },
            onOpenDocument = onOpenDocument,
            onToggleFavorite = onToggleFavorite
        )
    }
}
