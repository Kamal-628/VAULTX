package com.vaultx.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.DocumentWithFiles
import com.vaultx.app.data.SearchEngine
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.data.readableSize
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import kotlin.math.min

@Composable
fun DocumentDetailDialog(
    item: DocumentWithFiles,
    repository: VaultRepository,
    flagSecureEnabled: Boolean = true,
    onClose: () -> Unit,
    onToggleFavorite: () -> Unit,
    onUpdateMeta: (String, String, String) -> Unit,
    onAddBackSide: (android.net.Uri) -> Unit,
    onBeforeExternalIntent: () -> Unit = {},
    onShareError: (String) -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ordered = item.orderedFiles
    var showEdit by rememberSaveable(item.document.id) { mutableStateOf(false) }
    var showInfo by rememberSaveable(item.document.id) { mutableStateOf(false) }
    var showDelete by rememberSaveable(item.document.id) { mutableStateOf(false) }
    var showShareChooser by rememberSaveable(item.document.id) { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var flipped by rememberSaveable(item.document.id) { mutableStateOf(false) }
    var activeFileIndex by rememberSaveable(item.document.id) { mutableIntStateOf(0) }
    var activePdfPage by rememberSaveable(item.document.id) { mutableIntStateOf(0) }
    var pdfPageCount by remember(item.document.id) { mutableIntStateOf(1) }
    var zoomTargetFile by remember { mutableStateOf<VaultDocumentFile?>(null) }

    val backPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onAddBackSide(uri)
    }

    val safeIndex = activeFileIndex.coerceIn(0, (ordered.size - 1).coerceAtLeast(0))
    val activeFile = if (item.isTwoSided) {
        if (flipped) item.backFile else item.frontFile
    } else {
        ordered.getOrNull(safeIndex)
    }

    val canAddBackSide = ordered.size == 1 && activeFile?.mime?.startsWith("image/") == true

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        ProtectDialogWindow(flagSecureEnabled)
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Ink
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.document.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${DocumentCategories.displayLabel(item.document.category)} · ${readableSize(item.totalBytes)}",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = TextMuted,
                            maxLines = 1
                        )
                    }
                    AnimatedFavoriteIconButton(
                        isFavorite = item.document.isFavorite,
                        onClick = onToggleFavorite,
                        activeTint = AccentAmber,
                        inactiveTint = TextMuted
                    )
                    if (sharing) {
                        Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = AccentBlue)
                        }
                    } else {
                        IconButton(
                            onClick = {
                                if (ordered.size > 1) {
                                    showShareChooser = true
                                } else if (activeFile != null) {
                                    scope.launch {
                                        sharing = true
                                        onBeforeExternalIntent()
                                        shareDocumentsViaFileProvider(
                                            context = context,
                                            repository = repository,
                                            chooserTitle = "Share ${item.document.title}",
                                            files = listOf(activeFile),
                                            onError = onShareError
                                        )
                                        sharing = false
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share", tint = TextPrimary)
                        }
                    }
                    IconButton(onClick = { showInfo = true }) {
                        Icon(Icons.Rounded.Info, contentDescription = "Document info", tint = TextPrimary)
                    }
                    IconButton(onClick = { showEdit = true }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = TextPrimary)
                    }
                    IconButton(onClick = { showDelete = true }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = DangerRed)
                    }
                }
                HorizontalDivider(color = OutlineSubtle)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (item.isTwoSided && item.frontFile != null && item.backFile != null) {
                        val angle by animateFloatAsState(
                            targetValue = if (flipped) 180f else 0f,
                            animationSpec = tween(420),
                            label = "DocCardFlip"
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(256.dp)
                                .graphicsLayer {
                                    rotationY = angle
                                    cameraDistance = 14f * density
                                }
                                .clip(RoundedCornerShape(22.dp))
                                .border(1.dp, OutlineSubtle, RoundedCornerShape(22.dp))
                                .clickable { flipped = !flipped }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { rotationY = if (angle > 90f) 180f else 0f }
                            ) {
                                val shown = if (angle > 90f) item.backFile!! else item.frontFile!!
                                StoredFileThumbnail(
                                    file = shown,
                                    repository = repository,
                                    category = item.document.category,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xCC0D1119),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        text = if (angle > 90f) "BACK" else "FRONT",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF8ABFFF),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            QuickPillButton(
                                label = if (flipped) "Show Front" else "Flip to Back",
                                icon = Icons.Rounded.Flip,
                                onClick = { flipped = !flipped },
                                modifier = Modifier.weight(1f)
                            )
                            QuickPillButton(
                                label = "Full Zoom",
                                icon = Icons.Rounded.Fullscreen,
                                onClick = { zoomTargetFile = activeFile },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else if (activeFile != null) {
                        InlinePageViewer(
                            file = activeFile,
                            page = activePdfPage,
                            repository = repository,
                            onPageCount = { pdfPageCount = it },
                            onOpenFullscreen = { zoomTargetFile = activeFile },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(380.dp)
                        )

                        if (activeFile.mime == "application/pdf" && pdfPageCount > 1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                IconButton(
                                    onClick = { activePdfPage = (activePdfPage - 1).coerceAtLeast(0) },
                                    enabled = activePdfPage > 0
                                ) {
                                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous page")
                                }
                                Text(
                                    text = "Page ${activePdfPage + 1} / $pdfPageCount",
                                    style = MaterialTheme.typography.labelLarge.tabular(),
                                    color = TextPrimary
                                )
                                IconButton(
                                    onClick = { activePdfPage = (activePdfPage + 1).coerceAtMost(pdfPageCount - 1) },
                                    enabled = activePdfPage < pdfPageCount - 1
                                ) {
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next page")
                                }
                            }
                        } else if (ordered.size > 1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                IconButton(
                                    onClick = { activeFileIndex = (safeIndex - 1).coerceAtLeast(0); activePdfPage = 0 },
                                    enabled = safeIndex > 0
                                ) {
                                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous file")
                                }
                                Text(
                                    text = "Item ${safeIndex + 1} / ${ordered.size}",
                                    style = MaterialTheme.typography.labelLarge.tabular(),
                                    color = TextPrimary
                                )
                                IconButton(
                                    onClick = { activeFileIndex = (safeIndex + 1).coerceAtMost(ordered.lastIndex); activePdfPage = 0 },
                                    enabled = safeIndex < ordered.lastIndex
                                ) {
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next file")
                                }
                            }
                        }

                        if (canAddBackSide) {
                            OutlinedButton(
                                onClick = {
                                    onBeforeExternalIntent()
                                    backPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Add Back Side")
                            }
                        }
                    }

                    if (item.document.note.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = CardDark,
                            border = BorderStroke(1.dp, OutlineSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text("Note", style = MaterialTheme.typography.labelMedium, color = TextMuted)
                                Text(item.document.note, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                            }
                        }
                    }
                }
            }
        }
    }

    zoomTargetFile?.let { file ->
        FullscreenZoomViewer(
            title = item.document.title,
            file = file,
            initialPage = if (file.mime == "application/pdf") activePdfPage else 0,
            repository = repository,
            flagSecureEnabled = flagSecureEnabled,
            onDismiss = { zoomTargetFile = null }
        )
    }

    if (showEdit) {
        EditDocumentDialog(
            initialTitle = item.document.title,
            initialCategory = item.document.category,
            initialNote = item.document.note,
            flagSecureEnabled = flagSecureEnabled,
            onDismiss = { showEdit = false },
            onSave = { title, category, note ->
                onUpdateMeta(title, category, note)
                showEdit = false
            }
        )
    }

    if (showInfo) {
        val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
        val allEncrypted = item.files.isNotEmpty() && item.files.all { it.isEncrypted }
        val someEncrypted = item.files.any { it.isEncrypted }
        AlertDialog(
            onDismissRequest = { showInfo = false },
            containerColor = SurfaceDark,
            title = {
                ProtectDialogWindow(flagSecureEnabled)
                Text("Document Info", color = TextPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InfoRow("Name", item.document.title)
                    InfoRow("Category", DocumentCategories.displayLabel(item.document.category))
                    InfoRow(
                        "Type",
                        when {
                            item.isTwoSided -> "Front + Back card"
                            item.isPdf -> "PDF document"
                            item.files.size > 1 -> "${item.files.size} pages"
                            else -> "Single image"
                        }
                    )
                    InfoRow("Files", item.files.size.toString())
                    InfoRow("Size", readableSize(item.totalBytes))
                    InfoRow(
                        "Storage",
                        when {
                            allEncrypted -> "Encrypted (AES-256-GCM)"
                            someEncrypted -> "Mixed (re-toggle Privacy Mode)"
                            else -> "App-private local"
                        }
                    )
                    InfoRow("Added", dateFormat.format(Date(item.document.createdAt)))
                    if (item.document.lastAccessedAt > 0L) {
                        InfoRow("Last opened", SearchEngine.relativeTimeLabel(item.document.lastAccessedAt))
                    }
                    if (item.document.note.isNotBlank()) {
                        InfoRow("Note", item.document.note)
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showInfo = false }) { Text("Done") }
            }
        )
    }

    if (showDelete) {
        DeleteConfirmDialog(
            title = item.document.title,
            flagSecureEnabled = flagSecureEnabled,
            onDismiss = { showDelete = false },
            onConfirm = {
                showDelete = false
                onDelete()
            }
        )
    }

    if (showShareChooser) {
        AlertDialog(
            onDismissRequest = { showShareChooser = false },
            containerColor = SurfaceDark,
            title = {
                ProtectDialogWindow(flagSecureEnabled)
                Text("Share ${item.document.title}", color = TextPrimary)
            },
            text = {
                Text(
                    "Choose whether to share only the visible side/page or all ${ordered.size} files using a temporary secure link.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted
                )
            },
            confirmButton = {
                Button(onClick = {
                    showShareChooser = false
                    scope.launch {
                        sharing = true
                        onBeforeExternalIntent()
                        shareDocumentsViaFileProvider(
                            context = context,
                            repository = repository,
                            chooserTitle = "Share ${item.document.title}",
                            files = ordered,
                            onError = onShareError
                        )
                        sharing = false
                    }
                }) { Text("Share all (${ordered.size})") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showShareChooser = false
                    val single = activeFile ?: return@TextButton
                    scope.launch {
                        sharing = true
                        onBeforeExternalIntent()
                        shareDocumentsViaFileProvider(
                            context = context,
                            repository = repository,
                            chooserTitle = "Share ${item.document.title}",
                            files = listOf(single),
                            onError = onShareError
                        )
                        sharing = false
                    }
                }) { Text(if (item.isTwoSided) (if (flipped) "Back only" else "Front only") else "Current only") }
            }
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = TextMuted, modifier = Modifier.padding(end = 12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun InlinePageViewer(
    file: VaultDocumentFile,
    page: Int,
    repository: VaultRepository,
    onPageCount: (Int) -> Unit,
    onOpenFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    var state by remember(file.id, page) { mutableStateOf<Triple<Boolean, Bitmap?, String?>>(Triple(false, null, null)) }
    LaunchedEffect(file.id, page) {
        runCatching { repository.renderPage(file, page, width = 1200) }
            .onSuccess { (bmp, count) ->
                onPageCount(count)
                state = Triple(true, bmp, null)
            }
            .onFailure { err ->
                state = Triple(true, null, err.message ?: "Unable to preview this file.")
            }
    }

    val (loaded, bmp, error) = state
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(CardDark)
            .border(1.dp, OutlineSubtle, RoundedCornerShape(20.dp))
            .clickable(enabled = bmp != null, onClick = onOpenFullscreen),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(
            targetState = when {
                bmp != null -> 2
                !loaded -> 1
                else -> 0
            },
            animationSpec = tween(VaultXMotion.SMALL_MS),
            label = "DocumentPreviewCrossfade"
        ) { mode ->
            when (mode) {
                2 -> bmp?.let { decoded ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        Image(
                            bitmap = decoded.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize().padding(8.dp),
                            contentScale = ContentScale.Fit
                        )
                        Surface(
                            shape = CircleShape,
                            color = Color(0xCC0D1119),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Fullscreen, contentDescription = null, tint = Color(0xFF8ABFFF), modifier = Modifier.size(16.dp))
                                Text("Zoom", style = MaterialTheme.typography.labelMedium, color = Color.White)
                            }
                        }
                    }
                }
                1 -> ShimmerPlaceholder(modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(20.dp))
                else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = error ?: "Preview unavailable",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DangerRed,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FullscreenZoomViewer(
    title: String,
    file: VaultDocumentFile,
    initialPage: Int,
    repository: VaultRepository,
    flagSecureEnabled: Boolean = true,
    onDismiss: () -> Unit
) {
    var page by rememberSaveable(file.id) { mutableIntStateOf(initialPage) }
    var pageCount by remember(file.id) { mutableIntStateOf(1) }
    var bitmap by remember(file.id, page) { mutableStateOf<Bitmap?>(null) }
    var error by remember(file.id, page) { mutableStateOf<String?>(null) }
    var zoom by remember(file.id, page) { mutableFloatStateOf(1f) }
    var pan by remember(file.id, page) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    val latestBmp by rememberUpdatedState(bitmap)
    val latestSize by rememberUpdatedState(containerSize)

    fun clampPan(raw: Offset, z: Float): Offset {
        if (z <= 1f) return Offset.Zero
        val bmp = latestBmp ?: return Offset.Zero
        val cw = latestSize.width.toFloat()
        val ch = latestSize.height.toFloat()
        if (cw <= 0f || ch <= 0f || bmp.width <= 0 || bmp.height <= 0) return Offset.Zero
        val fit = min(cw / bmp.width.toFloat(), ch / bmp.height.toFloat())
        val maxX = ((bmp.width * fit * z - cw) / 2f).coerceAtLeast(0f)
        val maxY = ((bmp.height * fit * z - ch) / 2f).coerceAtLeast(0f)
        return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
    }

    LaunchedEffect(file.id, page) {
        bitmap = null
        error = null
        runCatching { repository.renderPage(file, page, width = 1600) }
            .onSuccess { (bmp, count) ->
                bitmap = bmp
                pageCount = count
            }
            .onFailure { error = it.message ?: "Preview unavailable." }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        ProtectDialogWindow(flagSecureEnabled)
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { zoom = 1f; pan = Offset.Zero },
                        enabled = zoom > 1f || pan != Offset.Zero
                    ) {
                        Icon(Icons.Rounded.CenterFocusStrong, contentDescription = "Reset zoom", tint = Color(0xFF8ABFFF))
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .onSizeChanged { containerSize = it }
                        .pointerInput(file.id, page) {
                            detectTapGestures(onDoubleTap = {
                                if (zoom > 1f) {
                                    zoom = 1f
                                    pan = Offset.Zero
                                } else {
                                    zoom = 2.5f
                                    pan = clampPan(Offset.Zero, 2.5f)
                                }
                            })
                        }
                        .pointerInput(file.id, page) {
                            detectTransformGestures { _, move, scale, _ ->
                                val next = (zoom * scale).coerceIn(1f, 5f)
                                zoom = next
                                pan = clampPan(pan + move, next)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        bitmap != null -> Image(
                            bitmap = bitmap!!.asImageBitmap(),
                            contentDescription = title,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoom
                                    scaleY = zoom
                                    translationX = pan.x
                                    translationY = pan.y
                                },
                            contentScale = ContentScale.Fit
                        )
                        error != null -> Text(error!!, color = DangerRed, modifier = Modifier.padding(24.dp))
                        else -> CircularProgressIndicator(color = AccentBlue)
                    }
                }
                if (file.mime == "application/pdf" && pageCount > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { page-- }, enabled = page > 0) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous", tint = Color.White)
                        }
                        Text("${page + 1} / $pageCount", style = MaterialTheme.typography.labelLarge.tabular(), color = Color.White)
                        IconButton(onClick = { page++ }, enabled = page < pageCount - 1) {
                            Icon(Icons.Rounded.ChevronRight, contentDescription = "Next", tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditDocumentDialog(
    initialTitle: String,
    initialCategory: String,
    initialNote: String,
    flagSecureEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var category by remember { mutableStateOf(initialCategory) }
    var note by remember { mutableStateOf(initialNote) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = {
            ProtectDialogWindow(flagSecureEnabled)
            Text("Edit Document", color = TextPrimary)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(100) },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DocumentCategories.ALL.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(DocumentCategories.displayLabel(cat)) }
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(500) },
                    label = { Text("Note (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, category, note) },
                enabled = title.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
