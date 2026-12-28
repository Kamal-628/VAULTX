package com.vaultx.app.wallet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.vaultx.app.ui.GlassDialog
import com.vaultx.app.ui.ProtectDialogWindow
import androidx.compose.ui.unit.dp
import com.vaultx.app.security.SecureClipboard
import com.vaultx.app.ui.AccentBlue
import com.vaultx.app.ui.AccentMint
import com.vaultx.app.ui.AnimatedCopyIconButton
import com.vaultx.app.ui.AnimatedFavoriteIconButton
import com.vaultx.app.ui.CardDark
import com.vaultx.app.ui.DangerRed
import com.vaultx.app.ui.EmptyStateFloat
import com.vaultx.app.ui.GlassBottomSheet
import com.vaultx.app.ui.GlassButton
import com.vaultx.app.ui.GlassCard
import com.vaultx.app.ui.GlassStatusBadge
import com.vaultx.app.ui.MotionEntrance
import com.vaultx.app.ui.OutlineSubtle
import com.vaultx.app.ui.SurfaceDark
import com.vaultx.app.ui.TextMuted
import com.vaultx.app.ui.TextPrimary
import com.vaultx.app.ui.VXColors
import com.vaultx.app.ui.tabular
import kotlin.math.absoluteValue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(
    cards: List<WalletBankCard>,
    vaultUnlocked: Boolean,
    requireAuthForSensitive: Boolean = false,
    onAuthenticateSensitive: (reason: String, onSuccess: () -> Unit) -> Unit = { _, ok -> ok() },
    onUnlockVault: () -> Unit,
    onSaveCard: (WalletBankCard, onDone: (Boolean) -> Unit) -> Unit,
    onDeleteCard: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onCopied: (String) -> Unit,
    flagSecureEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    var editingCard by remember { mutableStateOf<WalletBankCard?>(null) }
    var creatingCard by remember { mutableStateOf(false) }
    var selectedCard by remember { mutableStateOf<WalletBankCard?>(null) }

    LaunchedEffect(vaultUnlocked) {
        if (!vaultUnlocked) {
            editingCard = null
            creatingCard = false
            selectedCard = null
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Card Wallet", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                Text(
                    text = if (vaultUnlocked) "Encrypted · ${cards.size} reference card(s)" else "Locked in encrypted vault",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = TextMuted
                )
            }
            if (vaultUnlocked) {
                Button(onClick = { creatingCard = true; editingCard = null }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add card")
                }
            }
        }

        if (!vaultUnlocked) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                MotionEntrance {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = CardDark,
                        border = BorderStroke(1.dp, OutlineSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            EmptyStateFloat {
                                Icon(Icons.Rounded.Lock, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(40.dp))
                            }
                            Text("Unlock Encrypted Wallet", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Text(
                            "Bank card references live inside your AES-256-GCM encrypted vault. CVV, ATM PIN, and OTP are never stored.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                            textAlign = TextAlign.Center
                        )
                            Button(onClick = onUnlockVault, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text("Open Passwords & Card Vault")
                            }
                        }
                    }
                }
            }
            return@Column
        }

        if (cards.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                MotionEntrance {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = CardDark,
                        border = BorderStroke(1.dp, OutlineSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            EmptyStateFloat {
                                Icon(Icons.Rounded.CreditCard, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(40.dp))
                            }
                            Text("No cards yet", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Text(
                            "Add RuPay, Visa, Mastercard, or Amex reference cards with an animated vertical stack and 3D flip.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                            textAlign = TextAlign.Center
                        )
                            Button(onClick = { creatingCard = true }) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add first card")
                            }
                        }
                    }
                }
            }
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val viewportH = maxHeight
                val cardW = (maxWidth * 0.88f).coerceAtMost(420.dp)
                val cardH = (cardW * 0.62f).coerceIn(195.dp, 250.dp)
                val itemH = cardH + 16.dp
                val pagerState = rememberPagerState(pageCount = { cards.size })

                VerticalPager(
                    state = pagerState,
                    pageSize = PageSize.Fixed(itemH),
                    contentPadding = PaddingValues(vertical = ((viewportH - itemH) / 2).coerceAtLeast(16.dp)),
                    pageSpacing = 18.dp,
                    modifier = Modifier.fillMaxSize(),
                    key = { idx -> cards.getOrNull(idx)?.id ?: "card_$idx" }
                ) { idx ->
                    val card = cards.getOrNull(idx) ?: return@VerticalPager
                    val offset = ((pagerState.currentPage - idx) + pagerState.currentPageOffsetFraction).coerceIn(-1f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(itemH),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .graphicsLayer {
                                    val s = 1f - offset.absoluteValue * 0.12f
                                    scaleX = s
                                    scaleY = s
                                    alpha = 1f - offset.absoluteValue * 0.25f
                                }
                                .width(cardW)
                                .height(cardH)
                        ) {
                            BankCardFrontFace(card = card, revealNumber = false, onClick = { selectedCard = card })
                        }
                    }
                }
            }
        }
    }

    if (vaultUnlocked) {
        selectedCard?.let { card ->
        val latest = cards.find { it.id == card.id } ?: card
        val context = LocalContext.current
        var flipped by rememberSaveable(latest.id) { mutableStateOf(false) }
        var revealNum by rememberSaveable(latest.id) { mutableStateOf(false) }

        GlassBottomSheet(onDismissRequest = { selectedCard = null }, flagSecureEnabled = flagSecureEnabled) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                FlippableBankCard(
                    card = latest,
                    flipped = flipped,
                    revealNumber = revealNum,
                    modifier = Modifier.fillMaxWidth().height(216.dp),
                    onClick = { flipped = !flipped }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    IconButton(onClick = { flipped = !flipped }) {
                        Icon(Icons.Rounded.Flip, contentDescription = "Flip", tint = AccentBlue)
                    }
                    if (latest.number.isNotBlank()) {
                        IconButton(onClick = {
                            if (revealNum) {
                                revealNum = false
                            } else if (requireAuthForSensitive) {
                                onAuthenticateSensitive("Reveal card number") { revealNum = true }
                            } else {
                                revealNum = true
                            }
                        }) {
                            Icon(
                                if (revealNum) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Reveal number",
                                tint = TextPrimary
                            )
                        }
                        AnimatedCopyIconButton(
                            onCopy = {
                                val doCopy = {
                                    SecureClipboard.copySensitive(context, "Card number", latest.number, sensitive = true)
                                    onCopied("Card number copied (auto-clears in 30s)")
                                }
                                if (requireAuthForSensitive) {
                                    onAuthenticateSensitive("Copy card number") { doCopy() }
                                } else {
                                    doCopy()
                                }
                            },
                            contentDescription = "Copy number",
                            tint = AccentMint,
                            confirmTint = AccentMint
                        )
                    }
                    AnimatedFavoriteIconButton(
                        isFavorite = latest.isFavorite,
                        onClick = { onToggleFavorite(latest.id) },
                        activeTint = Color(0xFFF5C67D),
                        inactiveTint = TextMuted,
                        contentDescription = if (latest.isFavorite) "Remove card from favorites" else "Favorite card"
                    )
                    IconButton(onClick = {
                        editingCard = latest
                        selectedCard = null
                    }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = TextPrimary)
                    }
                    IconButton(onClick = {
                        onDeleteCard(latest.id)
                        selectedCard = null
                    }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = DangerRed)
                    }
                }
                HorizontalDivider(color = OutlineSubtle)
                Text("Bank: ${latest.bank}", style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                Text("Holder: ${latest.holder}", style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                Text("Network: ${latest.network}", style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                if (latest.notes.isNotBlank()) {
                    Text("Notes: ${latest.notes}", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
                }
            }
        }
        }

        if (creatingCard || editingCard != null) {
            WalletCardEditorDialog(
                initial = editingCard,
                flagSecureEnabled = flagSecureEnabled,
                onDismiss = { creatingCard = false; editingCard = null },
                onSave = { card, onDone ->
                    onSaveCard(card) { ok ->
                        onDone(ok)
                        if (ok) {
                            creatingCard = false
                            editingCard = null
                        }
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WalletCardEditorDialog(
    initial: WalletBankCard?,
    flagSecureEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (WalletBankCard, onDone: (Boolean) -> Unit) -> Unit
) {
    val colors = VXColors
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var bank by remember { mutableStateOf(initial?.bank.orEmpty()) }
    var holder by remember { mutableStateOf(initial?.holder.orEmpty()) }
    var number by remember { mutableStateOf(initial?.number.orEmpty()) }
    var showNumber by remember { mutableStateOf(initial == null || initial.number.isEmpty()) }
    var expiry by remember { mutableStateOf(initial?.expiry.orEmpty()) }
    var network by remember { mutableStateOf(initial?.network ?: "RuPay") }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }
    var colorIndex by remember { mutableIntStateOf(initial?.colorIndex ?: 0) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    GlassDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        flagSecureEnabled = flagSecureEnabled,
        fullScreen = false
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .heightIn(max = 640.dp)
                .imePadding()
        ) {
            // Fixed header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (initial == null) "Add Bank Card" else "Edit Bank Card",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                Text(
                    text = "Encrypted in your vault · Never store CVV, ATM PIN, UPI PIN, or OTP.",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accentMint
                )
            }
            HorizontalDivider(color = colors.separator)

            // Scrollable form body
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(40); error = null },
                    label = { Text("Nickname") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bank,
                    onValueChange = { bank = it.take(40); error = null },
                    label = { Text("Bank name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    WalletBankCard.NETWORKS.forEach { n ->
                        FilterChip(selected = network == n, onClick = { network = n }, label = { Text(n) })
                    }
                }
                OutlinedTextField(
                    value = holder,
                    onValueChange = { holder = it.take(60); error = null },
                    label = { Text("Holder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it.filter(Char::isDigit).take(19); error = null },
                    label = { Text("Card number (optional)") },
                    supportingText = if (!showNumber && number.length >= 4) {
                        { Text("Masked · ending in ${number.takeLast(4)}") }
                    } else null,
                    visualTransformation = if (showNumber) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showNumber = !showNumber }) {
                            Icon(
                                imageVector = if (showNumber) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showNumber) "Hide card number" else "Reveal card number",
                                tint = colors.accentVioletSoft
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = expiry,
                    onValueChange = { expiry = it.take(5); error = null },
                    label = { Text("Valid thru MM/YY (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(300) },
                    label = { Text("Notes (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val paletteNames = listOf("Ocean Blue", "Violet", "Rose", "Slate", "Emerald")
                    WalletCardPalettes.forEachIndexed { idx, pal ->
                        val colorName = paletteNames.getOrElse(idx) { "Color ${idx + 1}" }
                        val isSelected = idx == colorIndex
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .semantics {
                                    contentDescription = "Card color: $colorName"
                                    selected = isSelected
                                }
                                .clickable(role = Role.RadioButton) { colorIndex = idx },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(pal))
                                    .border(
                                        if (isSelected) 2.5.dp else 1.dp,
                                        if (isSelected) colors.accentVioletSoft else colors.outlineSubtle,
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                error?.let { Text(it, color = colors.dangerRed, style = MaterialTheme.typography.bodyMedium) }
            }

            // Pinned footer buttons (never clipped by keyboard!)
            HorizontalDivider(color = colors.separator)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassButton(
                    text = "Cancel",
                    primary = false,
                    enabled = !saving,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    text = if (saving) "Saving…" else "Save",
                    enabled = !saving,
                    loading = saving,
                    onClick = {
                        val err = WalletCardValidation.validate(title, bank, holder, number, expiry)
                        if (err != null) {
                            error = err
                        } else {
                            saving = true
                            error = null
                            onSave(
                                (initial ?: WalletBankCard(title = title.trim(), bank = bank.trim(), holder = holder.trim())).copy(
                                    title = title.trim(),
                                    bank = bank.trim(),
                                    holder = holder.trim(),
                                    number = number.trim(),
                                    expiry = expiry.trim(),
                                    network = network,
                                    notes = notes.trim(),
                                    colorIndex = colorIndex
                                )
                            ) { ok ->
                                saving = false
                                if (!ok) error = "Could not save card. Please try again."
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
