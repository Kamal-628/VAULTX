package com.vaultx.app.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.HowToVote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.DocumentWithFiles
import com.vaultx.app.data.VaultDocumentFile
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.data.readableSize

data class CategoryVisual(
    val icon: ImageVector,
    val tint: Color,
    val gradientStart: Color,
    val gradientEnd: Color,
    val badgeEnd: Color = tint
)

@Composable
fun categoryVisual(category: String): CategoryVisual {
    val isDark = VXColors.isDark
    return if (isDark) {
        when (category) {
            // Balanced vibrant OLED jewel-tone spectrum (orange, blue, green, indigo, purple, cyan, teal, blue-violet, pink, sky, violet)
            DocumentCategories.AADHAAR -> CategoryVisual(
                Icons.Rounded.Fingerprint, Color(0xFFFF7A2F), Color(0xFF33190B), Color(0xFF0D0A0C), Color(0xFFEA580C)
            )
            DocumentCategories.PAN -> CategoryVisual(
                Icons.Rounded.Badge, Color(0xFF3B82F6), Color(0xFF0D1E3B), Color(0xFF090C14), Color(0xFF1D4ED8)
            )
            DocumentCategories.DRIVING_LICENCE -> CategoryVisual(
                Icons.Rounded.DirectionsCar, Color(0xFF10B981), Color(0xFF0A2B21), Color(0xFF090E0E), Color(0xFF047857)
            )
            DocumentCategories.PASSPORT -> CategoryVisual(
                Icons.Rounded.Public, Color(0xFF6366F1), Color(0xFF17183E), Color(0xFF0A0B14), Color(0xFF4338CA)
            )
            DocumentCategories.VOTER_ID -> CategoryVisual(
                Icons.Rounded.HowToVote, Color(0xFFA855F7), Color(0xFF281240), Color(0xFF0C0914), Color(0xFF7E22CE)
            )
            DocumentCategories.VEHICLE_RC -> CategoryVisual(
                Icons.Rounded.TwoWheeler, Color(0xFF06B6D4), Color(0xFF082732), Color(0xFF080D12), Color(0xFF0E7490)
            )
            DocumentCategories.INSURANCE -> CategoryVisual(
                Icons.Rounded.HealthAndSafety, Color(0xFF14B8A6), Color(0xFF082A27), Color(0xFF080E10), Color(0xFF0F766E)
            )
            DocumentCategories.BANK_CARDS -> CategoryVisual(
                Icons.Rounded.CreditCard, Color(0xFF5B6CFF), Color(0xFF141A40), Color(0xFF0A0B14), Color(0xFF4338CA)
            )
            DocumentCategories.EDUCATION -> CategoryVisual(
                Icons.Rounded.School, Color(0xFFEC4899), Color(0xFF361126), Color(0xFF0E0910), Color(0xFFBE185D)
            )
            DocumentCategories.PERSONAL -> CategoryVisual(
                Icons.Rounded.AccountBalanceWallet, Color(0xFF0EA5E9), Color(0xFF0A2438), Color(0xFF080D14), Color(0xFF0369A1)
            )
            else -> CategoryVisual(
                Icons.Rounded.FolderOpen, Color(0xFF8B5CF6), Color(0xFF20153C), Color(0xFF0B0914), Color(0xFF6D28D9)
            )
        }
    } else {
        when (category) {
            DocumentCategories.AADHAAR -> CategoryVisual(
                Icons.Rounded.Fingerprint, Color(0xFFEA580C), Color(0xFFFFF1E7), Color(0xFFFFFFFF), Color(0xFFC2410C)
            )
            DocumentCategories.PAN -> CategoryVisual(
                Icons.Rounded.Badge, Color(0xFF2563EB), Color(0xFFEAF2FF), Color(0xFFFFFFFF), Color(0xFF1D4ED8)
            )
            DocumentCategories.DRIVING_LICENCE -> CategoryVisual(
                Icons.Rounded.DirectionsCar, Color(0xFF059669), Color(0xFFE6FBF2), Color(0xFFFFFFFF), Color(0xFF047857)
            )
            DocumentCategories.PASSPORT -> CategoryVisual(
                Icons.Rounded.Public, Color(0xFF4F46E5), Color(0xFFEEF0FF), Color(0xFFFFFFFF), Color(0xFF3730A3)
            )
            DocumentCategories.VOTER_ID -> CategoryVisual(
                Icons.Rounded.HowToVote, Color(0xFF9333EA), Color(0xFFF6ECFF), Color(0xFFFFFFFF), Color(0xFF6B21A8)
            )
            DocumentCategories.VEHICLE_RC -> CategoryVisual(
                Icons.Rounded.TwoWheeler, Color(0xFF0891B2), Color(0xFFE5F9FD), Color(0xFFFFFFFF), Color(0xFF0E7490)
            )
            DocumentCategories.INSURANCE -> CategoryVisual(
                Icons.Rounded.HealthAndSafety, Color(0xFF0D9488), Color(0xFFE6FAF7), Color(0xFFFFFFFF), Color(0xFF0F766E)
            )
            DocumentCategories.BANK_CARDS -> CategoryVisual(
                Icons.Rounded.CreditCard, Color(0xFF4338CA), Color(0xFFECEEFF), Color(0xFFFFFFFF), Color(0xFF312E81)
            )
            DocumentCategories.EDUCATION -> CategoryVisual(
                Icons.Rounded.School, Color(0xFFDB2777), Color(0xFFFCEBF4), Color(0xFFFFFFFF), Color(0xFF9D174D)
            )
            DocumentCategories.PERSONAL -> CategoryVisual(
                Icons.Rounded.AccountBalanceWallet, Color(0xFF0284C7), Color(0xFFE8F5FE), Color(0xFFFFFFFF), Color(0xFF0369A1)
            )
            else -> CategoryVisual(
                Icons.Rounded.FolderOpen, Color(0xFF7C3AED), Color(0xFFF3EEFF), Color(0xFFFFFFFF), Color(0xFF5B21B6)
            )
        }
    }
}

@Composable
fun StoredFileThumbnail(
    file: VaultDocumentFile?,
    repository: VaultRepository,
    category: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val visual = categoryVisual(category)
    val result by produceState<Pair<Boolean, Bitmap?>>(initialValue = (file == null) to null, key1 = file?.id) {
        value = if (file != null) {
            true to runCatching { repository.thumbnail(file) }.getOrNull()
        } else {
            true to null
        }
    }
    val (done, bitmap) = result

    Box(
        modifier = modifier
            .background(Brush.linearGradient(listOf(visual.gradientStart, visual.gradientEnd))),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(
            targetState = when {
                bitmap != null -> 2
                !done -> 1
                else -> 0
            },
            animationSpec = tween(VaultXMotion.SMALL_MS),
            label = "StoredThumbCrossfade"
        ) { state ->
            when (state) {
                2 -> bitmap?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = contentScale
                    )
                }
                1 -> ShimmerPlaceholder(modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(0.dp))
                else -> {
                    val icon = when (file?.mime) {
                        "application/pdf" -> Icons.Rounded.PictureAsPdf
                        "image/jpeg", "image/png", "image/webp" -> Icons.Rounded.Image
                        else -> visual.icon
                    }
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = visual.tint.copy(alpha = 0.55f),
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun UriPreviewThumbnail(
    uri: Uri,
    repository: VaultRepository,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val result by produceState<Pair<Boolean, Bitmap?>>(initialValue = false to null, key1 = uri) {
        val bmp = repository.decodeUriPreview(uri, maxWidth = 560)
        value = true to bmp
    }
    Box(
        modifier = modifier
            .background(CardElevated)
            .border(1.dp, OutlineSubtle, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        val (done, bmp) = result
        Crossfade(
            targetState = when {
                bmp != null -> 2
                !done -> 1
                else -> 0
            },
            animationSpec = tween(VaultXMotion.SMALL_MS),
            label = "UriPreviewCrossfade"
        ) { state ->
            when (state) {
                2 -> bmp?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = contentScale
                    )
                }
                1 -> ShimmerPlaceholder(modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(14.dp))
                else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Description,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun DocumentCardRow(
    item: DocumentWithFiles,
    repository: VaultRepository,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    subtitleOverride: String? = null
) {
    val visual = categoryVisual(item.document.category)
    val badgeText = when {
        item.isTwoSided -> "Front + Back"
        item.isPdf -> "PDF"
        item.files.size > 1 -> "${item.files.size} pages"
        else -> "Image"
    }

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        accentGlow = visual.tint,
        surfaceStart = visual.gradientStart,
        surfaceEnd = visual.gradientEnd,
        onClick = onOpen
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 78.dp, height = 62.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(0.9.dp, visual.tint.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            ) {
                StoredFileThumbnail(
                    file = item.coverFile,
                    repository = repository,
                    category = item.document.category,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.document.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = visual.tint.copy(alpha = if (VXColors.isDark) 0.20f else 0.14f),
                        border = BorderStroke(0.6.dp, visual.tint.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = DocumentCategories.displayLabel(item.document.category),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (VXColors.isDark) Color.White.copy(alpha = 0.94f) else visual.tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted,
                        maxLines = 1
                    )
                }
                Text(
                    text = subtitleOverride ?: readableSize(item.totalBytes),
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = TextMuted.copy(alpha = 0.9f)
                )
            }

            AnimatedFavoriteIconButton(
                isFavorite = item.document.isFavorite,
                onClick = onToggleFavorite,
                activeTint = AccentAmber,
                inactiveTint = TextMuted
            )
        }
    }
}

@Composable
fun EmptyOrganizerCard(
    title: String,
    subtitle: String,
    onPickGallery: () -> Unit,
    onPickFiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = CardDark,
        border = BorderStroke(1.dp, OutlineSubtle)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EmptyStateFloat {
                Surface(
                    shape = CircleShape,
                    color = AccentBlue.copy(alpha = 0.15f),
                    modifier = Modifier.size(60.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AccountBalanceWallet,
                            contentDescription = null,
                            tint = AccentBlue,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onPickGallery,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import from Gallery")
            }
            OutlinedButton(
                onClick = onPickFiles,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import PDF or File")
            }
        }
    }
}

@Composable
fun DeleteConfirmDialog(
    title: String,
    flagSecureEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        icon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = DangerRed) },
        title = {
            ProtectDialogWindow(flagSecureEnabled)
            Text("Remove \"$title\"?", color = TextPrimary)
        },
        text = {
            Text(
                "This removes the saved copy from VAULTX. Your original photo or file outside the app stays untouched.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = DangerRed, contentColor = Color(0xFF2B0707))
            ) { Text("Remove") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ImportSourceOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = CardDark,
        border = BorderStroke(1.dp, OutlineSubtle)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = tint.copy(alpha = 0.14f),
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
            }
        }
    }
}

@Composable
fun QuickPillButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 44.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
