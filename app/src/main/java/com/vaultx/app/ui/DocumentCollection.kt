package com.vaultx.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.DocumentWithFiles
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.data.readableSize

@Composable
fun ViewModeToggleButton(
    isGrid: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(onClick = onToggle, modifier = modifier) {
        Icon(
            imageVector = if (isGrid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
            contentDescription = if (isGrid) "Switch to list view" else "Switch to grid view",
            tint = TextPrimary
        )
    }
}

@Composable
fun DocumentGridCard(
    item: DocumentWithFiles,
    repository: VaultRepository,
    subtitleOverride: String? = null,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visual = categoryVisual(item.document.category)
    val badgeText = when {
        item.isTwoSided -> "2 sides"
        item.isPdf -> "PDF"
        item.files.size > 1 -> "${item.files.size}p"
        else -> null
    }

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        accentGlow = visual.tint,
        surfaceStart = visual.gradientStart,
        surfaceEnd = visual.gradientEnd,
        onClick = onOpen
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.25f)
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            ) {
                StoredFileThumbnail(
                    file = item.coverFile,
                    repository = repository,
                    category = item.document.category,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0x38000000), Color.Transparent, Color(0xB806060C))
                            )
                        )
                )
                if (badgeText != null) {
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = Color(0xCC090912),
                        border = BorderStroke(0.6.dp, visual.tint.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(36.dp)
                ) {
                    Icon(
                        imageVector = if (item.document.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = "Toggle favorite",
                        tint = if (item.document.isFavorite) AccentAmber else Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.document.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    shape = CircleShape,
                    color = visual.tint.copy(alpha = if (VXColors.isDark) 0.22f else 0.14f),
                    border = BorderStroke(0.6.dp, visual.tint.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = DocumentCategories.displayLabel(item.document.category),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (VXColors.isDark) Color.White.copy(alpha = 0.94f) else visual.tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = subtitleOverride ?: readableSize(item.totalBytes),
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = TextMuted.copy(alpha = 0.92f),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun DocumentCollectionList(
    items: List<DocumentWithFiles>,
    repository: VaultRepository,
    isGrid: Boolean,
    contentPadding: PaddingValues = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 104.dp),
    subtitleFor: ((DocumentWithFiles) -> String?)? = null,
    headerContent: (@Composable () -> Unit)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
    onOpenDocument: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (headerContent != null) {
            item(key = "__header__") { headerContent() }
        }
        if (items.isEmpty()) {
            if (emptyContent != null) {
                item(key = "__empty__") { emptyContent() }
            }
        } else if (isGrid) {
            items(items.chunked(2), key = { pair -> "grid_${pair.joinToString("_") { it.document.id }}" }) { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    pair.forEach { doc ->
                        DocumentGridCard(
                            item = doc,
                            repository = repository,
                            subtitleOverride = subtitleFor?.invoke(doc),
                            onOpen = { onOpenDocument(doc.document.id) },
                            onToggleFavorite = { onToggleFavorite(doc.document.id) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        } else {
            items(items, key = { it.document.id }) { doc ->
                DocumentCardRow(
                    item = doc,
                    repository = repository,
                    subtitleOverride = subtitleFor?.invoke(doc),
                    onOpen = { onOpenDocument(doc.document.id) },
                    onToggleFavorite = { onToggleFavorite(doc.document.id) }
                )
            }
        }
    }
}

/**
 * Shares one or more stored documents via scoped FileProvider content:// URIs.
 * Never exposes internal private file paths.
 */
suspend fun shareDocumentsViaFileProvider(
    context: Context,
    repository: VaultRepository,
    chooserTitle: String,
    files: List<VaultDocumentFile>,
    onError: (String) -> Unit
) {
    if (files.isEmpty()) {
        onError("No files available to share.")
        return
    }
    try {
        val uriMimePairs: List<Pair<Uri, String>> = repository.prepareShareUris(files)
        val uris = ArrayList(uriMimePairs.map { it.first })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = uriMimePairs[0].second
                putExtra(Intent.EXTRA_STREAM, uris[0])
                clipData = ClipData.newUri(context.contentResolver, chooserTitle, uris[0])
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            val commonMime = if (uriMimePairs.all { it.second.startsWith("image/") }) "image/*" else "*/*"
            val clip = ClipData.newUri(context.contentResolver, chooserTitle, uris[0])
            for (i in 1 until uris.size) {
                clip.addItem(ClipData.Item(uris[i]))
            }
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = commonMime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    } catch (e: Exception) {
        onError(e.message ?: "Unable to share right now.")
    }
}
