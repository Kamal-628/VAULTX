package com.vaultx.app.passwords

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.rounded.Check
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Note
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vaultx.app.authenticator.AuthenticatorDialog
import com.vaultx.app.authenticator.TotpAlgorithm
import com.vaultx.app.authenticator.TotpConfig
import com.vaultx.app.authenticator.TotpEngine
import com.vaultx.app.authenticator.TotpRingBadge
import com.vaultx.app.passwords.passkeys.PasskeyKeystore
import com.vaultx.app.passwords.passkeys.PasskeyProviderStatus
import com.vaultx.app.passwords.passkeys.PasskeyProviderSupport
import com.vaultx.app.passwords.passkeys.PasskeyRecord
import com.vaultx.app.security.SecureClipboard
import com.vaultx.app.storage.BoundedStreamReader
import com.vaultx.app.ui.AnimatedCopyIconButton
import com.vaultx.app.ui.ColoredPasswordDisplay
import com.vaultx.app.ui.GlassButton
import com.vaultx.app.ui.GlassCard
import com.vaultx.app.ui.GlassStatusBadge
import com.vaultx.app.ui.InsetChevron
import com.vaultx.app.ui.InsetGroupCard
import com.vaultx.app.ui.InsetHairline
import com.vaultx.app.ui.InsetSectionFooter
import com.vaultx.app.ui.InsetSectionHeader
import com.vaultx.app.ui.ProtectDialogWindow
import com.vaultx.app.ui.SiteMonogramBadge
import com.vaultx.app.ui.StrengthSegmentsBar
import com.vaultx.app.ui.VXColors
import com.vaultx.app.ui.VaultCategoryTile
import com.vaultx.app.ui.VaultExpandableSection
import com.vaultx.app.ui.VaultLargeHeader
import com.vaultx.app.ui.VaultSearchField
import com.vaultx.app.ui.VaultSegmentedControl
import com.vaultx.app.ui.VaultSwitch
import com.vaultx.app.ui.tabular
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import javax.crypto.Cipher

private enum class PwBucket(val title: String) {
    HOME("Passwords"),
    ALL("All"),
    PASSKEYS("Passkeys"),
    WIFI("Wi-Fi"),
    DELETED("Deleted"),
    FAVORITES("Favorites"),
    NOTES("Notes")
}

/**
 * Vaultly / Apple Passwords-inspired visual redesign of the Passwords section.
 * Reuses the existing zero-plaintext AES-256-GCM PasswordVaultRepository unchanged.
 */
@Composable
fun PasswordsScreen(
    repo: PasswordVaultRepository,
    hasVault: Boolean,
    unlocked: Boolean,
    payload: PasswordVaultPayload,
    canUseBiometric: Boolean,
    flagSecureEnabled: Boolean = true,
    requireAuthForSensitive: Boolean = false,
    onAuthenticateSensitive: (reason: String, onSuccess: () -> Unit) -> Unit = { _, ok -> ok() },
    onRequestBiometricUnlock: (cipher: Cipher, onSuccess: (Cipher?) -> Unit, onError: (String?) -> Unit) -> Unit = { _, _, onErr ->
        onErr("Biometric prompt unavailable — enter master password.")
    },
    onBeforeExternalIntent: () -> Unit,
    onShowMessage: (String, Boolean) -> Unit,
    onVaultUnlocked: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = VXColors

    if (!unlocked) {
        PasswordVaultGate(
            hasVault = hasVault,
            canUseBiometric = canUseBiometric && repo.hasBiometricKey(),
            onCreate = { pw, onErr ->
                scope.launch {
                    runCatching { repo.createVault(pw.toCharArray()) }
                        .onSuccess { onVaultUnlocked() }
                        .onFailure { onErr(it.message ?: "Unable to create vault.") }
                }
            },
            onUnlock = { pw, onErr ->
                scope.launch {
                    if (repo.unlock(pw.toCharArray())) {
                        onVaultUnlocked()
                    } else {
                        onErr("Incorrect master password.")
                    }
                }
            },
            onBiometricUnlock = {
                val cipherResult = repo.prepareBiometricUnlockCipher()
                cipherResult.onFailure { err ->
                    onShowMessage(err.message ?: "Unlock with master password and re-enable fingerprint unlock.", true)
                }.onSuccess { cipher ->
                    onRequestBiometricUnlock(
                        cipher,
                        { authedCipher ->
                            scope.launch {
                                val ok = if (authedCipher != null) {
                                    repo.unlockWithBiometricCipher(authedCipher)
                                } else false
                                if (!ok) {
                                    onShowMessage("Biometric unlock failed — enter master password.", true)
                                }
                            }
                        },
                        { err -> err?.let { onShowMessage(it, true) } }
                    )
                }
            },
            modifier = modifier
        )
        return
    }

    var activeBucket by rememberSaveable { mutableStateOf(PwBucket.HOME) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var sortAlpha by rememberSaveable { mutableStateOf(true) }
    var showGenerator by rememberSaveable { mutableStateOf(false) }
    var showAuthenticator by rememberSaveable { mutableStateOf(false) }
    var showSecurity by rememberSaveable { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<VaultEntry?>(null) }
    var prefilledPassword by remember { mutableStateOf<String?>(null) }
    var creatingEntry by remember { mutableStateOf(false) }
    var detailEntryId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCsvPreview by remember { mutableStateOf<CsvImportResult?>(null) }

    BackHandler(enabled = activeBucket != PwBucket.HOME) {
        activeBucket = PwBucket.HOME
        searchQuery = ""
    }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            var readError: String? = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)?.use { stream ->
                        BoundedStreamReader.readTextBounded(
                            stream,
                            CsvImporter.MAX_CSV_BYTES,
                            "CSV file is too large (max 5 MB)."
                        )
                    }.orEmpty()
                    CsvImporter.importEntries(text)
                }.onFailure { err ->
                    readError = err.message
                }.getOrNull()
            }
            if (result == null || result.entries.isEmpty()) {
                onShowMessage(readError ?: "No login entries found in that CSV file.", true)
            } else {
                pendingCsvPreview = result
            }
        }
    }

    val activeEntries = remember(payload.entries) { payload.entries.filter { !it.isDeleted } }
    val activePasskeys = remember(payload.passkeys) { payload.passkeys.filter { !it.isDeleted } }
    val allLoginsCount = remember(activeEntries) { activeEntries.count { it.type == VaultEntryType.LOGIN } }
    val codesCount = remember(activeEntries) { activeEntries.count { it.totpSecret.isNotBlank() } }
    val wifiCount = remember(activeEntries) { activeEntries.count { it.type == VaultEntryType.WIFI } }
    val notesCount = remember(activeEntries) { activeEntries.count { it.type == VaultEntryType.SECURE_NOTE } }
    val favCount = remember(activeEntries) { activeEntries.count { it.isFavorite } }
    val deletedCount = remember(payload.entries) { payload.entries.count { it.isDeleted } }
    val securityReport = remember(payload.entries) { PasswordSecurityAudit.audit(payload.entries) }
    val securityIssuesCount = securityReport.weakEntries.size + securityReport.reusedGroups.values.sumOf { it.size }
    var selectedPasskey by remember { mutableStateOf<PasskeyRecord?>(null) }
    var pendingDeletePasskey by remember { mutableStateOf<PasskeyRecord?>(null) }
    var passkeyStatus by remember { mutableStateOf(PasskeyProviderSupport.getStatus(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                passkeyStatus = PasskeyProviderSupport.getStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        if (activeBucket == PwBucket.HOME) {
            VaultLargeHeader(
                title = "Passwords",
                trailing = {
                    IconButton(onClick = { showGenerator = true }) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = "Generator", tint = colors.accentBlue, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = {
                        onBeforeExternalIntent()
                        csvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
                    }) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = "Import CSV", tint = colors.accentBlue, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = { repo.lock(); onShowMessage("Password vault locked", false) }) {
                        Icon(Icons.Rounded.Lock, contentDescription = "Lock vault", tint = colors.accentBlue, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = { creatingEntry = true; editingEntry = null; prefilledPassword = null }) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add password", tint = colors.accentBlue, modifier = Modifier.size(28.dp))
                    }
                }
            )

            val query = searchQuery.trim().lowercase()
            val homeSearchMatches = remember(activeEntries, query) {
                if (query.isEmpty()) emptyList()
                else activeEntries.filter { e ->
                    e.title.lowercase().contains(qOrEmpty(query)) ||
                        e.username.lowercase().contains(qOrEmpty(query)) ||
                        e.email.lowercase().contains(qOrEmpty(query)) ||
                        e.url.lowercase().contains(qOrEmpty(query))
                }.sortedBy { it.title.lowercase() }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    VaultSearchField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it.take(60) },
                        placeholder = "Search"
                    )
                }

                if (query.isNotEmpty()) {
                    item {
                        InsetSectionHeader("Matches (${homeSearchMatches.size})")
                        if (homeSearchMatches.isEmpty()) {
                            InsetGroupCard {
                                Text(
                                    "No matching passwords or notes.",
                                    color = colors.textMuted,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        } else {
                            InsetGroupCard {
                                homeSearchMatches.forEachIndexed { idx, entry ->
                                    CredentialInsetRow(entry = entry, onClick = { detailEntryId = entry.id })
                                    if (idx < homeSearchMatches.lastIndex) InsetHairline(startIndent = 64.dp)
                                }
                            }
                        }
                    }
                } else {
                    // Exact 2x4 Vaultly / Apple Passwords Category Grid
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                VaultCategoryTile("All", allLoginsCount, Icons.Rounded.Key, colors.accentBlue, { activeBucket = PwBucket.ALL }, Modifier.weight(1f))
                                VaultCategoryTile("Passkeys", activePasskeys.size, Icons.Rounded.Badge, colors.accentMint, { activeBucket = PwBucket.PASSKEYS }, Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                VaultCategoryTile("Codes", codesCount, Icons.Rounded.Schedule, colors.accentIndigo, { showAuthenticator = true }, Modifier.weight(1f))
                                VaultCategoryTile("Wi-Fi", wifiCount, Icons.Rounded.Wifi, colors.accentTeal, { activeBucket = PwBucket.WIFI }, Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                VaultCategoryTile("Security", securityIssuesCount, Icons.Rounded.GppMaybe, colors.dangerRed, { showSecurity = true }, Modifier.weight(1f))
                                VaultCategoryTile("Deleted", deletedCount, Icons.Rounded.Delete, colors.textMuted, { activeBucket = PwBucket.DELETED }, Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                VaultCategoryTile("Favorites", favCount, Icons.Rounded.Star, colors.accentAmber, { activeBucket = PwBucket.FAVORITES }, Modifier.weight(1f))
                                VaultCategoryTile("Notes", notesCount, Icons.AutoMirrored.Rounded.Note, colors.accentYellow, { activeBucket = PwBucket.NOTES }, Modifier.weight(1f))
                            }
                        }
                    }

                    // Vaultly centered encryption footer
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "${activeEntries.size} items · encrypted on this device only",
                                fontSize = 12.5.sp,
                                color = colors.textMuted,
                                style = MaterialTheme.typography.labelMedium.tabular()
                            )
                        }
                    }

                    // Recently Updated inset grouped preview
                    val recentlyUpdated = activeEntries.sortedByDescending { it.updatedAt }.take(5)
                    if (recentlyUpdated.isNotEmpty()) {
                        item {
                            Column {
                                InsetSectionHeader("Recently Updated")
                                InsetGroupCard {
                                    recentlyUpdated.forEachIndexed { idx, entry ->
                                        CredentialInsetRow(entry = entry, onClick = { detailEntryId = entry.id })
                                        if (idx < recentlyUpdated.lastIndex) InsetHairline(startIndent = 64.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Filtered list view (exact `05-all-passwords.jpg` visual style)
            VaultLargeHeader(
                title = activeBucket.title,
                backLabel = "Passwords",
                onBack = { activeBucket = PwBucket.HOME; searchQuery = "" },
                trailing = {
                    if (activeBucket != PwBucket.PASSKEYS) {
                        IconButton(onClick = { sortAlpha = !sortAlpha }) {
                            Icon(Icons.Rounded.SwapVert, contentDescription = "Toggle sort", tint = colors.accentBlue, modifier = Modifier.size(24.dp))
                        }
                        if (activeBucket != PwBucket.DELETED) {
                            IconButton(onClick = { creatingEntry = true; editingEntry = null; prefilledPassword = null }) {
                                Icon(Icons.Rounded.Add, contentDescription = "Add", tint = colors.accentBlue, modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                }
            )

            if (activeBucket == PwBucket.PASSKEYS) {
                val statusTint = when (passkeyStatus) {
                    PasskeyProviderStatus.ACTIVE -> colors.accentMint
                    PasskeyProviderStatus.NOT_SELECTED -> colors.accentAmber
                    PasskeyProviderStatus.UNSUPPORTED_ANDROID_VERSION -> colors.textMuted
                }
                val hasUv = remember(passkeyStatus) { PasskeyProviderSupport.hasDeviceUserVerification(context) }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        GlassCard(cornerRadius = 22.dp, accentGlow = statusTint) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Rounded.Badge, contentDescription = null, tint = statusTint, modifier = Modifier.size(38.dp))
                                GlassStatusBadge(label = passkeyStatus.label, tint = statusTint)
                                Text(
                                    text = when (passkeyStatus) {
                                        PasskeyProviderStatus.ACTIVE -> "VAULTX is active as a system credential provider on this device."
                                        PasskeyProviderStatus.NOT_SELECTED -> "Select VAULTX in Android Settings to create and use device-bound passkeys in supported apps."
                                        PasskeyProviderStatus.UNSUPPORTED_ANDROID_VERSION -> "System passkey providers require Android 14 (API 34) or higher. Passwords, Autofill, and offline 2FA Codes continue working normally."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textMuted,
                                    textAlign = TextAlign.Center
                                )
                                if (passkeyStatus == PasskeyProviderStatus.ACTIVE && !hasUv) {
                                    Text(
                                        text = "Set a screen lock or fingerprint in Android Settings to create or sign passkeys.",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.accentAmber,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                if (passkeyStatus != PasskeyProviderStatus.UNSUPPORTED_ANDROID_VERSION) {
                                    GlassButton(
                                        text = if (passkeyStatus == PasskeyProviderStatus.ACTIVE) "Manage System Provider" else "Enable in Android Settings",
                                        primary = passkeyStatus != PasskeyProviderStatus.ACTIVE,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            onBeforeExternalIntent()
                                            runCatching {
                                                context.startActivity(PasskeyProviderSupport.createProviderSettingsIntent(context))
                                            }.onFailure {
                                                onShowMessage("Open Android Settings → Passwords, passkeys & autofill.", true)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        InsetSectionHeader("Stored Passkeys (${activePasskeys.size})")
                        if (activePasskeys.isEmpty()) {
                            InsetGroupCard {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("No passkeys yet", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                                    Text(
                                        "When a supported Android app asks to create a passkey, choose VAULTX to store a non-exportable ES256 key in Android Keystore on this device.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.textMuted,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else {
                            InsetGroupCard {
                                activePasskeys.sortedByDescending { it.lastUsedAt.coerceAtLeast(it.createdAt) }.forEachIndexed { idx, pk ->
                                    val keyPresent = remember(pk.keystoreAlias, pk.isBackupRestoredMetadataOnly) {
                                        !pk.isBackupRestoredMetadataOnly && PasskeyKeystore.hasKey(pk.keystoreAlias)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { selectedPasskey = pk }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        SiteMonogramBadge(title = pk.displayTitle(), size = 38.dp, cornerRadius = 10.dp)
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(pk.displayTitle(), style = MaterialTheme.typography.titleMedium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(pk.displaySubtitle(), style = MaterialTheme.typography.bodyMedium, color = colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            GlassStatusBadge(
                                                label = if (keyPresent) "Device-bound" else "Metadata only — key on original device",
                                                tint = if (keyPresent) colors.accentMint else colors.accentAmber
                                            )
                                        }
                                        if (pk.isFavorite) {
                                            Icon(Icons.Rounded.Star, contentDescription = null, tint = colors.accentAmber, modifier = Modifier.size(16.dp))
                                        }
                                        InsetChevron()
                                    }
                                    if (idx < activePasskeys.lastIndex) InsetHairline(startIndent = 66.dp)
                                }
                            }
                        }
                    }

                    item {
                        InsetSectionFooter(
                            "Passkey backup & compatibility: VAULTX generates non-exportable Android Keystore ES256 (P-256) keys. " +
                                "Backups preserve metadata only — never private keys. Restored passkeys on a new device must be re-registered with the site/app (or synced by its original provider). " +
                                "Browser web-origin passkeys require a verified privileged browser allowlist and are rejected until configured."
                        )
                    }
                }

                selectedPasskey?.let { pk ->
                    val latest = payload.passkeys.firstOrNull { it.id == pk.id } ?: pk
                    val keyPresent = !latest.isBackupRestoredMetadataOnly && PasskeyKeystore.hasKey(latest.keystoreAlias)
                    val dateFmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
                    AlertDialog(
                        onDismissRequest = { selectedPasskey = null },
                        containerColor = colors.surface,
                        title = {
                            ProtectDialogWindow(flagSecureEnabled)
                            Text(latest.displayTitle(), color = colors.textPrimary)
                        },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                GlassStatusBadge(
                                    label = if (keyPresent) "Active · Android Keystore" else "Metadata only — cannot sign here",
                                    tint = if (keyPresent) colors.accentMint else colors.accentAmber
                                )
                                Text("RP ID: ${latest.rpId}", color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                                Text("Account: ${latest.displaySubtitle()}", color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                                Text("Credential ID: ${latest.shortCredentialId()}", color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                                Text("Algorithm: ES256 (EC P-256)", color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                                val keySecurityLabel = if (keyPresent) PasskeyKeystore.securityLevel(latest.keystoreAlias).label else "Not on this device"
                                Text("Storage: Non-exportable · $keySecurityLabel", color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                                Text("Sign count: ${latest.signCount}", color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                                if (latest.lastUsedAt > 0L) {
                                    Text("Last used: ${dateFmt.format(Date(latest.lastUsedAt))}", color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                                }
                                Text(
                                    "Backup policy: Metadata & public key only. Private key is never exported.",
                                    color = colors.accentAmber,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                scope.launch { repo.togglePasskeyFavorite(latest.id) }
                            }) { Text(if (latest.isFavorite) "Unfavorite" else "Favorite") }
                        },
                        dismissButton = {
                            Row {
                                TextButton(onClick = {
                                    pendingDeletePasskey = latest
                                    selectedPasskey = null
                                }) { Text("Delete", color = colors.dangerRed) }
                                TextButton(onClick = { selectedPasskey = null }) { Text("Close") }
                            }
                        }
                    )
                }

                pendingDeletePasskey?.let { pk ->
                    AlertDialog(
                        onDismissRequest = { pendingDeletePasskey = null },
                        containerColor = colors.surface,
                        title = {
                            ProtectDialogWindow(flagSecureEnabled)
                            Text("Delete Passkey?", color = colors.textPrimary)
                        },
                        text = {
                            Text(
                                "This permanently deletes the passkey metadata for ${pk.displayTitle()} (${pk.displaySubtitle()}) and removes its non-exportable key from Android Keystore. Remove it from the app or service too.",
                                color = colors.textMuted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        confirmButton = {
                            Button(
                                colors = ButtonDefaults.buttonColors(containerColor = colors.dangerRed, contentColor = Color.White),
                                onClick = {
                                    pendingDeletePasskey = null
                                    scope.launch {
                                        repo.deletePasskeyPermanently(pk.id)
                                        onShowMessage("Passkey and Keystore key deleted", false)
                                    }
                                }
                            ) { Text("Delete") }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingDeletePasskey = null }) { Text("Cancel") }
                        }
                    )
                }
            } else {
                val bucketItems = remember(payload.entries, activeBucket, searchQuery, sortAlpha) {
                    val q = searchQuery.trim().lowercase()
                    payload.entries.filter { e ->
                        val ok = when (activeBucket) {
                            PwBucket.ALL -> !e.isDeleted && e.type == VaultEntryType.LOGIN
                            PwBucket.WIFI -> !e.isDeleted && e.type == VaultEntryType.WIFI
                            PwBucket.NOTES -> !e.isDeleted && e.type == VaultEntryType.SECURE_NOTE
                            PwBucket.FAVORITES -> !e.isDeleted && e.isFavorite
                            PwBucket.DELETED -> e.isDeleted
                            else -> !e.isDeleted
                        }
                        val matchQ = q.isEmpty() ||
                            e.title.lowercase().contains(q) ||
                            e.username.lowercase().contains(q) ||
                            e.email.lowercase().contains(q) ||
                            e.url.lowercase().contains(q)
                        ok && matchQ
                    }.let { list ->
                        if (sortAlpha) list.sortedBy { it.title.lowercase() }
                        else list.sortedByDescending { it.updatedAt }
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        VaultSearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it.take(60) },
                            placeholder = "Search"
                        )
                    }

                    if (bucketItems.isEmpty()) {
                        item {
                            InsetGroupCard {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = if (activeBucket == PwBucket.DELETED) "No Recently Deleted Items" else "No items yet",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.textPrimary
                                    )
                                    if (activeBucket == PwBucket.DELETED) {
                                        Text("Deleted entries are kept for 30 days before permanent removal.", style = MaterialTheme.typography.bodyMedium, color = colors.textMuted, textAlign = TextAlign.Center)
                                    } else {
                                        Button(onClick = { creatingEntry = true; editingEntry = null; prefilledPassword = null }) { Text("Add Entry") }
                                    }
                                }
                            }
                        }
                    } else if (sortAlpha) {
                        val grouped = bucketItems.groupBy {
                            it.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "#"
                        }.toSortedMap()

                        grouped.forEach { (letter, group) ->
                            item(key = "grp_$letter") {
                                Column {
                                    InsetSectionHeader(letter)
                                    InsetGroupCard {
                                        group.forEachIndexed { idx, entry ->
                                            CredentialInsetRow(entry = entry, onClick = { detailEntryId = entry.id })
                                            if (idx < group.lastIndex) InsetHairline(startIndent = 64.dp)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        item {
                            InsetGroupCard {
                                bucketItems.forEachIndexed { idx, entry ->
                                    CredentialInsetRow(entry = entry, onClick = { detailEntryId = entry.id })
                                    if (idx < bucketItems.lastIndex) InsetHairline(startIndent = 64.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Detail full-screen view (exact `06-detail.jpg` / `06-detail-dark.jpg`)
    detailEntryId?.let { id ->
        val entry = payload.entries.find { it.id == id }
        if (entry != null) {
            PasswordDetailDialog(
                entry = entry,
                flagSecureEnabled = flagSecureEnabled,
                requireAuthForSensitive = requireAuthForSensitive,
                onAuthenticateSensitive = onAuthenticateSensitive,
                onBack = { detailEntryId = null },
                onEdit = { editingEntry = entry; prefilledPassword = null },
                onToggleFavorite = { scope.launch { repo.toggleEntryFavorite(entry.id) } },
                onMoveToTrash = {
                    scope.launch {
                        repo.moveToTrash(entry.id)
                        detailEntryId = null
                        onShowMessage("Moved to Deleted (30 days)", false)
                    }
                },
                onRestore = {
                    scope.launch {
                        repo.restoreFromTrash(entry.id)
                        detailEntryId = null
                        onShowMessage("Restored", false)
                    }
                },
                onDeleteForever = {
                    scope.launch {
                        repo.deletePermanently(entry.id)
                        detailEntryId = null
                        onShowMessage("Deleted permanently", false)
                    }
                },
                onCopied = { onShowMessage(it, false) }
            )
        } else {
            detailEntryId = null
        }
    }

    if (creatingEntry || editingEntry != null) {
        EntryEditorDialog(
            initial = editingEntry,
            prefilledPassword = prefilledPassword,
            defaultType = when (activeBucket) {
                PwBucket.WIFI -> VaultEntryType.WIFI
                PwBucket.NOTES -> VaultEntryType.SECURE_NOTE
                else -> VaultEntryType.LOGIN
            },
            flagSecureEnabled = flagSecureEnabled,
            onDismiss = { creatingEntry = false; editingEntry = null; prefilledPassword = null },
            onSave = { entry ->
                scope.launch {
                    try {
                        repo.saveEntry(entry)
                        creatingEntry = false
                        editingEntry = null
                        prefilledPassword = null
                        onShowMessage("Saved encrypted", false)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        onShowMessage(
                            e.message?.takeIf { it.isNotBlank() }?.let { "Could not save entry: $it" }
                                ?: "Could not save entry. Please try again.",
                            true
                        )
                    }
                }
            }
        )
    }

    if (showGenerator) {
        PasswordGeneratorDialog(
            flagSecureEnabled = flagSecureEnabled,
            onDismiss = { showGenerator = false },
            onUseAsNewLogin = { generated ->
                showGenerator = false
                prefilledPassword = generated
                editingEntry = null
                creatingEntry = true
            },
            onCopied = { onShowMessage(it, false) }
        )
    }

    if (showAuthenticator) {
        AuthenticatorDialog(
            entries = payload.entries,
            flagSecureEnabled = flagSecureEnabled,
            onAddTotp = { e ->
                scope.launch {
                    try {
                        repo.saveEntry(e)
                        onShowMessage("Code added", false)
                    } catch (ex: kotlinx.coroutines.CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        onShowMessage(
                            ex.message?.takeIf { it.isNotBlank() }?.let { "Could not save code: $it" }
                                ?: "Could not save code. Please try again.",
                            true
                        )
                    }
                }
            },
            onCopied = { onShowMessage(it, false) },
            onDismiss = { showAuthenticator = false }
        )
    }

    if (showSecurity) {
        SecurityRecommendationsDialog(
            report = securityReport,
            flagSecureEnabled = flagSecureEnabled,
            onOpenEntry = { e -> showSecurity = false; detailEntryId = e.id },
            onDismiss = { showSecurity = false }
        )
    }

    pendingCsvPreview?.let { result ->
        AlertDialog(
            onDismissRequest = { pendingCsvPreview = null },
            containerColor = colors.surface,
            title = {
                ProtectDialogWindow(flagSecureEnabled)
                Text("Import CSV", color = colors.textPrimary)
            },
            text = {
                val truncationNote = if (result.truncated) {
                    " Note: Only the first ${CsvImporter.MAX_IMPORT_ROWS} rows are included; remaining rows were skipped."
                } else ""
                Text(
                    "Import ${result.entries.size} login(s) into your encrypted vault? (${result.skippedRows} empty row(s) skipped.)$truncationNote Delete the plaintext CSV file afterwards.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textMuted
                )
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        repo.importEntries(result.entries)
                        pendingCsvPreview = null
                        onShowMessage("Imported ${result.entries.size} login(s)", false)
                    }
                }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { pendingCsvPreview = null }) { Text("Cancel") } }
        )
    }
}

private fun qOrEmpty(q: String): String = q

@Composable
private fun CredentialInsetRow(entry: VaultEntry, onClick: () -> Unit) {
    val colors = VXColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SiteMonogramBadge(entry.title, size = 36.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = entry.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (entry.isFavorite) {
                    Icon(Icons.Rounded.Star, contentDescription = null, tint = colors.accentAmber, modifier = Modifier.size(14.dp))
                }
            }
            val sub = when (entry.type) {
                VaultEntryType.WIFI -> entry.wifiSsid.ifBlank { entry.wifiSecurity }
                VaultEntryType.SECURE_NOTE -> "Secure Note"
                else -> entry.username.ifBlank { entry.email.ifBlank { entry.category } }
            }
            Text(
                text = sub,
                fontSize = 14.sp,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (entry.totpSecret.isNotBlank()) {
            Icon(Icons.Rounded.Schedule, contentDescription = "Has 2FA", tint = colors.textTertiary, modifier = Modifier.size(16.dp))
        }
        InsetChevron()
    }
}

/** Exact `06-detail.jpg` / `06-detail-dark.jpg` detail screen with inline TOTP countdown ring. */
@Composable
private fun PasswordDetailDialog(
    entry: VaultEntry,
    flagSecureEnabled: Boolean = true,
    requireAuthForSensitive: Boolean = false,
    onAuthenticateSensitive: (reason: String, onSuccess: () -> Unit) -> Unit = { _, ok -> ok() },
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onToggleFavorite: () -> Unit,
    onMoveToTrash: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
    onCopied: (String) -> Unit
) {
    val context = LocalContext.current
    val colors = VXColors
    var revealPassword by remember(entry.id) { mutableStateOf(false) }
    var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    val dateFormat = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val strength = remember(entry.password) { PasswordSecurityAudit.estimateStrength(entry.password) }

    if (entry.totpSecret.isNotBlank()) {
        LaunchedEffect(entry.id) {
            while (true) {
                nowSec = System.currentTimeMillis() / 1000L
                delay(500L)
            }
        }
    }

    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ProtectDialogWindow(flagSecureEnabled)
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                // Minimal `< Back` ... `Edit` top bar
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onBack) {
                        Text("‹  Back", color = colors.accentBlue, fontSize = 17.sp)
                    }
                    if (!entry.isDeleted) {
                        TextButton(onClick = onEdit) {
                            Text("Edit", color = colors.accentBlue, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    // Header card with 48dp monogram, title, last modified date & gold star
                    item {
                        InsetGroupCard {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                SiteMonogramBadge(entry.title, size = 48.dp, cornerRadius = 12.dp)
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(entry.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "Last modified ${dateFormat.format(Date(entry.updatedAt))}",
                                        fontSize = 13.sp,
                                        color = colors.textMuted
                                    )
                                }
                                IconButton(onClick = onToggleFavorite) {
                                    Icon(
                                        Icons.Rounded.Star,
                                        contentDescription = "Favorite",
                                        tint = if (entry.isFavorite) colors.accentAmber else colors.textTertiary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Credentials inset group
                    val hasAnyCredField = entry.username.isNotBlank() || entry.email.isNotBlank() ||
                        entry.wifiSsid.isNotBlank() || entry.password.isNotBlank() || entry.totpSecret.isNotBlank()
                    if (hasAnyCredField) {
                        item {
                            InsetGroupCard {
                                var first = true
                                fun sep(): Boolean = (!first).also { first = false }

                                if (entry.wifiSsid.isNotBlank()) {
                                    if (sep()) InsetHairline()
                                    DetailCopyFieldRow("Network (SSID)", entry.wifiSsid, sensitive = false, onCopied = onCopied)
                                }
                                val userDisplay = entry.username.ifBlank { entry.email }
                                if (userDisplay.isNotBlank()) {
                                    if (sep()) InsetHairline()
                                    DetailCopyFieldRow("User Name", userDisplay, sensitive = false, onCopied = onCopied)
                                }
                                if (entry.password.isNotBlank()) {
                                    if (sep()) InsetHairline()
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        var justCopiedPw by remember(entry.id) { mutableStateOf(false) }
                                        LaunchedEffect(justCopiedPw) {
                                            if (justCopiedPw) {
                                                delay(1500L)
                                                justCopiedPw = false
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("Password", fontSize = 12.sp, color = colors.textMuted)
                                            AnimatedContent(
                                                targetState = revealPassword,
                                                transitionSpec = {
                                                    fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                                                },
                                                label = "PwReveal"
                                            ) { shown ->
                                                Text(
                                                    text = if (shown) entry.password else "•".repeat(entry.password.length.coerceIn(10, 16)),
                                                    fontSize = if (shown) 16.sp else 18.sp,
                                                    letterSpacing = if (shown) 0.3.sp else 1.5.sp,
                                                    color = colors.textPrimary,
                                                    style = MaterialTheme.typography.bodyLarge.tabular()
                                                )
                                            }
                                        }
                                        IconButton(onClick = {
                                            if (revealPassword) {
                                                revealPassword = false
                                            } else if (requireAuthForSensitive) {
                                                onAuthenticateSensitive("Reveal password") { revealPassword = true }
                                            } else {
                                                revealPassword = true
                                            }
                                        }) {
                                            Icon(
                                                if (revealPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = "Reveal password",
                                                tint = colors.accentBlue
                                            )
                                        }
                                        IconButton(onClick = {
                                            val doCopy = {
                                                SecureClipboard.copySensitive(context, "Password", entry.password, sensitive = true)
                                                justCopiedPw = true
                                                onCopied("Password copied (clears in 30s)")
                                            }
                                            if (requireAuthForSensitive) {
                                                onAuthenticateSensitive("Copy password") { doCopy() }
                                            } else {
                                                doCopy()
                                            }
                                        }) {
                                            AnimatedContent(
                                                targetState = justCopiedPw,
                                                transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(120)) },
                                                label = "CopyConfirmIcon"
                                            ) { copied ->
                                                Icon(
                                                    if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                                    contentDescription = "Copy password",
                                                    tint = if (copied) colors.accentMint else colors.accentBlue,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                if (entry.totpSecret.isNotBlank()) {
                                    if (sep()) InsetHairline()
                                    val cfg = TotpConfig(entry.totpSecret, digits = entry.totpDigits, periodSeconds = entry.totpPeriod, algorithm = TotpAlgorithm.fromLabel(entry.totpAlgorithm))
                                    val code = remember(entry.totpSecret, nowSec / cfg.periodSeconds) {
                                        runCatching { TotpEngine.generateCode(cfg, nowSec) }.getOrDefault("------")
                                    }
                                    val rem = TotpEngine.remainingSeconds(cfg.periodSeconds, nowSec)
                                    val urgent = rem <= 5
                                    val spaced = if (code.length == 6) "${code.substring(0, 3)} ${code.substring(3)}" else code
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("Verification Code", fontSize = 12.sp, color = colors.textMuted)
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Text(
                                                    text = spaced,
                                                    fontSize = 24.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = 1.sp,
                                                    color = if (urgent) colors.dangerRed else colors.textPrimary,
                                                    style = MaterialTheme.typography.headlineSmall.tabular()
                                                )
                                                TotpRingBadge(rem, rem.toFloat() / cfg.periodSeconds.toFloat(), urgent)
                                            }
                                        }
                                        AnimatedCopyIconButton(
                                            onCopy = {
                                                SecureClipboard.copySensitive(context, "Verification code", code, sensitive = true, clearAfterMs = 20_000L)
                                                onCopied("Code copied (clears in 20s)")
                                            },
                                            contentDescription = "Copy code",
                                            tint = colors.accentBlue
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Website section
                    if (entry.url.isNotBlank()) {
                        item {
                            Column {
                                InsetSectionHeader("Website")
                                InsetGroupCard {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(entry.url, fontSize = 16.sp, color = colors.accentBlue, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        AnimatedCopyIconButton(
                                            onCopy = {
                                                SecureClipboard.copySensitive(context, "Website", entry.url, sensitive = false)
                                                onCopied("Website copied")
                                            },
                                            contentDescription = "Copy URL",
                                            tint = colors.accentBlue
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Password strength section
                    if (entry.password.isNotBlank() && entry.type == VaultEntryType.LOGIN) {
                        item {
                            Column {
                                InsetSectionHeader("Security")
                                InsetGroupCard {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Password Strength", fontSize = 15.sp, color = colors.textPrimary)
                                            Text(
                                                strength.level.label,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = when (strength.level) {
                                                    StrengthLevel.VERY_WEAK, StrengthLevel.WEAK -> colors.dangerRed
                                                    StrengthLevel.FAIR -> colors.accentAmber
                                                    else -> colors.accentMint
                                                }
                                            )
                                        }
                                        StrengthSegmentsBar(strength.level)
                                        Text(strength.feedback, fontSize = 12.5.sp, color = colors.textMuted)
                                    }
                                }
                            }
                        }
                    }

                    // Notes section
                    if (entry.notes.isNotBlank()) {
                        item {
                            Column {
                                InsetSectionHeader("Notes")
                                InsetGroupCard {
                                    Text(entry.notes, fontSize = 15.sp, color = colors.textPrimary, modifier = Modifier.padding(16.dp))
                                }
                            }
                        }
                    }

                    // Password history section (collapsed by default with smooth expand/collapse)
                    if (entry.passwordHistory.isNotEmpty()) {
                        item {
                            var historyExpanded by remember(entry.id) { mutableStateOf(false) }
                            Column {
                                InsetSectionHeader("Password History")
                                InsetGroupCard {
                                    VaultExpandableSection(
                                        title = "${entry.passwordHistory.size} previous password(s)",
                                        subtitle = "Tap to ${if (historyExpanded) "hide" else "show"} change timestamps",
                                        expanded = historyExpanded,
                                        onToggle = { historyExpanded = !historyExpanded }
                                    ) {
                                        Column {
                                            entry.passwordHistory.forEachIndexed { idx, hist ->
                                                InsetHairline()
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text("••••••••••••", color = colors.textPrimary, fontSize = 15.sp)
                                                        Text("Changed ${dateFormat.format(Date(hist.changedAt))}", fontSize = 12.sp, color = colors.textMuted)
                                                    }
                                                    AnimatedCopyIconButton(
                                                        onCopy = {
                                                            SecureClipboard.copySensitive(context, "Previous password", hist.password, sensitive = true)
                                                            onCopied("Previous password copied (30s)")
                                                        },
                                                        contentDescription = "Copy previous password",
                                                        iconSize = 18.dp,
                                                        tint = colors.accentBlue
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Action card (blue Favorite / red Delete)
                    item {
                        InsetGroupCard {
                            if (entry.isDeleted) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable(onClick = onRestore).padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.RestoreFromTrash, contentDescription = null, tint = colors.accentBlue, modifier = Modifier.size(20.dp))
                                    Text("Restore Item", fontSize = 16.sp, color = colors.accentBlue)
                                }
                                InsetHairline()
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable(onClick = onDeleteForever).padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = colors.dangerRed, modifier = Modifier.size(20.dp))
                                    Text("Delete Permanently", fontSize = 16.sp, color = colors.dangerRed)
                                }
                            } else {
                                Text(
                                    text = if (entry.isFavorite) "Remove from Favorites" else "Add to Favorites",
                                    fontSize = 16.sp,
                                    color = colors.accentBlue,
                                    modifier = Modifier.fillMaxWidth().clickable(onClick = onToggleFavorite).padding(16.dp)
                                )
                                InsetHairline()
                                Text(
                                    text = "Delete",
                                    fontSize = 16.sp,
                                    color = colors.dangerRed,
                                    modifier = Modifier.fillMaxWidth().clickable(onClick = onMoveToTrash).padding(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailCopyFieldRow(label: String, value: String, sensitive: Boolean, onCopied: (String) -> Unit) {
    val context = LocalContext.current
    val colors = VXColors
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, fontSize = 12.sp, color = colors.textMuted)
            Text(value, fontSize = 16.sp, color = colors.textPrimary)
        }
        AnimatedCopyIconButton(
            onCopy = {
                SecureClipboard.copySensitive(context, label, value, sensitive = sensitive)
                onCopied(if (sensitive) "$label copied (clears in 30s)" else "$label copied")
            },
            contentDescription = "Copy $label",
            tint = colors.accentBlue
        )
    }
}

/** Exact `08-security.jpg` Security Recommendations screen. */
@Composable
private fun SecurityRecommendationsDialog(
    report: VaultSecurityReport,
    flagSecureEnabled: Boolean = true,
    onOpenEntry: (VaultEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = VXColors
    val reusedItems = report.reusedGroups.values.flatMap { group ->
        group.map { entry -> entry to (group.size - 1) }
    }
    val totalIssues = reusedItems.size + report.weakEntries.size

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ProtectDialogWindow(flagSecureEnabled)
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                VaultLargeHeader(
                    title = "Security",
                    backLabel = "Passwords",
                    onBack = onDismiss
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    item {
                        InsetGroupCard {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 26.dp, horizontal = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (totalIssues == 0) Icons.Rounded.Shield else Icons.Rounded.GppMaybe,
                                    contentDescription = null,
                                    tint = if (totalIssues == 0) colors.accentMint else colors.dangerRed,
                                    modifier = Modifier.size(46.dp)
                                )
                                Text(
                                    text = when (totalIssues) {
                                        0 -> "No Recommendations"
                                        1 -> "1 Security Recommendation"
                                        else -> "$totalIssues Security Recommendations"
                                    },
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "VAULTX checks your passwords for weaknesses and reuse on this device. Nothing is ever sent online.",
                                    fontSize = 14.sp,
                                    color = colors.textMuted,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "Health Score: ${report.healthScore}/100",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (report.healthScore >= 80) colors.accentMint else colors.accentAmber,
                                    style = MaterialTheme.typography.labelLarge.tabular()
                                )
                            }
                        }
                    }

                    if (reusedItems.isNotEmpty()) {
                        item {
                            Column {
                                InsetSectionHeader("Reused Passwords")
                                InsetGroupCard {
                                    reusedItems.forEachIndexed { idx, (entry, others) ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().clickable { onOpenEntry(entry) }.padding(horizontal = 16.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            SiteMonogramBadge(entry.title, size = 36.dp)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(entry.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                                                Text(
                                                    "Also used on $others other account${if (others == 1) "" else "s"}",
                                                    fontSize = 13.5.sp,
                                                    color = colors.textMuted
                                                )
                                            }
                                            InsetChevron()
                                        }
                                        if (idx < reusedItems.lastIndex) InsetHairline(startIndent = 64.dp)
                                    }
                                }
                                InsetSectionFooter("If one of these websites is breached, attackers can use the same password on the others.")
                            }
                        }
                    }

                    if (report.weakEntries.isNotEmpty()) {
                        item {
                            Column {
                                InsetSectionHeader("Weak Passwords")
                                InsetGroupCard {
                                    report.weakEntries.forEachIndexed { idx, entry ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().clickable { onOpenEntry(entry) }.padding(horizontal = 16.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            SiteMonogramBadge(entry.title, size = 36.dp)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(entry.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                                                Text("Easily guessed", fontSize = 13.5.sp, color = colors.textMuted)
                                            }
                                            InsetChevron()
                                        }
                                        if (idx < report.weakEntries.lastIndex) InsetHairline(startIndent = 64.dp)
                                    }
                                }
                                InsetSectionFooter("These passwords are easy to guess. Change them using the generator.")
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Exact `10-generator.jpg` Password Generator full-screen view. */
@Composable
fun PasswordGeneratorDialog(
    flagSecureEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onUseAsNewLogin: (String) -> Unit = {},
    onCopied: (String) -> Unit
) {
    val context = LocalContext.current
    val colors = VXColors
    var mode by remember { mutableIntStateOf(0) } // 0=Random, 1=Memorable, 2=PIN
    var length by remember { mutableFloatStateOf(20f) }
    var wordCount by remember { mutableFloatStateOf(5f) }
    var upper by remember { mutableStateOf(true) }
    var lower by remember { mutableStateOf(true) }
    var digits by remember { mutableStateOf(true) }
    var symbols by remember { mutableStateOf(true) }
    var avoidAmbiguous by remember { mutableStateOf(false) }
    var seed by remember { mutableIntStateOf(0) }

    val generated = remember(mode, length.toInt(), wordCount.toInt(), upper, lower, digits, symbols, avoidAmbiguous, seed) {
        when (mode) {
            1 -> PasswordGenerator.generatePassphrase(wordCount = wordCount.toInt())
            2 -> PasswordGenerator.generatePin(length = length.toInt().coerceIn(4, 12))
            else -> PasswordGenerator.generateRandom(
                length = length.toInt(),
                includeUpper = upper,
                includeLower = lower,
                includeDigits = digits,
                includeSymbols = symbols,
                avoidAmbiguous = avoidAmbiguous
            )
        }
    }
    val strength = remember(generated.value) { PasswordSecurityAudit.estimateStrength(generated.value) }
    val strengthColor = when (strength.level) {
        StrengthLevel.VERY_WEAK, StrengthLevel.WEAK -> colors.dangerRed
        StrengthLevel.FAIR -> colors.accentAmber
        else -> colors.accentMint
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ProtectDialogWindow(flagSecureEnabled)
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                VaultLargeHeader(
                    title = "Generator",
                    backLabel = "Passwords",
                    onBack = onDismiss
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Hero color-coded password card
                    item {
                        InsetGroupCard {
                            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    ColoredPasswordDisplay(generated.value)
                                }
                                StrengthSegmentsBar(strength.level)
                                Text(
                                    text = "${strength.level.label} · ${generated.entropyBits.toInt()} bits of entropy",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = strengthColor,
                                    style = MaterialTheme.typography.labelMedium.tabular()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = {
                                            SecureClipboard.copySensitive(context, "Generated password", generated.value, sensitive = true)
                                            onCopied("Copied (clears in 30s)")
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentBlue, contentColor = Color.White),
                                        modifier = Modifier.weight(1f).height(48.dp)
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Copy", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(colors.accentBlue.copy(alpha = 0.14f))
                                            .clickable { seed++ },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = "Regenerate", tint = colors.accentBlue, modifier = Modifier.size(22.dp))
                                    }
                                }
                                TextButton(
                                    onClick = { onUseAsNewLogin(generated.value) },
                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                ) {
                                    Text("Save as New Login", color = colors.accentBlue, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }

                    // Capsule segmented control
                    item {
                        VaultSegmentedControl(
                            options = listOf("Random", "Memorable", "PIN"),
                            selectedIndex = mode,
                            onSelect = { mode = it }
                        )
                    }

                    // Length / Word Count Card
                    item {
                        InsetGroupCard {
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                                when (mode) {
                                    1 -> {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Words", fontSize = 16.sp, color = colors.textPrimary)
                                            Text("${wordCount.toInt()}", fontSize = 16.sp, color = colors.textMuted, style = MaterialTheme.typography.bodyLarge.tabular())
                                        }
                                        Slider(
                                            value = wordCount,
                                            onValueChange = { wordCount = it },
                                            valueRange = 3f..8f,
                                            steps = 4,
                                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = colors.accentBlue)
                                        )
                                    }
                                    2 -> {
                                        val digitsLen = length.toInt().coerceIn(4, 12)
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Digits", fontSize = 16.sp, color = colors.textPrimary)
                                            Text("$digitsLen", fontSize = 16.sp, color = colors.textMuted, style = MaterialTheme.typography.bodyLarge.tabular())
                                        }
                                        Slider(
                                            value = length.coerceIn(4f, 12f),
                                            onValueChange = { length = it },
                                            valueRange = 4f..12f,
                                            steps = 7,
                                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = colors.accentBlue)
                                        )
                                    }
                                    else -> {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Length", fontSize = 16.sp, color = colors.textPrimary)
                                            Text("${length.toInt()}", fontSize = 16.sp, color = colors.textMuted, style = MaterialTheme.typography.bodyLarge.tabular())
                                        }
                                        Slider(
                                            value = length,
                                            onValueChange = { length = it },
                                            valueRange = 8f..48f,
                                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = colors.accentBlue)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Character options card with Apple-green switches
                    if (mode == 0) {
                        item {
                            InsetGroupCard {
                                GeneratorSwitchRow("Uppercase (A–Z)", upper) { upper = it }
                                InsetHairline()
                                GeneratorSwitchRow("Lowercase (a–z)", lower) { lower = it }
                                InsetHairline()
                                GeneratorSwitchRow("Numbers (0–9)", digits) { digits = it }
                                InsetHairline()
                                GeneratorSwitchRow("Symbols (!@#\$)", symbols) { symbols = it }
                                InsetHairline()
                                GeneratorSwitchRow("Avoid Ambiguous", avoidAmbiguous) { avoidAmbiguous = it }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GeneratorSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 16.sp, color = VXColors.textPrimary)
        VaultSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun PasswordVaultGate(
    hasVault: Boolean,
    canUseBiometric: Boolean,
    onCreate: (String, (String) -> Unit) -> Unit,
    onUnlock: (String, (String) -> Unit) -> Unit,
    onBiometricUnlock: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = VXColors
    var pw by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize().background(colors.background).padding(20.dp), contentAlignment = Alignment.Center) {
        Column(modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(colors.accentBlue),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
            }
            Text(
                text = if (hasVault) "Passwords Locked" else "Set Up Passwords",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary
            )
            Text(
                text = if (hasVault) "Enter your master password to unlock logins, 2FA codes, notes, and wallet cards."
                else "Create a master password (8+ chars). It derives your encryption key and is never stored.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textMuted,
                textAlign = TextAlign.Center
            )
            InsetGroupCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = pw,
                        onValueChange = { pw = it; error = null },
                        label = { Text(if (hasVault) "Master Password" else "New Master Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!hasVault) {
                        OutlinedTextField(
                            value = confirm,
                            onValueChange = { confirm = it; error = null },
                            label = { Text("Confirm Master Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    error?.let { Text(it, color = colors.dangerRed, style = MaterialTheme.typography.bodyMedium) }
                    Button(
                        enabled = !busy && pw.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentBlue, contentColor = Color.White),
                        onClick = {
                            if (!hasVault) {
                                when {
                                    pw.length < 8 -> error = "Use at least 8 characters."
                                    pw != confirm -> error = "Passwords do not match."
                                    else -> {
                                        busy = true
                                        onCreate(pw) { msg -> busy = false; error = msg }
                                    }
                                }
                            } else {
                                busy = true
                                onUnlock(pw) { msg -> busy = false; error = msg }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        else Text(if (hasVault) "Unlock" else "Create Encrypted Vault", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (hasVault && canUseBiometric) {
                OutlinedButton(onClick = onBiometricUnlock) {
                    Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Unlock with Fingerprint")
                }
            } else if (hasVault) {
                Text(
                    text = "Tip: After unlocking once, enable Settings → Security → Vault Key Biometric Bind so one fingerprint unlocks everything.",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntryEditorDialog(
    initial: VaultEntry?,
    prefilledPassword: String?,
    defaultType: VaultEntryType,
    flagSecureEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (VaultEntry) -> Unit
) {
    val colors = VXColors
    var type by remember { mutableStateOf(initial?.type ?: defaultType) }
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var category by remember { mutableStateOf(initial?.category ?: LoginCategories.OTHER) }
    var url by remember { mutableStateOf(initial?.url.orEmpty()) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var email by remember { mutableStateOf(initial?.email.orEmpty()) }
    var password by remember { mutableStateOf(prefilledPassword ?: initial?.password.orEmpty()) }
    var ssid by remember { mutableStateOf(initial?.wifiSsid.orEmpty()) }
    var totpSecret by remember { mutableStateOf(initial?.totpSecret.orEmpty()) }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }
    var showPw by remember { mutableStateOf(prefilledPassword != null) }

    val strength = remember(password) { PasswordSecurityAudit.estimateStrength(password) }
    val typeOptions = listOf(VaultEntryType.LOGIN, VaultEntryType.WIFI, VaultEntryType.SECURE_NOTE)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            ProtectDialogWindow(flagSecureEnabled)
            Text(if (initial == null) "New Item" else "Edit Item", color = colors.textPrimary)
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VaultSegmentedControl(
                    options = typeOptions.map { it.label },
                    selectedIndex = typeOptions.indexOf(type).coerceAtLeast(0),
                    onSelect = { type = typeOptions[it] }
                )
                OutlinedTextField(title, { title = it.take(80) }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (type == VaultEntryType.LOGIN) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LoginCategories.ALL.forEach { cat ->
                            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
                        }
                    }
                    OutlinedTextField(url, { url = it.take(250) }, label = { Text("Website") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(username, { username = it.take(120) }, label = { Text("User Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(email, { email = it.take(120) }, label = { Text("Email (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                if (type == VaultEntryType.WIFI) {
                    OutlinedTextField(ssid, { ssid = it.take(80) }, label = { Text("Wi-Fi Name (SSID)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                if (type != VaultEntryType.SECURE_NOTE) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            Row {
                                IconButton(onClick = { password = PasswordGenerator.generateRandom(20).value; showPw = true }) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = "Generate", tint = colors.accentBlue)
                                }
                                IconButton(onClick = { showPw = !showPw }) {
                                    Icon(if (showPw) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, contentDescription = "Reveal")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (password.isNotEmpty()) {
                        StrengthSegmentsBar(strength.level)
                        Text("${strength.level.label} · ${strength.feedback}", fontSize = 12.sp, color = colors.textMuted)
                    }
                }
                if (type == VaultEntryType.LOGIN) {
                    OutlinedTextField(totpSecret, { totpSecret = it.trim() }, label = { Text("Verification Code Key (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(notes, { notes = it.take(1000) }, label = { Text("Notes") }, maxLines = 4, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(enabled = title.isNotBlank(), onClick = {
                onSave(
                    (initial ?: VaultEntry(title = title.trim())).copy(
                        type = type,
                        title = title.trim(),
                        category = category,
                        url = url.trim(),
                        username = username.trim(),
                        email = email.trim(),
                        password = password,
                        wifiSsid = ssid.trim(),
                        totpSecret = totpSecret.uppercase().replace(" ", ""),
                        notes = notes.trim()
                    )
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
