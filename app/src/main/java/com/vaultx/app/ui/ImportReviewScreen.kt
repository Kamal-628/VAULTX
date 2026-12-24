package com.vaultx.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vaultx.app.ImportSession
import com.vaultx.app.StagedImportItem
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.FileRole
import com.vaultx.app.data.OcrStatus
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.ocr.ConfidenceLevel
import com.vaultx.app.ocr.PairCandidate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportReviewDialog(
    session: ImportSession,
    repository: VaultRepository,
    busy: Boolean,
    flagSecureEnabled: Boolean = false,
    onUpdateItem: (Int, (StagedImportItem) -> StagedImportItem) -> Unit,
    onApplyPair: (Int, Int, String) -> Unit,
    onDismissPair: (PairCandidate) -> Unit,
    onSwapPair: (String) -> Unit,
    onUnpairGroup: (String) -> Unit,
    onSkipOcr: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onOpenExisting: (String) -> Unit
) {
    val activeItems = session.items.filter { !it.skip && it.mime.isNotEmpty() }
    val distinctDocsCount = run {
        val pairs = activeItems.mapNotNull { it.pairGroupId }.distinct().size
        val singles = activeItems.count { it.pairGroupId == null }
        pairs + singles
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        ProtectDialogWindow(flagSecureEnabled)
        Surface(modifier = Modifier.fillMaxSize(), color = Ink) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss, enabled = !busy) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = TextPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Review Import", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Text(
                            text = if (distinctDocsCount == 1) "1 document to save" else "$distinctDocsCount documents to save",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = TextMuted
                        )
                    }
                    TextButton(
                        onClick = onConfirm,
                        enabled = !busy && !session.inspecting && activeItems.isNotEmpty()
                    ) {
                        Text(if (busy) "Saving..." else "Save")
                    }
                }
                HorizontalDivider(color = OutlineSubtle)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // File inspection / Live offline OCR progress banner with smooth transitions
                    AnimatedVisibility(
                        visible = session.inspecting || session.ocrRunning,
                        enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                        exit = fadeOut(tween(180)) + shrinkVertically(tween(200))
                    ) {
                        val animatedOcrProgress by animateFloatAsState(
                            targetValue = if (session.ocrProgressTotal > 0) {
                                session.ocrProgressDone.toFloat() / session.ocrProgressTotal.toFloat()
                            } else 0f,
                            animationSpec = tween(260),
                            label = "OcrSmoothProgress"
                        )
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = AccentBlue.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = AccentBlue
                                        )
                                        Text(
                                            text = if (session.inspecting) {
                                                "Checking files & duplicates..."
                                            } else {
                                                "Analyzing offline ${session.ocrProgressDone}/${session.ocrProgressTotal}..."
                                            },
                                            style = MaterialTheme.typography.labelLarge.tabular(),
                                            color = TextPrimary
                                        )
                                    }
                                    if (session.ocrRunning) {
                                        TextButton(onClick = onSkipOcr) {
                                            Text("Skip OCR")
                                        }
                                    }
                                }
                                if (session.ocrRunning && session.ocrProgressTotal > 0) {
                                    LinearProgressIndicator(
                                        progress = { animatedOcrProgress },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = AccentBlue,
                                        trackColor = CardElevated
                                    )
                                }
                                Text(
                                    text = "Processed strictly on this device. Suggestions always require your confirmation.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextMuted
                                )
                            }
                        }
                    }

                    // Detected Front + Back pair suggestions
                    session.suggestedPairs.forEach { pair ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = AccentMint.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, AccentMint.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = AccentMint, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = pair.reason,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = AccentMint
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { onApplyPair(pair.frontIndex, pair.backIndex, pair.category) }
                                    ) {
                                        Text("Group Front + Back")
                                    }
                                    TextButton(onClick = { onDismissPair(pair) }) {
                                        Text("Keep separate")
                                    }
                                }
                            }
                        }
                    }

                    // Quick manual Front + Back button when user picks exactly 2 images and none are paired yet
                    val unpairedValidImages = session.items.mapIndexedNotNull { idx, item ->
                        if (!item.skip && item.mime.startsWith("image/") && item.pairGroupId == null) idx else null
                    }
                    if (session.items.size == 2 && unpairedValidImages.size == 2 && session.suggestedPairs.isEmpty()) {
                        val firstIdx = unpairedValidImages[0]
                        val secondIdx = unpairedValidImages[1]
                        val cat = session.items[firstIdx].selectedCategory
                        OutlinedButton(
                            onClick = { onApplyPair(firstIdx, secondIdx, cat) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Pair these 2 images as Front & Back")
                        }
                    }

                    // Render paired groups first, then individual items
                    val renderedGroups = mutableSetOf<String>()
                    session.items.forEachIndexed { index, item ->
                        val gid = item.pairGroupId
                        if (gid != null) {
                            if (gid in renderedGroups) return@forEachIndexed
                            renderedGroups += gid
                            val members = session.items.mapIndexedNotNull { idx, candidate ->
                                if (candidate.pairGroupId == gid) idx to candidate else null
                            }.sortedBy { if (it.second.assignedRole == FileRole.FRONT) 0 else 1 }

                            if (members.size == 2) {
                                PairedReviewCard(
                                    front = members[0],
                                    back = members[1],
                                    repository = repository,
                                    onUpdateLead = { transform -> onUpdateItem(members[0].first, transform) },
                                    onSwap = { onSwapPair(gid) },
                                    onUnpair = { onUnpairGroup(gid) },
                                    onOpenExisting = onOpenExisting
                                )
                            }
                        } else {
                            SingleReviewCard(
                                index = index,
                                item = item,
                                repository = repository,
                                onUpdate = { transform -> onUpdateItem(index, transform) },
                                onOpenExisting = onOpenExisting
                            )
                        }
                    }

                    Button(
                        onClick = onConfirm,
                        enabled = !busy && !session.inspecting && activeItems.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                busy -> "Saving..."
                                distinctDocsCount == 1 -> "Save 1 Document"
                                else -> "Save $distinctDocsCount Documents"
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PairedReviewCard(
    front: Pair<Int, StagedImportItem>,
    back: Pair<Int, StagedImportItem>,
    repository: VaultRepository,
    onUpdateLead: ((StagedImportItem) -> StagedImportItem) -> Unit,
    onSwap: () -> Unit,
    onUnpair: () -> Unit,
    onOpenExisting: (String) -> Unit
) {
    val lead = front.second
    var expandedCategories by remember(lead.pairGroupId) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = CardDark,
        border = BorderStroke(1.dp, AccentMint.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Front + Back Card", style = MaterialTheme.typography.titleSmall, color = AccentMint)
                Row {
                    IconButton(onClick = onSwap) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = "Swap sides", tint = AccentBlue)
                    }
                    IconButton(onClick = onUnpair) {
                        Icon(Icons.Rounded.LinkOff, contentDescription = "Unpair", tint = TextMuted)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf("FRONT" to lead, "BACK" to back.second).forEach { (label, item) ->
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        UriPreviewThumbnail(
                            uri = item.uri,
                            repository = repository,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.45f)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Text(label, style = MaterialTheme.typography.labelSmall, color = AccentBlue)
                    }
                }
            }

            DuplicateBannerIfAny(lead, onOpenExisting)
            if (back.second.duplicate != null) DuplicateBannerIfAny(back.second, onOpenExisting)

            OcrSuggestionBanner(lead)

            OutlinedTextField(
                value = lead.selectedTitle,
                onValueChange = { value -> onUpdateLead { it.copy(selectedTitle = value.take(100)) } },
                label = { Text("Document name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            CategorySelectorRow(
                selected = lead.selectedCategory,
                expanded = expandedCategories,
                onToggleExpanded = { expandedCategories = !expandedCategories },
                onSelect = { cat ->
                    onUpdateLead { it.copy(selectedCategory = cat) }
                    expandedCategories = false
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SingleReviewCard(
    index: Int,
    item: StagedImportItem,
    repository: VaultRepository,
    onUpdate: ((StagedImportItem) -> StagedImportItem) -> Unit,
    onOpenExisting: (String) -> Unit
) {
    var expandedCategories by remember(item.uri) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (item.skip) SurfaceDark else CardDark,
        border = BorderStroke(
            1.dp,
            when {
                item.skip -> OutlineSubtle.copy(alpha = 0.5f)
                item.duplicate != null -> AccentAmber.copy(alpha = 0.45f)
                else -> OutlineSubtle
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                UriPreviewThumbnail(
                    uri = item.uri,
                    repository = repository,
                    modifier = Modifier
                        .size(width = 86.dp, height = 74.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (item.skip) TextMuted else TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.mime.isEmpty()) {
                        Text(
                            text = "Unsupported format (use PDF, JPG, PNG, WebP)",
                            style = MaterialTheme.typography.labelMedium,
                            color = DangerRed
                        )
                    } else {
                        OcrSuggestionBanner(item)
                    }
                }
                if (item.mime.isNotEmpty()) {
                    TextButton(onClick = { onUpdate { it.copy(skip = !it.skip) } }) {
                        Text(if (item.skip) "Restore" else "Skip")
                    }
                }
            }

            if (!item.skip && item.mime.isNotEmpty()) {
                DuplicateBannerIfAny(item, onOpenExisting)

                OutlinedTextField(
                    value = item.selectedTitle,
                    onValueChange = { value -> onUpdate { it.copy(selectedTitle = value.take(100)) } },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                CategorySelectorRow(
                    selected = item.selectedCategory,
                    expanded = expandedCategories,
                    onToggleExpanded = { expandedCategories = !expandedCategories },
                    onSelect = { cat ->
                        onUpdate { it.copy(selectedCategory = cat) }
                        expandedCategories = false
                    }
                )
            }
        }
    }
}

@Composable
private fun OcrSuggestionBanner(item: StagedImportItem) {
    val cls = item.classification
    when {
        item.ocrState == OcrStatus.PENDING -> Text(
            text = "Queued for offline OCR...",
            style = MaterialTheme.typography.labelMedium,
            color = TextMuted
        )
        item.ocrState == OcrStatus.SKIPPED -> Text(
            text = "Manual mode — choose category",
            style = MaterialTheme.typography.labelMedium,
            color = TextMuted
        )
        cls?.suggestedCategory != null -> {
            val tint = when (cls.confidence) {
                ConfidenceLevel.HIGH -> AccentMint
                ConfidenceLevel.MEDIUM -> AccentBlue
                ConfidenceLevel.LOW -> AccentAmber
            }
            val overridden = cls.suggestedCategory != item.selectedCategory
            Surface(
                shape = CircleShape,
                color = tint.copy(alpha = 0.14f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
                    Text(
                        text = if (overridden) {
                            "OCR suggested ${cls.suggestedCategory} (${cls.confidence.label})"
                        } else {
                            "Suggested: ${cls.suggestedCategory} · ${cls.confidence.label}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        item.ocrState == OcrStatus.FAILED -> Text(
            text = "Couldn't read text clearly — select manually",
            style = MaterialTheme.typography.labelMedium,
            color = AccentAmber
        )
    }
}

@Composable
private fun DuplicateBannerIfAny(
    item: StagedImportItem,
    onOpenExisting: (String) -> Unit
) {
    val dup = item.duplicate ?: return
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = AccentAmber.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, AccentAmber.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AccentAmber, modifier = Modifier.size(18.dp))
            Text(
                text = "Matches \"${dup.existingDocument.title}\" in ${dup.existingDocument.category}",
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { onOpenExisting(dup.existingDocument.id) }) {
                Text("View")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategorySelectorRow(
    selected: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelect: (String) -> Unit
) {
    val visual = categoryVisual(selected)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = CircleShape,
                color = visual.tint.copy(alpha = 0.16f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(visual.icon, contentDescription = null, tint = visual.tint, modifier = Modifier.size(16.dp))
                    Text(DocumentCategories.displayLabel(selected), style = MaterialTheme.typography.labelLarge, color = visual.tint)
                }
            }
            TextButton(onClick = onToggleExpanded) {
                Text(if (expanded) "Hide categories" else "Change category")
            }
        }

        if (expanded) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DocumentCategories.ALL.forEach { cat ->
                    FilterChip(
                        selected = cat == selected,
                        onClick = { onSelect(cat) },
                        label = { Text(DocumentCategories.displayLabel(cat)) }
                    )
                }
            }
        }
    }
}
