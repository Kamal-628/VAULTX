package com.vaultx.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vaultx.app.data.DocumentCategories
import com.vaultx.app.data.DocumentWithFiles
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.data.readableSize

/**
 * Premium obsidian-violet glassmorphism Home dashboard uniting
 * Documents, Favorites, Wallet Cards, and Passwords.
 */
@Composable
fun HomeScreen(
    allDocuments: List<DocumentWithFiles>,
    recents: List<DocumentWithFiles>,
    favorites: List<DocumentWithFiles>,
    passwordCount: Int,
    walletCardCount: Int,
    totalBytes: Long,
    encryptionEnabled: Boolean,
    appLockEnabled: Boolean,
    repository: VaultRepository,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenWallet: () -> Unit,
    onOpenPasswords: () -> Unit,
    onOpenDocsCategories: () -> Unit,
    onSeeAllRecents: () -> Unit,
    onSeeAllFavorites: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onOpenCategory: (String) -> Unit,
    onPickGallery: () -> Unit,
    onPickFiles: () -> Unit,
    modifier: Modifier = Modifier,
    playEntrance: Boolean = true
) {
    val colors = VXColors
    val countsByCategory = remember(allDocuments) {
        allDocuments.groupingBy { it.document.category }.eachCount()
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Branded Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                VaultXBrandMark(size = 38.dp)
                Column {
                    Text(
                        text = "VAULTX",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "Personal Digital Wallet",
                        fontSize = 11.5.sp,
                        color = colors.textMuted
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FrostedIconButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Import document",
                    tint = colors.accentVioletSoft,
                    onClick = onOpenImport
                )
                FrostedIconButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = colors.textPrimary,
                    onClick = onOpenSettings
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                GlassSearchBar(
                    placeholder = "Search Aadhaar, PAN, DL, RC...",
                    onClick = onOpenSearch
                )
            }

            // Floating 2x2 glass dashboard hub
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MotionEntrance(index = 0, animateEntrance = playEntrance, modifier = Modifier.weight(1f)) {
                            GlassCategoryTile(
                                label = "Documents",
                                subtitle = "All categories",
                                count = allDocuments.size,
                                icon = Icons.Rounded.Folder,
                                badgeColor = colors.accentVioletSolid,
                                onClick = onOpenDocsCategories,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        MotionEntrance(index = 1, animateEntrance = playEntrance, modifier = Modifier.weight(1f)) {
                            GlassCategoryTile(
                                label = "Favorites",
                                subtitle = "Pinned IDs",
                                count = favorites.size,
                                icon = Icons.Rounded.Star,
                                badgeColor = colors.accentAmber,
                                onClick = onSeeAllFavorites,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MotionEntrance(index = 2, animateEntrance = playEntrance, modifier = Modifier.weight(1f)) {
                            GlassCategoryTile(
                                label = "Wallet Cards",
                                subtitle = "Reference cards",
                                count = walletCardCount,
                                icon = Icons.Rounded.CreditCard,
                                badgeColor = colors.accentTeal,
                                onClick = onOpenWallet,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        MotionEntrance(index = 3, animateEntrance = playEntrance, modifier = Modifier.weight(1f)) {
                            GlassCategoryTile(
                                label = "Passwords",
                                subtitle = "Encrypted vault",
                                count = passwordCount,
                                icon = Icons.Rounded.Key,
                                badgeColor = colors.accentBlue,
                                onClick = onOpenPasswords,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // Compact glass status badges row
            item {
                MotionEntrance(index = 4, animateEntrance = playEntrance) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassStatusBadge(
                            label = readableSize(totalBytes),
                            tint = colors.accentVioletSoft,
                            icon = Icons.Rounded.Storage
                        )
                        GlassStatusBadge(
                            label = if (encryptionEnabled) "Privacy Mode ON" else "App-private",
                            tint = if (encryptionEnabled) colors.accentMint else colors.textMuted,
                            icon = Icons.Rounded.Shield
                        )
                        GlassStatusBadge(
                            label = if (appLockEnabled) "App Lock ON" else "Offline-first",
                            tint = if (appLockEnabled) colors.accentBlue else colors.accentMint,
                            icon = Icons.Rounded.Lock
                        )
                    }
                }
            }

            // Empty-state glass panel or Recently Opened carousel
            if (allDocuments.isEmpty()) {
                item {
                    GlassCard(
                        cornerRadius = 24.dp,
                        accentGlow = colors.accentViolet
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 22.dp, vertical = 26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            EmptyStateFloat {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.linearGradient(
                                                listOf(
                                                    colors.accentViolet.copy(alpha = 0.28f),
                                                    colors.accentBlue.copy(alpha = 0.20f)
                                                )
                                            )
                                        )
                                        .border(0.9.dp, colors.accentViolet.copy(alpha = 0.4f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        tint = colors.accentVioletSoft,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Build your smart wallet",
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Import Aadhaar, PAN Card, Driving Licence, RC, or PDFs from your Gallery. Offline OCR organizes them privately on this device.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textMuted,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(2.dp))
                            GlassButton(
                                text = "Import from Gallery",
                                icon = Icons.Rounded.PhotoLibrary,
                                onClick = onPickGallery,
                                modifier = Modifier.fillMaxWidth()
                            )
                            GlassButton(
                                text = "Import PDF or File",
                                icon = Icons.Rounded.UploadFile,
                                primary = false,
                                onClick = onPickFiles,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            } else if (recents.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            InsetSectionHeader("Recently Opened")
                            TextButton(onClick = onSeeAllRecents) {
                                Text("See All", color = colors.accentVioletSoft, fontSize = 13.5.sp)
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(recents, key = { it.document.id }) { item ->
                                RecentGlassThumbCard(
                                    item = item,
                                    repository = repository,
                                    onClick = { onOpenDocument(item.document.id) }
                                )
                            }
                        }
                    }
                }
            }

            // Glass Categories grouped list
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InsetSectionHeader("Categories")
                    GlassCard(cornerRadius = 18.dp) {
                        DocumentCategories.ALL.forEachIndexed { idx, cat ->
                            val visual = categoryVisual(cat)
                            val count = countsByCategory[cat] ?: 0
                            GlassSettingsRow(
                                icon = visual.icon,
                                badgeColor = visual.tint,
                                title = DocumentCategories.displayLabel(cat),
                                value = count.toString(),
                                onClick = { onOpenCategory(cat) }
                            )
                            if (idx < DocumentCategories.ALL.lastIndex) InsetHairline(startIndent = 58.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FrostedIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit
) {
    val colors = VXColors
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(listOf(colors.glassFillTop, colors.glassFillBottom))
            )
            .border(0.85.dp, glassBorderBrush(), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun RecentGlassThumbCard(
    item: DocumentWithFiles,
    repository: VaultRepository,
    onClick: () -> Unit
) {
    val colors = VXColors
    GlassCard(
        modifier = Modifier.width(148.dp),
        cornerRadius = 16.dp,
        onClick = onClick
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
        ) {
            StoredFileThumbnail(
                file = item.coverFile,
                repository = repository,
                category = item.document.category,
                modifier = Modifier.fillMaxSize()
            )
            if (item.document.isFavorite) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = Color(0xFFFFD60A),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(16.dp)
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp)) {
            Text(
                item.document.title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                DocumentCategories.displayLabel(item.document.category),
                fontSize = 11.5.sp,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Keeps compatibility with existing Docs tab grid calls using rich jewel-glass category visuals. */
@Composable
fun CategoryTile(
    category: String,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visual = categoryVisual(category)
    GlassCategoryTile(
        label = DocumentCategories.displayLabel(category),
        count = count,
        icon = visual.icon,
        badgeColor = visual.tint,
        badgeColorEnd = visual.badgeEnd,
        surfaceStart = visual.gradientStart,
        surfaceEnd = visual.gradientEnd,
        onClick = onClick,
        modifier = modifier
    )
}
