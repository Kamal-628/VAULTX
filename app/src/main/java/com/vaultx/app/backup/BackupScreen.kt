package com.vaultx.app.backup

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vaultx.app.BuildConfig
import com.vaultx.app.data.VaultRepository
import com.vaultx.app.data.readableSize
import com.vaultx.app.passwords.PasswordVaultRepository
import com.vaultx.app.passwords.VaultEntryType
import com.vaultx.app.storage.BoundedStreamReader
import com.vaultx.app.ui.GlassButton
import com.vaultx.app.ui.GlassCard
import com.vaultx.app.ui.GlassDialog
import com.vaultx.app.ui.GlassSettingsRow
import com.vaultx.app.ui.GlassStatusBadge
import com.vaultx.app.ui.InsetHairline
import com.vaultx.app.ui.InsetSectionHeader
import com.vaultx.app.ui.ProtectDialogWindow
import com.vaultx.app.ui.VXColors
import com.vaultx.app.ui.VaultLargeHeader
import com.vaultx.app.ui.VaultSwitch
import com.vaultx.app.ui.tabular
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import javax.crypto.Cipher

@Composable
fun BackupDialog(
    docRepo: VaultRepository,
    pwRepo: PasswordVaultRepository,
    backupManager: DriveBackupManager,
    documentCount: Int = 0,
    documentFileCount: Int = 0,
    currentPreferences: BackupPreferences? = null,
    onApplyRestoredPreferences: (BackupPreferences) -> Unit = {},
    lastLocalBackupAtMs: Long = 0L,
    lastLocalBackupName: String? = null,
    onLocalBackupSaved: (String) -> Unit = {},
    encryptRestoredFiles: Boolean = false,
    flagSecureEnabled: Boolean = true,
    canUseBiometric: Boolean = false,
    onRequestBiometricUnlock: (cipher: Cipher, onSuccess: (Cipher?) -> Unit, onError: (String?) -> Unit) -> Unit = { _, _, onErr ->
        onErr("Biometric unlock unavailable — enter your master password.")
    },
    onBeforeExternalIntent: () -> Unit,
    onCelebrate: () -> Unit = {},
    onShowMessage: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = VXColors
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    val pwUnlocked by pwRepo.unlocked.collectAsState()
    val pwPayload by pwRepo.payload.collectAsState()
    val pwVaultExists by pwRepo.hasVault.collectAsState()
    val pwLockedWithData = pwVaultExists && !pwUnlocked
    val pwBioReady = canUseBiometric && pwRepo.hasBiometricKey()

    var driveState by remember { mutableStateOf(backupManager.loadState()) }
    var busy by remember { mutableStateOf(false) }
    var exportStatus by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var lastRestoreReport by remember { mutableStateOf<RestoreSummary?>(null) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    var driveStatus by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var authExpired by remember { mutableStateOf(false) }

    var pendingExportPassphrase by remember { mutableStateOf<String?>(null) }
    var pendingCloudUploadPassphrase by remember { mutableStateOf<Boolean>(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showUnlockVaultDialog by remember { mutableStateOf(false) }
    var showOAuthInfo by remember { mutableStateOf(false) }
    var pendingRestoreBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingRestoreGateBundle by remember { mutableStateOf<BackupBundle?>(null) }
    var pendingEmptyVaultConfirmBundle by remember { mutableStateOf<BackupBundle?>(null) }
    var partialRestoreBundle by remember { mutableStateOf<BackupBundle?>(null) }
    var pendingConsentEmail by remember { mutableStateOf<String?>(null) }

    val runBundleRestore: (BackupBundle, CharArray?) -> Unit = { bundle, newVaultPass ->
        scope.launch {
            busy = true
            restoreError = null
            lastRestoreReport = null
            try {
                val summary = backupManager.restoreFromBundle(
                    bundle = bundle,
                    newVaultPassphrase = newVaultPass,
                    docRepo = docRepo,
                    pwRepo = pwRepo,
                    encryptFiles = encryptRestoredFiles,
                    currentLockTimeoutSeconds = currentPreferences?.lockTimeoutSeconds
                )
                summary.restoredPreferences?.let { onApplyRestoredPreferences(it) }
                lastRestoreReport = summary
                partialRestoreBundle = if (summary.passwordVaultWasLocked) bundle else null
                if (summary.isComplete) onCelebrate()
                val msg = if (summary.isComplete) {
                    "Restored ${summary.restoredDocs} docs, ${summary.restoredCards} cards, ${summary.restoredPasswords} logins, ${summary.restoredTotp} 2FA"
                } else {
                    "Partial restore: unlock Passwords & Cards Vault to finish"
                }
                onShowMessage(msg, !summary.isComplete)
            } catch (e: Exception) {
                val err = e.message ?: "Restore failed."
                restoreError = err
                onShowMessage(err, true)
            } finally {
                newVaultPass?.fill('\u0000')
                busy = false
            }
        }
    }

    val finishPendingPartialMerge: () -> Unit = {
        val pending = partialRestoreBundle
        val prev = lastRestoreReport
        if (pending != null && prev != null && pwRepo.unlocked.value) {
            scope.launch {
                busy = true
                try {
                    val updated = backupManager.mergePendingVaultFromBundle(pending, pwRepo, prev)
                    lastRestoreReport = updated
                    partialRestoreBundle = null
                    onShowMessage(
                        "Merged ${updated.restoredCards} card(s), ${updated.restoredPasswords} login(s), ${updated.restoredTotp} 2FA",
                        false
                    )
                } catch (e: Exception) {
                    onShowMessage(e.message ?: "Could not merge vault data.", true)
                } finally {
                    busy = false
                }
            }
        }
    }

    val triggerBiometricVaultUnlock: (() -> Unit) -> Unit = { afterUnlock ->
        val cipherResult = pwRepo.prepareBiometricUnlockCipher()
        cipherResult.onFailure { err ->
            onShowMessage(err.message ?: "Unlock with master password once to re-enable fingerprint.", true)
        }.onSuccess { cipher ->
            onRequestBiometricUnlock(
                cipher,
                { authedCipher ->
                    scope.launch {
                        val ok = authedCipher != null && pwRepo.unlockWithBiometricCipher(authedCipher)
                        if (ok) {
                            afterUnlock()
                        } else {
                            onShowMessage("Fingerprint unlock failed — enter master password.", true)
                        }
                    }
                },
                { err -> err?.let { onShowMessage(it, true) } }
            )
        }
    }

    // Live inventory for pre-backup summary
    val activeEntries = remember(pwPayload.entries) { pwPayload.entries.filter { !it.isDeleted } }
    val liveLogins = remember(activeEntries) { activeEntries.count { it.type == VaultEntryType.LOGIN } }
    val liveTotp = remember(activeEntries) { activeEntries.count { it.type == VaultEntryType.TOTP || it.totpSecret.isNotBlank() } }
    val liveWifi = remember(activeEntries) { activeEntries.count { it.type == VaultEntryType.WIFI } }
    val liveNotes = remember(activeEntries) { activeEntries.count { it.type == VaultEntryType.SECURE_NOTE } }
    val liveCards = pwPayload.walletCards.size
    val livePasskeys = remember(pwPayload.passkeys) { pwPayload.passkeys.count { !it.isDeleted } }

    suspend fun refreshFilesFor(email: String, token: String) {
        try {
            backupManager.refreshCloudBackups(email, token)
            driveState = backupManager.loadState()
            authExpired = false
        } catch (e: DriveAuthExpiredException) {
            backupManager.clearActiveToken()
            driveState = backupManager.loadState()
            authExpired = true
            driveStatus = (e.message ?: "Session expired — reconnect account.") to true
        } catch (e: Exception) {
            driveStatus = (e.message ?: "Could not load Drive backups.") to true
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val email = pendingConsentEmail
        pendingConsentEmail = null
        if (email == null) return@rememberLauncherForActivityResult
        if (result.resultCode != Activity.RESULT_OK) {
            driveStatus = "Authorization cancelled." to true
            onShowMessage("Google Drive authorization cancelled.", true)
            return@rememberLauncherForActivityResult
        }
        when (val outcome = GoogleIdentityDriveAuth.handleConsentResult(context, email, result.data)) {
            is IdentityAuthOutcome.Authorized -> {
                val staleToken = backupManager.setActiveSession(outcome.email, outcome.accessToken)
                driveState = backupManager.loadState()
                authExpired = false
                if (staleToken != null) {
                    lastRestoreReport = null
                    restoreError = null
                    pendingRestoreBytes = null
                    pendingRestoreGateBundle = null
                    pendingEmptyVaultConfirmBundle = null
                    partialRestoreBundle = null
                }
                driveStatus = "Connected to ${outcome.email}" to false
                onShowMessage("Connected ${outcome.email}", false)
                scope.launch {
                    busy = true
                    if (staleToken != null) GoogleIdentityDriveAuth.clearCachedToken(context, staleToken)
                    refreshFilesFor(outcome.email, outcome.accessToken)
                    busy = false
                }
            }
            is IdentityAuthOutcome.Failed -> {
                driveStatus = outcome.message to true
                onShowMessage(outcome.message, true)
            }
            is IdentityAuthOutcome.NeedsConsent -> Unit
        }
    }

    val startAuthorizeForEmail: (String) -> Unit = { email ->
        scope.launch {
            busy = true
            driveStatus = null
            when (val outcome = GoogleIdentityDriveAuth.authorizeForAccount(context, email)) {
                is IdentityAuthOutcome.Authorized -> {
                    val staleToken = backupManager.setActiveSession(outcome.email, outcome.accessToken)
                    driveState = backupManager.loadState()
                    authExpired = false
                    driveStatus = "Connected to ${outcome.email}" to false
                    onShowMessage("Connected ${outcome.email}", false)
                    if (staleToken != null) GoogleIdentityDriveAuth.clearCachedToken(context, staleToken)
                    refreshFilesFor(outcome.email, outcome.accessToken)
                }
                is IdentityAuthOutcome.NeedsConsent -> {
                    pendingConsentEmail = outcome.email
                    onBeforeExternalIntent()
                    consentLauncher.launch(IntentSenderRequest.Builder(outcome.intentSender).build())
                }
                is IdentityAuthOutcome.Failed -> {
                    driveStatus = outcome.message to true
                    onShowMessage(outcome.message, true)
                }
            }
            busy = false
        }
    }

    val accountChooserLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            driveStatus = "Account selection cancelled." to true
            return@rememberLauncherForActivityResult
        }
        val chosen = GoogleIdentityDriveAuth.extractChosenEmail(result.data)
        if (chosen == null) {
            driveStatus = "No Google account selected." to true
            return@rememberLauncherForActivityResult
        }
        if (chosen != driveState.connectedEmail) {
            lastRestoreReport = null
            restoreError = null
            pendingRestoreBytes = null
            pendingRestoreGateBundle = null
            pendingEmptyVaultConfirmBundle = null
            partialRestoreBundle = null
        }
        startAuthorizeForEmail(chosen)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val pass = pendingExportPassphrase
        pendingExportPassphrase = null
        if (uri == null || pass.isNullOrEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            exportStatus = null
            try {
                val built = backupManager.buildEncryptedArchive(
                    docRepo = docRepo,
                    pwRepo = pwRepo,
                    passphrase = pass.toCharArray(),
                    appVersion = BuildConfig.VERSION_NAME,
                    preferences = currentPreferences,
                    allowLockedPartial = false
                )
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(built.bytes) }
                        ?: error("Unable to open destination file.")
                }
                onLocalBackupSaved(built.fileName)
                val kb = (built.bytes.size / 1024).coerceAtLeast(1)
                val statusMsg = if (built.isComplete) {
                    "Full backup saved: ${built.fileName} ($kb KB)"
                } else {
                    "Partial backup saved (${built.failedFiles.size} file error(s))"
                }
                if (built.isComplete) onCelebrate()
                exportStatus = statusMsg to !built.isComplete
                onShowMessage(statusMsg, !built.isComplete)
            } catch (e: Exception) {
                val err = e.message ?: "Backup failed."
                exportStatus = err to true
                onShowMessage(err, true)
            } finally {
                busy = false
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            var readError: String? = null
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BoundedStreamReader.readBytesBounded(
                            stream,
                            BackupArchiveCodec.MAX_ARCHIVE_BYTES,
                            "Backup file exceeds maximum supported size (128 MB)."
                        )
                    }
                }.onFailure { err ->
                    readError = err.message
                }.getOrNull()
            }
            if (bytes == null || bytes.isEmpty()) {
                val msg = readError ?: "Could not read selected backup file."
                restoreError = msg
                onShowMessage(msg, true)
            } else {
                pendingRestoreBytes = bytes
            }
        }
    }

    val currentEmail = driveState.connectedEmail
    val currentToken = backupManager.currentAccessTokenFor(currentEmail)

    GlassDialog(onDismissRequest = onDismiss, flagSecureEnabled = flagSecureEnabled, fullScreen = true) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            VaultLargeHeader(
                title = "Backup & Drive",
                backLabel = "Done",
                onBack = onDismiss
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // SECTION 0: PRE-BACKUP CONTENTS SUMMARY
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        InsetSectionHeader("Backup Contents Summary")
                        GlassCard(cornerRadius = 20.dp, accentGlow = if (pwLockedWithData) colors.accentAmber else colors.accentViolet) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Ready to Back Up",
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary
                                    )
                                    GlassStatusBadge(
                                        label = if (pwLockedWithData) "Locked — incomplete" else "All categories ready",
                                        tint = if (pwLockedWithData) colors.accentAmber else colors.accentMint
                                    )
                                }
                                SummaryCountRow("Documents", documentCount.toString())
                                SummaryCountRow("Document files", documentFileCount.toString())
                                SummaryCountRow(
                                    "Wallet cards",
                                    if (pwLockedWithData) "Locked" else liveCards.toString(),
                                    warn = pwLockedWithData
                                )
                                SummaryCountRow(
                                    "Passwords",
                                    if (pwLockedWithData) "Locked" else liveLogins.toString(),
                                    warn = pwLockedWithData
                                )
                                SummaryCountRow(
                                    "2FA accounts",
                                    if (pwLockedWithData) "Locked" else liveTotp.toString(),
                                    warn = pwLockedWithData
                                )
                                SummaryCountRow(
                                    "Wi-Fi & Secure notes",
                                    if (pwLockedWithData) "Locked" else "${liveWifi + liveNotes} ($liveWifi Wi-Fi · $liveNotes notes)",
                                    warn = pwLockedWithData
                                )
                                SummaryCountRow(
                                    "Passkeys (metadata only)",
                                    if (pwLockedWithData) "Locked" else livePasskeys.toString(),
                                    warn = pwLockedWithData
                                )
                                if (!pwLockedWithData && livePasskeys > 0) {
                                    Text(
                                        "Device-bound passkey private keys stay in Android Keystore and are never exported.",
                                        color = colors.textMuted,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }

                                if (pwLockedWithData) {
                                    Spacer(Modifier.height(2.dp))
                                    if (pwBioReady) {
                                        GlassButton(
                                            text = "Unlock with Fingerprint",
                                            icon = Icons.Rounded.LockOpen,
                                            onClick = {
                                                triggerBiometricVaultUnlock {
                                                    onShowMessage("Password & Card Vault unlocked", false)
                                                    finishPendingPartialMerge()
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    GlassButton(
                                        text = "Unlock with Master Password",
                                        icon = Icons.Rounded.LockOpen,
                                        primary = !pwBioReady,
                                        onClick = { showUnlockVaultDialog = true },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                // SECTION 0B: LAST RESTORE REPORT (explicit per-category counts + skipped/failed reasons)
                if (lastRestoreReport != null || restoreError != null) {
                    item {
                        val rep = lastRestoreReport
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            InsetSectionHeader("Last Restore Report")
                            GlassCard(
                                cornerRadius = 20.dp,
                                accentGlow = when {
                                    restoreError != null -> colors.dangerRed
                                    rep?.isComplete == true -> colors.accentMint
                                    else -> colors.accentAmber
                                }
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    if (restoreError != null) {
                                        GlassStatusBadge(label = "Restore failed", tint = colors.dangerRed, icon = Icons.Rounded.ErrorOutline)
                                        Text(restoreError!!, color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                                    } else if (rep != null) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "Restore Summary",
                                                fontSize = 15.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.textPrimary
                                            )
                                            GlassStatusBadge(
                                                label = if (rep.isComplete) "Complete" else "Partial — action needed",
                                                tint = if (rep.isComplete) colors.accentMint else colors.accentAmber
                                            )
                                        }
                                        rep.archiveSummary?.let { arch ->
                                            Text(
                                                "Archive contained: ${arch.documents} doc(s) · ${arch.walletCards} card(s) · ${arch.passwords} login(s) · ${arch.totpAccounts} 2FA · ${arch.wifiRecords} Wi-Fi · ${arch.secureNotes} note(s)",
                                                color = colors.textMuted,
                                                style = MaterialTheme.typography.labelMedium.tabular()
                                            )
                                            if (arch.walletCards == 0 && arch.passwords == 0) {
                                                Text(
                                                    "This backup archive itself contained no wallet cards or passwords (likely created while the vault was locked on an older build).",
                                                    color = colors.accentAmber,
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                            }
                                        }
                                        SummaryCountRow("Documents restored", "${rep.restoredDocs} (${rep.restoredDocFiles} files)")
                                        SummaryCountRow("Wallet cards restored", rep.restoredCards.toString())
                                        SummaryCountRow("Passwords restored", rep.restoredPasswords.toString())
                                        SummaryCountRow("2FA accounts restored", rep.restoredTotp.toString())
                                        SummaryCountRow("Wi-Fi restored", rep.restoredWifi.toString())
                                        SummaryCountRow("Secure notes restored", rep.restoredNotes.toString())
                                        if (rep.restoredPasskeys > 0 || (rep.archiveSummary?.passkeys ?: 0) > 0) {
                                            SummaryCountRow(
                                                "Passkeys (metadata)",
                                                if (rep.vaultMerge.metadataOnlyPasskeys > 0) {
                                                    "${rep.restoredPasskeys} (${rep.vaultMerge.metadataOnlyPasskeys} metadata-only)"
                                                } else rep.restoredPasskeys.toString(),
                                                warn = rep.vaultMerge.metadataOnlyPasskeys > 0
                                            )
                                        }
                                        if (rep.passwordVaultCreated) {
                                            Text(
                                                "Created a new encrypted Password & Card Vault using your backup passphrase.",
                                                color = colors.accentMint,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                        if (rep.passwordVaultWasLocked && partialRestoreBundle != null) {
                                            Spacer(Modifier.height(4.dp))
                                            GlassButton(
                                                text = "Unlock & Merge Wallet Cards & Passwords",
                                                icon = Icons.Rounded.LockOpen,
                                                onClick = {
                                                    if (pwBioReady) {
                                                        triggerBiometricVaultUnlock { finishPendingPartialMerge() }
                                                    } else {
                                                        showUnlockVaultDialog = true
                                                    }
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        if (rep.skippedReasons.isNotEmpty()) {
                                            InsetHairline(startIndent = 0.dp)
                                            Text("Skipped:", color = colors.accentAmber, style = MaterialTheme.typography.labelLarge)
                                            rep.skippedReasons.forEach { reason ->
                                                Text("• $reason", color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                        if (rep.failedReasons.isNotEmpty()) {
                                            InsetHairline(startIndent = 0.dp)
                                            Text("Failed:", color = colors.dangerRed, style = MaterialTheme.typography.labelLarge)
                                            rep.failedReasons.forEach { reason ->
                                                Text("• $reason", color = colors.dangerRed, style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // SECTION 1: LOCAL ENCRYPTED BACKUP
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        InsetSectionHeader("Local Encrypted Backup")
                        GlassCard(cornerRadius = 22.dp, accentGlow = colors.accentMint) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = colors.accentMint)
                                        Text(
                                            "Portable .vaultx Archive",
                                            fontSize = 16.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textPrimary
                                        )
                                    }
                                    GlassStatusBadge(
                                        label = if (lastLocalBackupAtMs > 0L) "Backup available" else "Not backed up",
                                        tint = if (lastLocalBackupAtMs > 0L) colors.accentMint else colors.accentAmber
                                    )
                                }

                                GlassCard(cornerRadius = 14.dp) {
                                    GlassSettingsRow(
                                        icon = Icons.Rounded.Schedule,
                                        badgeColor = colors.accentVioletSolid,
                                        title = "Last local backup",
                                        subtitle = if (lastLocalBackupAtMs > 0L) {
                                            "${dateFormat.format(Date(lastLocalBackupAtMs))}${lastLocalBackupName?.let { " · $it" }.orEmpty()}"
                                        } else {
                                            "No local backup exported yet"
                                        },
                                        showChevron = false
                                    )
                                }

                                exportStatus?.let { (msg, isErr) ->
                                    GlassStatusBadge(
                                        label = msg,
                                        tint = if (isErr) colors.dangerRed else colors.accentMint,
                                        icon = if (isErr) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle
                                    )
                                }

                                GlassButton(
                                    text = if (pwLockedWithData) "Unlock Vault First to Back Up" else "Export Full Local Backup",
                                    icon = if (pwLockedWithData) Icons.Rounded.Lock else Icons.Rounded.Save,
                                    enabled = !busy,
                                    onClick = {
                                        if (pwLockedWithData) showUnlockVaultDialog = true
                                        else {
                                            pendingCloudUploadPassphrase = false
                                            showExportDialog = true
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                GlassButton(
                                    text = "Restore from File",
                                    icon = Icons.Rounded.Download,
                                    primary = false,
                                    enabled = !busy,
                                    onClick = {
                                        onBeforeExternalIntent()
                                        restoreLauncher.launch(arrayOf("*/*"))
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                // SECTION 2: PER-USER GOOGLE DRIVE BACKUP
                item {
                    val connected = currentEmail != null && currentToken != null
                    val badgeLabel = when {
                        authExpired -> "Auth expired"
                        connected -> "Connected"
                        currentEmail != null -> "Reconnect needed"
                        else -> "Disconnected"
                    }
                    val badgeTint = when {
                        authExpired -> colors.dangerRed
                        connected -> colors.accentMint
                        currentEmail != null -> colors.accentAmber
                        else -> colors.textMuted
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        InsetSectionHeader("Google Drive (Your Account)")
                        GlassCard(cornerRadius = 22.dp, accentGlow = if (connected) colors.accentMint else colors.accentViolet) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            if (connected) Icons.Rounded.CloudUpload else Icons.Rounded.CloudOff,
                                            contentDescription = null,
                                            tint = badgeTint
                                        )
                                        Text(
                                            "Personal Drive Sync",
                                            fontSize = 16.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textPrimary
                                        )
                                    }
                                    GlassStatusBadge(label = badgeLabel, tint = badgeTint)
                                }

                                driveStatus?.let { (msg, isErr) ->
                                    GlassStatusBadge(
                                        label = msg,
                                        tint = if (isErr) colors.dangerRed else colors.accentMint,
                                        icon = if (isErr) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle
                                    )
                                }

                                if (busy) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.accentViolet)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Working...", color = colors.textMuted, fontSize = 13.sp)
                                    }
                                }

                                GlassCard(cornerRadius = 14.dp) {
                                    GlassSettingsRow(
                                        icon = Icons.Rounded.AccountCircle,
                                        badgeColor = colors.accentBlue,
                                        title = "Google account",
                                        subtitle = currentEmail ?: "Not connected",
                                        showChevron = false
                                    )
                                    InsetHairline(startIndent = 58.dp)
                                    GlassSettingsRow(
                                        icon = Icons.Rounded.FolderOpen,
                                        badgeColor = colors.accentTeal,
                                        title = "Destination",
                                        value = GoogleDriveClient.FOLDER_NAME,
                                        showChevron = false
                                    )
                                    InsetHairline(startIndent = 58.dp)
                                    GlassSettingsRow(
                                        icon = Icons.Rounded.Schedule,
                                        badgeColor = colors.accentIndigo,
                                        title = "Last successful sync",
                                        value = if (driveState.lastBackupAt > 0L) dateFormat.format(Date(driveState.lastBackupAt)) else "Never",
                                        showChevron = false
                                    )
                                    InsetHairline(startIndent = 58.dp)
                                    GlassSettingsRow(
                                        icon = Icons.Rounded.Wifi,
                                        badgeColor = colors.accentMint,
                                        title = "Wi-Fi only uploads",
                                        subtitle = "Never use mobile data for backups",
                                        trailing = {
                                            VaultSwitch(
                                                checked = driveState.wifiOnly,
                                                onCheckedChange = {
                                                    backupManager.setWifiOnly(it)
                                                    driveState = backupManager.loadState()
                                                }
                                            )
                                        }
                                    )
                                    InsetHairline(startIndent = 58.dp)
                                    GlassSettingsRow(
                                        icon = Icons.Rounded.Sync,
                                        badgeColor = colors.accentAmber,
                                        title = "Auto-backup preference",
                                        subtitle = if (currentEmail != null) {
                                            "Saved preference only for $currentEmail — scheduled background backups are not yet enabled"
                                        } else {
                                            "Connect an account first — scheduled background backups are not yet enabled"
                                        },
                                        enabled = currentEmail != null,
                                        trailing = {
                                            VaultSwitch(
                                                checked = driveState.autoBackupEnabled,
                                                enabled = currentEmail != null,
                                                onCheckedChange = {
                                                    backupManager.setAutoBackupEnabled(it)
                                                    driveState = backupManager.loadState()
                                                }
                                            )
                                        }
                                    )
                                }

                                if (currentEmail == null) {
                                    GlassButton(
                                        text = "Connect Google Account",
                                        icon = Icons.Rounded.AccountCircle,
                                        enabled = !busy,
                                        onClick = {
                                            onBeforeExternalIntent()
                                            accountChooserLauncher.launch(GoogleIdentityDriveAuth.createAccountChooserIntent())
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    if (!connected) {
                                        GlassButton(
                                            text = "Authorize $currentEmail",
                                            icon = Icons.Rounded.AccountCircle,
                                            enabled = !busy,
                                            onClick = { startAuthorizeForEmail(currentEmail) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        GlassButton(
                                            text = if (pwLockedWithData) "Unlock Vault First to Upload" else "Backup Now to Drive",
                                            icon = if (pwLockedWithData) Icons.Rounded.Lock else Icons.Rounded.CloudUpload,
                                            enabled = !busy,
                                            onClick = {
                                                if (pwLockedWithData) showUnlockVaultDialog = true
                                                else {
                                                    pendingCloudUploadPassphrase = true
                                                    showExportDialog = true
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        GlassButton(
                                            text = "Switch Account",
                                            icon = Icons.Rounded.SwapHoriz,
                                            primary = false,
                                            enabled = !busy,
                                            onClick = {
                                                onBeforeExternalIntent()
                                                accountChooserLauncher.launch(GoogleIdentityDriveAuth.createAccountChooserIntent())
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                        GlassButton(
                                            text = "Disconnect",
                                            primary = false,
                                            enabled = !busy,
                                            onClick = {
                                                scope.launch {
                                                    backupManager.disconnectAccount()
                                                    driveState = backupManager.loadState()
                                                    authExpired = false
                                                    driveStatus = "Disconnected — local backups remain intact." to false
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }

                                if (currentEmail != null) {
                                    Spacer(Modifier.height(2.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        InsetSectionHeader("Backups in $currentEmail")
                                        if (connected) {
                                            IconButton(
                                                enabled = !busy,
                                                onClick = {
                                                    scope.launch {
                                                        busy = true
                                                        refreshFilesFor(currentEmail, currentToken!!)
                                                        busy = false
                                                    }
                                                }
                                            ) {
                                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Drive list", tint = colors.accentVioletSoft)
                                            }
                                        }
                                    }
                                    GlassCard(cornerRadius = 14.dp) {
                                        if (driveState.history.isEmpty()) {
                                            GlassSettingsRow(
                                                icon = Icons.Rounded.History,
                                                badgeColor = colors.textMuted,
                                                title = "No backups found for this account",
                                                subtitle = if (connected) "Tap Backup Now to Drive to create one." else "Authorize to list this account's backups.",
                                                showChevron = false
                                            )
                                        } else {
                                            driveState.history.forEachIndexed { idx, file ->
                                                GlassSettingsRow(
                                                    icon = Icons.Rounded.CloudDownload,
                                                    badgeColor = colors.accentBlue,
                                                    title = file.name,
                                                    subtitle = "${readableSize(file.sizeBytes)}${file.modifiedTime.takeIf { it.isNotBlank() }?.let { " · ${it.take(10)}" }.orEmpty()}",
                                                    enabled = connected && !busy,
                                                    onClick = {
                                                        if (currentToken != null) {
                                                            scope.launch {
                                                                busy = true
                                                                driveStatus = null
                                                                try {
                                                                    val bytes = backupManager.downloadFromDrive(currentToken, file.id)
                                                                    pendingRestoreBytes = bytes
                                                                } catch (e: DriveAuthExpiredException) {
                                                                    backupManager.clearActiveToken()
                                                                    driveState = backupManager.loadState()
                                                                    authExpired = true
                                                                    driveStatus = (e.message ?: "Session expired.") to true
                                                                } catch (e: Exception) {
                                                                    driveStatus = (e.message ?: "Download failed.") to true
                                                                } finally {
                                                                    busy = false
                                                                }
                                                            }
                                                        }
                                                    }
                                                )
                                                if (idx < driveState.history.lastIndex) InsetHairline(startIndent = 58.dp)
                                            }
                                        }
                                    }
                                }

                                TextButton(onClick = { showOAuthInfo = true }, modifier = Modifier.align(Alignment.End)) {
                                    Text("OAuth & Publishing Info", color = colors.textMuted, fontSize = 12.5.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showUnlockVaultDialog) {
        PassphraseDialog(
            title = "Unlock Passwords & Cards",
            subtitle = "Enter your master password so Wallet Cards, Passwords, 2FA Codes, and Notes are included in your backup or restore.",
            confirmLabel = "Unlock",
            minLen = 1,
            flagSecureEnabled = flagSecureEnabled,
            onDismiss = { showUnlockVaultDialog = false },
            onSubmit = { pw ->
                scope.launch {
                    val ok = pwRepo.unlock(pw.toCharArray())
                    if (ok) {
                        showUnlockVaultDialog = false
                        val pendingGate = pendingRestoreGateBundle
                        if (pendingGate != null) {
                            pendingRestoreGateBundle = null
                            runBundleRestore(pendingGate, null)
                        } else if (partialRestoreBundle != null) {
                            finishPendingPartialMerge()
                        } else {
                            onShowMessage("Password & Card Vault unlocked", false)
                        }
                    } else {
                        onShowMessage("Incorrect master password.", true)
                    }
                }
            }
        )
    }

    if (showOAuthInfo) {
        AlertDialog(
            onDismissRequest = { showOAuthInfo = false },
            containerColor = colors.surface,
            title = {
                ProtectDialogWindow(flagSecureEnabled)
                Text("Google OAuth Configuration", color = colors.textPrimary)
            },
            text = {
                val clientLine = if (BuildConfig.DEBUG && BuildConfig.DRIVE_OAUTH_CLIENT_ID.isNotBlank()) {
                    "Android Client (Debug): ${BuildConfig.DRIVE_OAUTH_CLIENT_ID}\n"
                } else {
                    "Android Client: Resolved automatically by Google Play Services using package ${BuildConfig.APPLICATION_ID} and this APK's signing certificate SHA-1.\n"
                }
                Text(
                    (if (BuildConfig.DRIVE_OAUTH_PROJECT_ID.isNotBlank()) "Project ID: ${BuildConfig.DRIVE_OAUTH_PROJECT_ID}\n" else "") +
                        clientLine +
                        "Scope: ${GoogleDriveClient.DRIVE_FILE_SCOPE}\n\n" +
                        "Both debug and production Android OAuth clients are supported in Google Cloud Console without embedding a Web client secret. Selection happens automatically via package name + SHA-1.\n\n" +
                        "Multi-user rule: While the OAuth consent screen is in Testing mode, only Google accounts added under Test Users in Google Cloud Console can authorize. Public distribution requires publishing to Production and passing Google verification for `drive.file`.\n\n" +
                        "No client secret or shared account credentials are stored in VAULTX.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textMuted
                )
            },
            confirmButton = { Button(onClick = { showOAuthInfo = false }) { Text("Close") } }
        )
    }

    if (showExportDialog) {
        val uploadCloud = pendingCloudUploadPassphrase
        PassphraseDialog(
            title = if (uploadCloud) "Encrypt & Upload Full Backup" else "Encrypt Full Local Backup",
            subtitle = "Includes $documentCount doc(s), $liveCards card(s), $liveLogins login(s), $liveTotp 2FA, $liveWifi Wi-Fi, $liveNotes note(s). Use an 8+ char passphrase.",
            confirmLabel = if (uploadCloud) "Encrypt & Upload" else "Choose Save Location",
            flagSecureEnabled = flagSecureEnabled,
            onDismiss = { showExportDialog = false; pendingCloudUploadPassphrase = false },
            onSubmit = { pass ->
                showExportDialog = false
                if (uploadCloud) {
                    pendingCloudUploadPassphrase = false
                    val email = currentEmail
                    val token = currentToken
                    if (email == null || token == null) {
                        driveStatus = "Connect and authorize a Google account first." to true
                        return@PassphraseDialog
                    }
                    scope.launch {
                        busy = true
                        driveStatus = null
                        try {
                            val built = backupManager.buildEncryptedArchive(
                                docRepo = docRepo,
                                pwRepo = pwRepo,
                                passphrase = pass.toCharArray(),
                                appVersion = BuildConfig.VERSION_NAME,
                                preferences = currentPreferences,
                                allowLockedPartial = false
                            )
                            val uploaded = backupManager.uploadToDrive(email, token, built.fileName, built.bytes)
                            driveState = backupManager.loadState()
                            val kb = (uploaded.sizeBytes / 1024).coerceAtLeast(1)
                            val msg = if (built.isComplete) {
                                "Full backup uploaded: ${uploaded.name} ($kb KB)"
                            } else {
                                "Uploaded partial backup (${built.failedFiles.size} file error(s))"
                            }
                            if (built.isComplete) onCelebrate()
                            driveStatus = msg to !built.isComplete
                            onShowMessage(msg, !built.isComplete)
                        } catch (e: DriveAuthExpiredException) {
                            backupManager.clearActiveToken()
                            driveState = backupManager.loadState()
                            authExpired = true
                            driveStatus = (e.message ?: "Session expired — reconnect account.") to true
                            onShowMessage("Drive auth expired — reconnect.", true)
                        } catch (e: Exception) {
                            val err = e.message ?: "Drive upload failed."
                            driveStatus = err to true
                            onShowMessage(err, true)
                        } finally {
                            busy = false
                        }
                    }
                } else {
                    pendingExportPassphrase = pass
                    onBeforeExternalIntent()
                    exportLauncher.launch("vaultx-backup.vaultx")
                }
            }
        )
    }

    pendingRestoreBytes?.let { bytes ->
        PassphraseDialog(
            title = "Restore Encrypted Backup",
            subtitle = "Enter the backup passphrase to verify integrity and inspect all categories before restoring.",
            confirmLabel = "Verify & Restore",
            flagSecureEnabled = flagSecureEnabled,
            onDismiss = { pendingRestoreBytes = null },
            onSubmit = { pass ->
                pendingRestoreBytes = null
                scope.launch {
                    busy = true
                    restoreError = null
                    lastRestoreReport = null
                    try {
                        val passChars = pass.toCharArray()
                        val bundle = backupManager.inspectEncryptedArchive(bytes, passChars)
                        val summary = bundle.summary()
                        when (DriveBackupManager.evaluateRestoreGate(summary, pwRepo.vaultExists(), pwRepo.unlocked.value)) {
                            RestoreGate.NEEDS_VAULT_UNLOCK -> {
                                passChars.fill('\u0000')
                                pendingRestoreGateBundle = bundle
                            }
                            RestoreGate.ARCHIVE_EMPTY_OF_CARDS_AND_PASSWORDS -> {
                                passChars.fill('\u0000')
                                pendingEmptyVaultConfirmBundle = bundle
                            }
                            RestoreGate.READY -> {
                                runBundleRestore(bundle, passChars)
                            }
                        }
                    } catch (e: Exception) {
                        val err = e.message ?: "Wrong passphrase or corrupted backup."
                        restoreError = err
                        onShowMessage(err, true)
                    } finally {
                        busy = false
                    }
                }
            }
        )
    }

    pendingRestoreGateBundle?.let { bundle ->
        val arch = bundle.summary()
        AlertDialog(
            onDismissRequest = { pendingRestoreGateBundle = null },
            containerColor = colors.surface,
            title = {
                ProtectDialogWindow(flagSecureEnabled)
                Text("Unlock Passwords & Cards", color = colors.textPrimary)
            },
            text = {
                Text(
                    "This backup contains:\n" +
                        "• ${arch.documents} document(s) (${arch.documentFiles} file(s))\n" +
                        "• ${arch.walletCards} wallet card(s)\n" +
                        "• ${arch.passwords} password login(s)\n" +
                        "• ${arch.totpAccounts} 2FA account(s)\n" +
                        "• ${arch.wifiRecords} Wi-Fi · ${arch.secureNotes} note(s)\n\n" +
                        "Your local Password & Card Vault is currently locked. Unlock it now so Wallet Cards and Passwords restore together with your Documents.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textMuted
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pwBioReady) {
                        Button(onClick = {
                            val b = bundle
                            triggerBiometricVaultUnlock {
                                pendingRestoreGateBundle = null
                                runBundleRestore(b, null)
                            }
                        }) { Text("Fingerprint") }
                    }
                    Button(onClick = { showUnlockVaultDialog = true }) {
                        Text(if (pwBioReady) "Password" else "Unlock & Restore")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    val b = bundle
                    pendingRestoreGateBundle = null
                    runBundleRestore(b, null)
                }) { Text("Docs Only (Partial)", color = colors.accentAmber) }
            }
        )
    }

    pendingEmptyVaultConfirmBundle?.let { bundle ->
        val arch = bundle.summary()
        AlertDialog(
            onDismissRequest = { pendingEmptyVaultConfirmBundle = null },
            containerColor = colors.surface,
            title = {
                ProtectDialogWindow(flagSecureEnabled)
                Text("No Wallet Cards in Archive", color = colors.textPrimary)
            },
            text = {
                Text(
                    "This verified archive contains ${arch.documents} document(s), 0 wallet cards, 0 passwords, and 0 2FA accounts.\n\n" +
                        "If it was created earlier while the Passwords & Cards vault was locked, create a fresh full backup with the vault unlocked. Restore documents anyway?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textMuted
                )
            },
            confirmButton = {
                Button(onClick = {
                    val b = bundle
                    pendingEmptyVaultConfirmBundle = null
                    runBundleRestore(b, null)
                }) { Text("Restore Documents") }
            },
            dismissButton = {
                TextButton(onClick = { pendingEmptyVaultConfirmBundle = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SummaryCountRow(label: String, value: String, warn: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = VXColors.textMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.tabular().copy(fontWeight = FontWeight.SemiBold),
            color = if (warn) VXColors.accentAmber else VXColors.textPrimary
        )
    }
}

@Composable
private fun PassphraseDialog(
    title: String,
    subtitle: String,
    confirmLabel: String,
    minLen: Int = 8,
    flagSecureEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var pass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VXColors.surface,
        title = {
            ProtectDialogWindow(flagSecureEnabled)
            Text(title, color = VXColors.textPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = VXColors.textMuted)
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it; error = null },
                    label = { Text(if (minLen >= 8) "Backup passphrase" else "Master password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let { Text(it, color = VXColors.dangerRed, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (pass.length < minLen) error = if (minLen >= 8) "Use at least 8 characters." else "Enter your password."
                else onSubmit(pass)
            }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
